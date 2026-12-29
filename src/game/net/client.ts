import {
  PROTOCOL_VERSION,
  decodeSnapshotFrame,
  encodeInputFrame,
  resolveServerUrls,
  type DecodedSnapshot,
  type HealthResponse,
  type PlayerProfile,
  type RoomSettings,
  type ServerMessage,
} from "./protocol";

const SESSION_STORAGE_KEY = "motorush.online.session.v1";

export interface SavedOnlineSession {
  roomKey: string;
  sessionToken: string;
  wsUrl: string;
  savedAtMs: number;
}

export interface HealthCheckResult {
  ok: boolean;
  data?: HealthResponse;
  tlsError?: boolean;
  error?: string;
  healthUrl: string;
}

export type ConnectionState = "idle" | "connecting" | "connected" | "reconnecting" | "error";

export function readSavedOnlineSession(): SavedOnlineSession | null {
  try {
    const raw = sessionStorage.getItem(SESSION_STORAGE_KEY);
    if (!raw) return null;
    const data = JSON.parse(raw) as Partial<SavedOnlineSession>;
    if (
      typeof data.roomKey === "string" &&
      typeof data.sessionToken === "string" &&
      typeof data.wsUrl === "string" &&
      typeof data.savedAtMs === "number" &&
      Date.now() - data.savedAtMs < 35_000
    ) {
      return data as SavedOnlineSession;
    }
  } catch {}
  return null;
}

export function saveOnlineSession(s: SavedOnlineSession) {
  try {
    sessionStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(s));
  } catch {}
}

export function clearOnlineSession() {
  try {
    sessionStorage.removeItem(SESSION_STORAGE_KEY);
  } catch {}
}

export async function checkServerHealth(
  healthUrl: string,
  timeoutMs = 4000,
): Promise<HealthCheckResult> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(healthUrl, {
      method: "GET",
      mode: "cors",
      cache: "no-store",
      signal: controller.signal,
    });
    clearTimeout(timer);
    if (!res.ok) {
      return { ok: false, error: `HTTP ${res.status}`, healthUrl };
    }
    const data = (await res.json()) as HealthResponse;
    return { ok: !!data.ok, data, healthUrl };
  } catch (err) {
    clearTimeout(timer);
    const isHttps = healthUrl.startsWith("https://");
    const aborted = err instanceof DOMException && err.name === "AbortError";
    return {
      ok: false,
      tlsError: isHttps && !aborted,
      error: aborted ? "timeout" : err instanceof Error ? err.message : String(err),
      healthUrl,
    };
  }
}

export interface NetClientCallbacks {
  onStateChange: (state: ConnectionState, reason?: string) => void;
  onMessage: (msg: ServerMessage) => void;
  onSnapshot: (snap: DecodedSnapshot, receivedAtMs: number) => void;
  onPingUpdate: (pingMs: number, weakNetwork: boolean, serverOffsetMs: number) => void;
}

export class MotoNetClient {
  private ws: WebSocket | null = null;
  private pingTimer: ReturnType<typeof setInterval> | null = null;
  private reconnectTimer: ReturnType<typeof setTimeout> | null = null;
  private pendingJsonQueue: string[] = [];
  private manualClose = false;
  private reconnectAttempt = 0;
  private reconnectStartedAt = 0;
  private lastPongAt = 0;

  wsUrl: string;
  healthUrl: string;
  originUrl: string;
  state: ConnectionState = "idle";
  pingMs = 0;
  weakNetwork = false;
  serverOffsetMs = 0;
  roomKey = "";
  sessionToken = "";

  // Input sending state (60Hz / on-change)
  private inputSeq = 0;
  private clientTick = 0;
  private lastSentAtMs = 0;
  private lastHeld = -1;
  private lastSteerQ = 0;
  private lastGasQ = 0;
  private lastBrakeQ = 0;

