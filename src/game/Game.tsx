"use client";
import { useEffect, useState } from "react";
import dynamic from "next/dynamic";
import { Session, type Mode } from "@/game/session";
import { openRace, Control } from "@/game/simulation";
import Hud, { Brand } from "@/game/Hud";
import "@/game/game.css";
const Viewport = dynamic(() => import("@/game/Viewport"), { ssr: false });

export default function Game() {
  const [session, setSession] = useState<Session>();
  const [loaded, setLoaded] = useState(false);
  const [error, setError] = useState("");
  const [mode, setMode] = useState<Mode>("ready");
  const [sound, setSound] = useState(true);
  const [, refresh] = useState(0);
  useEffect(() => {
    let gone = false;
    let release: (() => void) | undefined;
    openRace()
      .then((sim) => {
        if (gone) {
          sim.dispose();
          return;
        }
        const s = new Session(sim, (next, on) => {
          setMode(next);
          refresh((x) => x + 1);
          setSound(on);
        });
        const unbind = s.bind();
        s.checkInitialOnlineFlow();
        release = () => {
          unbind();
          sim.dispose();
        };
        setSession(s);
      })
      .catch((e) => {
        console.error(e);
        if (!gone) setError("The race engine could not load.");
      });
    return () => {
      gone = true;
      release?.();
    };
  }, []);
  return (
    <main
      className="rush fixed inset-0 overflow-hidden select-none touch-none"
      onContextMenu={(e) => e.preventDefault()}
    >
      {session && (
        <>
          <div
            className="absolute inset-0"
            onPointerMove={(e) => {
              if (
                (session.mode === "ready" ||
                  session.mode === "garage" ||
                  session.mode === "lobby" ||
                  session.mode === "online_entry") &&
                e.currentTarget.hasPointerCapture(e.pointerId)
              )
                session.rotate(e.movementX);
            }}
            onPointerDown={(e) => {
              if (
                session.mode === "ready" ||
                session.mode === "garage" ||
                session.mode === "lobby" ||
                session.mode === "online_entry"
              )
                e.currentTarget.setPointerCapture(e.pointerId);
              if (
                (session.mode === "racing" || session.mode === "online_racing") &&
                e.pointerType === "mouse" &&
                (e.button === 0 || e.button === 2)
              )
                session.input(e.button === 2 ? Control.StrikeRight : Control.StrikeLeft, true);
            }}
          >
            <Viewport session={session} ready={() => setLoaded(true)} />
          </div>
          {loaded && <Hud session={session} mode={mode} sound={sound} />}
        </>
      )}
      {!loaded && (
        <div className="preflight absolute inset-0 grid place-items-center text-slate-100">
          <div className="flex flex-col items-center gap-7">
            <Brand />
            {error ? (
              <button onClick={() => location.reload()}>{error} Retry</button>
            ) : (
              <span role="status" aria-label="Loading Neon Overdrive" className="loadingStrip" />
            )}
          </div>
        </div>
      )}
    </main>
  );
}