  constructor(
    private callbacks: NetClientCallbacks,
    serverOverride?: string,
  ) {
    const envUrl =
      typeof process !== "undefined" ? process.env?.NEXT_PUBLIC_MOTO_WS_URL : undefined;
    const resolved = resolveServerUrls({ envUrl, queryServer: serverOverride });
    this.wsUrl = resolved.wsUrl;
    this.healthUrl = resolved.healthUrl;
    this.originUrl = resolved.originUrl;
  }

  setServerUrl(override?: string) {
    const envUrl =
      typeof process !== "undefined" ? process.env?.NEXT_PUBLIC_MOTO_WS_URL : undefined;
    const resolved = resolveServerUrls({ envUrl, queryServer: override });
    this.wsUrl = resolved.wsUrl;
    this.healthUrl = resolved.healthUrl;
    this.originUrl = resolved.originUrl;
  }

  estimatedServerTimeMs(): number {
    return Date.now() + this.serverOffsetMs;
  }

  private setState(next: ConnectionState, reason?: string) {
    this.state = next;
    this.callbacks.onStateChange(next, reason);
  }

  connect(): Promise<void> {
    if (this.ws && this.ws.readyState === WebSocket.OPEN) {
      return Promise.resolve();
    }
    this.manualClose = false;
    this.clearReconnectTimer();
    return new Promise((resolve, reject) => {
      this.closeSocketOnly();
      this.setState(this.reconnectAttempt > 0 ? "reconnecting" : "connecting");
      let settled = false;
      let socket: WebSocket;
      try {
        socket = new WebSocket(this.wsUrl);
      } catch (err) {
        this.setState("error", err instanceof Error ? err.message : "WS_INIT_FAILED");
        reject(err);
        return;
      }
      socket.binaryType = "arraybuffer";
      this.ws = socket;

      const connectTimeout = setTimeout(() => {
        if (!settled) {
          settled = true;
          socket.close();
          this.setState("error", "CONNECT_TIMEOUT");
          reject(new Error("Connection timed out"));
        }
      }, 6000);

      socket.onopen = () => {
        clearTimeout(connectTimeout);
        this.reconnectAttempt = 0;
        this.reconnectStartedAt = 0;
        this.lastPongAt = Date.now();
        this.setState("connected");
        // Flush any queued messages
        while (this.pendingJsonQueue.length && socket.readyState === WebSocket.OPEN) {
          socket.send(this.pendingJsonQueue.shift()!);
        }
        this.startPingLoop();
        if (!settled) {
          settled = true;
          resolve();
        }
      };

      socket.onmessage = (ev) => {
        if (typeof ev.data === "string") {
          try {
            const msg = JSON.parse(ev.data) as ServerMessage;
            this.handleServerMessage(msg);
          } catch {
            // Ignore malformed JSON
          }
        } else if (ev.data instanceof ArrayBuffer) {
          const snap = decodeSnapshotFrame(ev.data);
          if (snap) this.callbacks.onSnapshot(snap, performance.now());
        }
      };

      socket.onerror = () => {
        clearTimeout(connectTimeout);
        if (!settled) {
          settled = true;
          this.setState("error", "CONNECTION_FAILED");
          reject(new Error("WebSocket error"));
        }
      };

      socket.onclose = () => {
        clearTimeout(connectTimeout);
        this.stopPingLoop();
        if (this.ws === socket) this.ws = null;
        if (!settled) {
          settled = true;
          this.setState("error", "CONNECTION_CLOSED");
          reject(new Error("WebSocket closed"));
        }
        if (!this.manualClose && this.roomKey && this.sessionToken) {
          this.scheduleReconnect();
        } else if (!this.manualClose) {
          this.setState("idle");
        }
      };
    });
  }

  private handleServerMessage(msg: ServerMessage) {
    if (msg.type === "pong") {
      const now = Date.now();
      this.lastPongAt = now;
      const rtt = Math.max(0, Math.min(9999, now - msg.clientTimeMs));
      this.pingMs = this.pingMs > 0 ? Math.round(this.pingMs * 0.65 + rtt * 0.35) : rtt;
      const offset = msg.serverTimeMs - (msg.clientTimeMs + rtt * 0.5);
      this.serverOffsetMs =
        this.serverOffsetMs !== 0 ? this.serverOffsetMs * 0.7 + offset * 0.3 : offset;
      this.weakNetwork = this.pingMs > 200;
      this.callbacks.onPingUpdate(this.pingMs, this.weakNetwork, this.serverOffsetMs);
      return;
    }

    if ("serverTimeMs" in msg && typeof msg.serverTimeMs === "number" && this.serverOffsetMs === 0) {
      this.serverOffsetMs = msg.serverTimeMs - Date.now();
    }

    if (msg.type === "welcome") {
      this.roomKey = msg.roomKey;
      this.sessionToken = msg.sessionToken;
      saveOnlineSession({
        roomKey: msg.roomKey,
        sessionToken: msg.sessionToken,
        wsUrl: this.wsUrl,
        savedAtMs: Date.now(),
      });
    } else if (
      msg.type === "error" &&
      (msg.code === "KICKED" || msg.code === "ROOM_CLOSED" || msg.code === "SESSION_EXPIRED")
    ) {
      this.roomKey = "";
      this.sessionToken = "";
      clearOnlineSession();
    }

    this.callbacks.onMessage(msg);
  }

  private scheduleReconnect() {
    const now = Date.now();
    if (!this.reconnectStartedAt) this.reconnectStartedAt = now;
    if (now - this.reconnectStartedAt > 30_000) {
      this.roomKey = "";
      this.sessionToken = "";
      clearOnlineSession();
      this.setState("error", "SESSION_EXPIRED");
      return;
    }
    this.setState("reconnecting");
    const delay = Math.min(3000, 500 * Math.pow(1.6, this.reconnectAttempt));
    this.reconnectAttempt++;
    this.clearReconnectTimer();
    this.reconnectTimer = setTimeout(() => {
      if (this.manualClose || !this.roomKey || !this.sessionToken) return;
      this.connect()
        .then(() => {
          this.sendJson({
            type: "reconnect",
            protocolVersion: PROTOCOL_VERSION,
            roomKey: this.roomKey,
            sessionToken: this.sessionToken,
          });
        })
        .catch(() => {
          if (!this.manualClose && this.roomKey && this.sessionToken) {
            this.scheduleReconnect();
          }
        });
    }, delay);
  }

  private startPingLoop() {
    this.stopPingLoop();
    const sendPing = () => {
      if (!this.ws || this.ws.readyState !== WebSocket.OPEN) return;
      const now = Date.now();
      if (this.lastPongAt > 0 && now - this.lastPongAt > 5000) {
        this.weakNetwork = true;
        this.callbacks.onPingUpdate(this.pingMs, true, this.serverOffsetMs);
      }
      this.sendJson({
        type: "ping",
        clientTimeMs: now,
        rttMs: this.pingMs > 0 ? this.pingMs : undefined,
      });
      // Refresh saved session timestamp while alive
      if (this.roomKey && this.sessionToken) {
        saveOnlineSession({
          roomKey: this.roomKey,
          sessionToken: this.sessionToken,
          wsUrl: this.wsUrl,
          savedAtMs: now,
        });
      }
    };
    sendPing();
    this.pingTimer = setInterval(sendPing, 2000);
  }

  private stopPingLoop() {
    if (this.pingTimer) {
      clearInterval(this.pingTimer);
      this.pingTimer = null;
    }
  }

  private clearReconnectTimer() {
    if (this.reconnectTimer) {
      clearTimeout(this.reconnectTimer);
      this.reconnectTimer = null;
    }
  }

  private closeSocketOnly() {
    this.stopPingLoop();
    if (this.ws) {
      const old = this.ws;
      this.ws = null;
      old.onopen = old.onmessage = old.onerror = old.onclose = null;
      try {
        old.close();
      } catch {}
    }
  }

  disconnect(clearSession = true) {
    this.manualClose = true;
    this.clearReconnectTimer();
    this.pendingJsonQueue.length = 0;
    this.closeSocketOnly();
    if (clearSession) {
      this.roomKey = "";
      this.sessionToken = "";
      clearOnlineSession();
    }
    this.setState("idle");
  }

  sendJson(payload: Record<string, unknown>) {
    const text = JSON.stringify(payload);
    if (this.ws && this.ws.readyState === WebSocket.OPEN) {
      this.ws.send(text);
    } else {
      this.pendingJsonQueue.push(text);
    }
  }

  // Control-plane convenience methods
  createRoom(profile: PlayerProfile) {
    this.sendJson({ type: "create_room", protocolVersion: PROTOCOL_VERSION, profile });
  }
  joinRoom(roomKey: string, profile: PlayerProfile) {
    this.sendJson({ type: "join_room", protocolVersion: PROTOCOL_VERSION, roomKey, profile });
  }
  reconnectRoom(roomKey: string, sessionToken: string) {
    this.roomKey = roomKey;
    this.sessionToken = sessionToken;
    this.sendJson({ type: "reconnect", protocolVersion: PROTOCOL_VERSION, roomKey, sessionToken });
  }
  leaveRoom() {
    if (this.ws && this.ws.readyState === WebSocket.OPEN) {
      this.sendJson({ type: "leave_room" });
    }
    this.roomKey = "";
    this.sessionToken = "";
    clearOnlineSession();
    this.disconnect(true);
  }
  updateProfile(profile: Partial<PlayerProfile>) {
    this.sendJson({ type: "update_profile", profile });
  }
  updateSettings(settings: Partial<RoomSettings>) {
    this.sendJson({ type: "update_settings", settings });
  }
  setReady(ready: boolean) {
    this.sendJson({ type: "set_ready", ready });
  }
  kickPlayer(slot: number) {
    this.sendJson({ type: "kick_player", slot });
  }
  startRace() {
    this.sendJson({ type: "start_race" });
  }
  clientLoaded(raceId: number) {
    this.sendJson({ type: "client_loaded", raceId });
  }
  returnLobby() {
    this.sendJson({ type: "return_lobby" });
  }

  resetInputSequence() {
    this.inputSeq = 0;
    this.clientTick = 0;
    this.lastSentAtMs = 0;
    this.lastHeld = -1;
    this.lastSteerQ = 0;
    this.lastGasQ = 0;
    this.lastBrakeQ = 0;
  }

  // Sends binary InputFrame at <=60Hz or immediately on edge change
  sendInput(
    heldMask: number,
    pressedMask: number,
    steer: number,
    gas: number,
    brake: number,
    nowMs = performance.now(),
  ): boolean {
    if (!this.ws || this.ws.readyState !== WebSocket.OPEN) return false;
    const steerQ = Math.round(Math.max(-1, Math.min(1, steer)) * 32767);
    const gasQ = Math.round(Math.max(0, Math.min(1, gas)) * 255);
    const brakeQ = Math.round(Math.max(0, Math.min(1, brake)) * 255);
    const changed =
      pressedMask !== 0 ||
      heldMask !== this.lastHeld ||
      Math.abs(steerQ - this.lastSteerQ) > 64 ||
      Math.abs(gasQ - this.lastGasQ) > 2 ||
      Math.abs(brakeQ - this.lastBrakeQ) > 2;
    const elapsed = nowMs - this.lastSentAtMs;
    if (!changed && elapsed < 16.5) return false;
    if (elapsed < 12 && pressedMask === 0) return false; // Cap well below 90Hz limit

    this.inputSeq++;
    this.clientTick++;
    this.lastSentAtMs = nowMs;
    this.lastHeld = heldMask;
    this.lastSteerQ = steerQ;
    this.lastGasQ = gasQ;
    this.lastBrakeQ = brakeQ;

    const frame = encodeInputFrame(
      this.inputSeq,
      this.clientTick,
      heldMask,
      pressedMask,
      steer,
      gas,
      brake,
    );
    this.ws.send(frame);
    return true;
  }
}
