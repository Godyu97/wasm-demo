import { Field as F, HEADER, RIDERS, STRIDE, Signal, type RaceView } from "./simulation";

export function drivetrain(speed: number) {
  const gear = Math.min(6, 1 + Math.floor(speed / 13.7));
  const rpm = gear === 1 ? 0.105 + speed * 0.062 : 0.51 + ((speed - (gear - 1) * 13.7) / 13.7) * 0.458;
  return { gear, rpm: Math.min(1, rpm) };
}

interface TrackTheme {
  bpm: number;
  roots: readonly [number, number, number, number];
  scale: readonly number[];
  arp: readonly number[];
  lead: readonly number[];
  bassOctave: number;
}

const THEMES: Record<number, TrackTheme> = {
  // Neo-Kowloon (3200m): Dark cyberpunk minor
  3200: {
    bpm: 124,
    roots: [55.0, 43.654, 49.0, 41.203], // A1, F1, G1, E1
    scale: [1, 1.1225, 1.1892, 1.3348, 1.4983, 1.5874, 1.7818, 2],
    arp: [0, 2, 4, 7, 4, 2, 5, 4, 0, 2, 4, 6, 7, 4, 2, 1],
    lead: [4, -1, 7, -1, 6, 4, 2, -1, 5, -1, 4, -1, 2, -1, 0, -1],
    bassOctave: 1,
  },
  // Orbital Spire (3800m): Sci-fi Phrygian
  3800: {
    bpm: 126,
    roots: [41.203, 43.654, 49.0, 43.654], // E1, F1, G1, F1
    scale: [1, 1.0595, 1.1892, 1.3348, 1.4983, 1.5874, 1.7818, 2],
    arp: [0, 1, 4, 5, 7, 5, 4, 1, 0, 4, 7, 6, 5, 4, 2, 1],
    lead: [7, -1, 5, 4, 1, -1, 4, -1, 6, -1, 5, 4, 2, -1, 1, -1],
    bassOctave: 1,
  },
  // Mount Fuji (3450m): Ethereal Japanese pentatonic
  3450: {
    bpm: 116,
    roots: [73.416, 65.406, 55.0, 61.735], // D2, C2, A1, B1
    scale: [1, 1.1225, 1.3348, 1.4983, 1.6818, 2, 2.2449, 2.6697],
    arp: [0, 2, 3, 5, 4, 3, 2, 0, 1, 3, 5, 6, 5, 3, 2, 1],
    lead: [5, -1, 6, -1, 5, 3, 2, -1, 4, -1, 3, -1, 2, 1, 0, -1],
    bassOctave: 0.5,
  },
  // Li River (3050m): Ethereal jade mist pentatonic
  3050: {
    bpm: 114,
    roots: [49.0, 55.0, 65.406, 73.416], // G1, A1, C2, D2
    scale: [1, 1.1225, 1.2599, 1.4983, 1.6818, 2, 2.2449, 2.5198],
    arp: [0, 1, 2, 4, 5, 4, 2, 1, 0, 2, 4, 5, 7, 5, 4, 2],
    lead: [5, -1, 4, 2, 4, -1, 7, -1, 5, -1, 4, -1, 2, -1, 1, -1],
    bassOctave: 1,
  },
  // The Bund (4100m): Dark sleek nocturne minor
  4100: {
    bpm: 128,
    roots: [69.296, 55.0, 61.735, 51.913], // C#2, A1, B1, G#1
    scale: [1, 1.1225, 1.1892, 1.3348, 1.4983, 1.5874, 1.7818, 2],
    arp: [0, 4, 2, 7, 4, 5, 2, 4, 0, 2, 4, 7, 6, 4, 2, 0],
    lead: [7, -1, 6, -1, 4, 5, 7, -1, 6, -1, 4, 2, 4, -1, 2, -1],
    bassOctave: 0.5,
  },
  // Brooklyn Bridge (3650m): Heroic golden-hour major/lydian
  3650: {
    bpm: 122,
    roots: [55.0, 73.416, 82.407, 73.416], // A1, D2, E2, D2
    scale: [1, 1.1225, 1.2599, 1.4142, 1.4983, 1.6818, 1.8877, 2],
    arp: [0, 2, 4, 7, 5, 4, 2, 4, 0, 2, 5, 7, 6, 4, 2, 1],
    lead: [4, -1, 5, 7, 6, -1, 4, -1, 5, -1, 7, -1, 6, 4, 2, -1],
    bassOctave: 1,
  },
};

// Pacific Coast (default): Heroic Outrun Lydian
const DEFAULT_THEME: TrackTheme = {
  bpm: 118,
  roots: [87.307, 97.999, 73.416, 65.406], // F2, G2, D2, C2
  scale: [1, 1.1225, 1.2599, 1.4142, 1.4983, 1.6818, 1.8877, 2],
  arp: [0, 2, 4, 7, 4, 2, 3, 4, 0, 2, 4, 6, 7, 5, 4, 2],
  lead: [7, -1, 6, 4, 5, -1, 4, -1, 2, -1, 4, 5, 7, -1, 4, -1],
  bassOctave: 0.5,
};

function selectTheme(roadLength: number): TrackTheme {
  const key = Math.round(roadLength);
  if (THEMES[key]) return THEMES[key];
  let best = DEFAULT_THEME;
  let bestDiff = 25;
  for (const [len, theme] of Object.entries(THEMES)) {
    const diff = Math.abs(Number(len) - roadLength);
    if (diff < bestDiff) {
      bestDiff = diff;
      best = theme;
    }
  }
  return best;
}

function makeOverdriveCurve(drive = 2.4, samples = 1024): Float32Array<ArrayBuffer> {
  const curve = new Float32Array(samples);
  const norm = Math.tanh(drive);
  for (let i = 0; i < samples; i++) {
    const x = (i * 2) / (samples - 1) - 1;
    curve[i] = Math.tanh(x * drive) / norm;
  }
  return curve;
}

function clampFreq(hz: number, sampleRate: number) {
  return Math.max(20, Math.min(sampleRate * 0.45, hz));
}

function autoDisconnect(source: AudioScheduledSourceNode, nodes: AudioNode[]) {
  source.onended = () => {
    for (const node of nodes) {
      try {
        node.disconnect();
      } catch {
        // Ignore already-disconnected nodes on teardown.
      }
    }
  };
}

export class Synth {
  private context = new AudioContext();
  private master = this.context.createGain();
  private music = this.context.createGain();
  private effects = this.context.createGain();
  private motor = this.context.createGain();
  private chime = this.context.createGain();

  // Superbike engine chain
  private engine = this.context.createGain();
  private subEngine = this.context.createGain();
  private engineDrive = this.context.createGain();
  private engineFilter = this.context.createBiquadFilter();
  private enginePost = this.context.createGain();
  private whineGain = this.context.createGain();
  private whineFilter = this.context.createBiquadFilter();

  // Environmental & chassis loops
  private wind = this.context.createGain();
  private skid = this.context.createGain();
  private curbGain = this.context.createGain();
  private curbOsc = this.context.createOscillator();

  // Neo-Kowloon tunnel slapback reverb send
  private tunnelSend = this.context.createGain();
  private tunnelDelay = this.context.createDelay(0.2);
  private tunnelRes = this.context.createBiquadFilter();
  private tunnelFeedback = this.context.createGain();
  private tunnelWet = this.context.createGain();

  // Persistent oscillators & buffer sources (stopped cleanly in dispose())
  private voices: OscillatorNode[] = [];
  private subVoice: OscillatorNode;
  private whineVoice: OscillatorNode;
  private persistentSources: AudioScheduledSourceNode[] = [];
  private persistentNodes: AudioNode[] = [];
  private noise: AudioBuffer;

  // Dynamic state trackers
  private disposed = false;
  private enabled = false;
  private beat = 0;
  private next = 0;
  private intensity = 0;
  private lastSimTime = -1;
  private lastGear = 1;
  private lastV = 0;
  private lastShiftAt = -1;
  private shiftCutUntil = 0;
  private nextCrackleAt = 0;
  private layer2 = 0;
  private layer3 = 0;
  private layer4 = 0;
  private rivalReady = false;
  private rivalDelta = new Float32Array(RIDERS);
  private whooshCooldown = new Float32Array(RIDERS);

  constructor() {
    const c = this.context;
    this.master.gain.value = 0;
    this.chime.gain.value = 0;
    this.engine.gain.value = 0;
    this.subEngine.gain.value = 0;
    this.engineDrive.gain.value = 1;
    this.enginePost.gain.value = 0.85;
    this.whineGain.gain.value = 0;
    this.wind.gain.value = 0;
    this.skid.gain.value = 0;
    this.curbGain.gain.value = 0;
    this.tunnelSend.gain.value = 0;

    const compressor = c.createDynamicsCompressor();
    compressor.threshold.value = -14;
    compressor.knee.value = 18;
    compressor.ratio.value = 6;
    compressor.attack.value = 0.004;
    compressor.release.value = 0.16;

    for (const bus of [this.music, this.effects, this.motor]) bus.connect(this.master);
    this.chime.connect(compressor);
    this.master.connect(compressor).connect(c.destination);

    // Neo-Kowloon tunnel slapback reverb bus (post-volume motor & effects -> master)
    this.tunnelDelay.delayTime.value = 0.045;
    this.tunnelRes.type = "bandpass";
    this.tunnelRes.frequency.value = 950;
    this.tunnelRes.Q.value = 1.35;
    this.tunnelFeedback.gain.value = 0.38;
    this.tunnelWet.gain.value = 0.82;

    this.motor.connect(this.tunnelSend);
    this.effects.connect(this.tunnelSend);
    this.tunnelSend.connect(this.tunnelDelay);
    this.tunnelDelay.connect(this.tunnelRes);
    this.tunnelRes.connect(this.tunnelFeedback);
    this.tunnelFeedback.connect(this.tunnelDelay);
    this.tunnelRes.connect(this.tunnelWet);
    this.tunnelWet.connect(this.master);

    // Multi-cylinder superbike engine chain: voices + sub -> drive -> WaveShaper -> dynamic LPF -> motor
    const overdrive = c.createWaveShaper();
    overdrive.curve = makeOverdriveCurve(2.4);
    overdrive.oversample = "2x";

    this.engineFilter.type = "lowpass";
    this.engineFilter.frequency.value = 320;
    this.engineFilter.Q.value = 1.7;

    this.engine.connect(this.engineDrive);
    this.subEngine.connect(this.engineDrive);
    this.engineDrive.connect(overdrive);
    overdrive.connect(this.engineFilter);
    this.engineFilter.connect(this.enginePost);
    this.enginePost.connect(this.motor);

    const wave = c.createPeriodicWave(
      new Float32Array(12),
      new Float32Array([0, 1, 0.56, 0.34, 0.42, 0.18, 0.24, 0.14, 0.11, 0.06, 0.04, 0.02]),
    );
    for (let i = 0; i < 3; i++) {
      const osc = c.createOscillator();
      osc.setPeriodicWave(wave);
      osc.connect(this.engine);
      osc.start();
      this.voices.push(osc);
      this.persistentSources.push(osc);
    }

    // Sub-octave exhaust growl oscillator
    const subWave = c.createPeriodicWave(
      new Float32Array(6),
      new Float32Array([0, 1, 0.42, 0.22, 0.1, 0.04]),
    );
    this.subVoice = c.createOscillator();
    this.subVoice.setPeriodicWave(subWave);
    this.subVoice.connect(this.subEngine);
    this.subVoice.start();
    this.persistentSources.push(this.subVoice);

    // High harmonic supercharger / electric-hybrid turbine whine
    this.whineFilter.type = "bandpass";
    this.whineFilter.frequency.value = 1200;
    this.whineFilter.Q.value = 2.4;
    this.whineVoice = c.createOscillator();
    this.whineVoice.type = "triangle";
    this.whineVoice.connect(this.whineFilter);
    this.whineFilter.connect(this.whineGain);
    this.whineGain.connect(this.motor);
    this.whineVoice.start();
    this.persistentSources.push(this.whineVoice);

    // Curb rumble voice (55-90 Hz lowpassed rumble)
    const curbFilter = c.createBiquadFilter();
    curbFilter.type = "lowpass";
    curbFilter.frequency.value = 175;
    curbFilter.Q.value = 2.2;
    this.curbOsc.type = "sawtooth";
    this.curbOsc.frequency.value = 62;
    this.curbOsc.connect(curbFilter);
    curbFilter.connect(this.curbGain);
    this.curbGain.connect(this.motor);
    this.curbOsc.start();
    this.persistentSources.push(this.curbOsc);

    // Shared 2s white noise buffer
    this.noise = c.createBuffer(1, c.sampleRate * 2, c.sampleRate);
    const samples = this.noise.getChannelData(0);
    for (let i = 0; i < samples.length; i++) samples[i] = Math.random() * 2 - 1;

    this.loop(this.wind, 640, 0.86);
    this.loop(this.skid, 1740, 15);

    this.persistentNodes.push(
      this.master,
      this.music,
      this.effects,
      this.motor,
      this.chime,
      compressor,
      this.engine,
      this.subEngine,
      this.engineDrive,
      overdrive,
      this.engineFilter,
      this.enginePost,
      this.whineFilter,
      this.whineGain,
      this.wind,
      this.skid,
      curbFilter,
      this.curbGain,
      this.tunnelSend,
      this.tunnelDelay,
      this.tunnelRes,
      this.tunnelFeedback,
      this.tunnelWet,
    );
  }

  mix(vol: number[]) {
    if (this.disposed) return;
    [this.motor, this.music, this.effects].forEach((bus, i) =>
      bus.gain.setTargetAtTime(Math.max(0, Math.min(1, (vol[i] ?? 0) / 100)), this.context.currentTime, 0.035),
    );
  }

  private loop(volume: GainNode, freq: number, q: number) {
    const c = this.context,
      source = c.createBufferSource(),
      filter = c.createBiquadFilter();
    source.buffer = this.noise;
    source.loop = true;
    filter.type = "bandpass";
    filter.frequency.value = freq;
    filter.Q.value = q;
    source.connect(filter).connect(volume).connect(this.motor);
    source.start();
    this.persistentSources.push(source);
    this.persistentNodes.push(filter);
  }

  private burst(
    from: number,
    to: number,
    duration: number,
    volume: number,
    noise = false,
    out: AudioNode = this.effects,
    filterType: BiquadFilterType = "lowpass",
    q = 1,
    delay = 0,
  ) {
    if (this.disposed) return;
    const c = this.context,
      t = c.currentTime + delay,
      end = t + duration,
      sr = c.sampleRate;
    const gain = c.createGain();
    gain.connect(out);
    gain.gain.setValueAtTime(Math.max(0.0001, volume), t);
    gain.gain.exponentialRampToValueAtTime(0.0001, end);

    if (noise) {
      const source = c.createBufferSource(),
        filter = c.createBiquadFilter();
      source.buffer = this.noise;
      source.loop = true;
      filter.type = filterType;
      filter.Q.value = q;
      filter.frequency.setValueAtTime(clampFreq(from, sr), t);
      filter.frequency.exponentialRampToValueAtTime(clampFreq(to, sr), end);
      source.connect(filter).connect(gain);
      autoDisconnect(source, [source, filter, gain]);
      source.start(t, Math.random() * 1.5);
      source.stop(end + 0.01);
    } else {
      const osc = c.createOscillator();
      osc.type = "triangle";
      osc.frequency.setValueAtTime(clampFreq(from, sr), t);
      osc.frequency.exponentialRampToValueAtTime(clampFreq(to, sr), end);
      osc.connect(gain);
      autoDisconnect(osc, [osc, gain]);
      osc.start(t);
      osc.stop(end + 0.01);
    }
  }

  private tone(
    hz: number,
    length: number,
    delay = 0,
    out: AudioNode = this.effects,
    volume = 0.31,
    type: OscillatorType = "triangle",
  ) {
    if (this.disposed) return;
    const c = this.context,
      at = c.currentTime + delay,
      end = at + length;
    const osc = c.createOscillator(),
      env = c.createGain();
    osc.type = type;
    osc.frequency.value = clampFreq(hz, c.sampleRate);
    env.gain.setValueAtTime(0.0001, at);
    env.gain.linearRampToValueAtTime(volume, at + 0.008);
    env.gain.exponentialRampToValueAtTime(0.0001, end);
    osc.connect(env).connect(out);
    autoDisconnect(osc, [osc, env]);
    osc.start(at);
    osc.stop(end + 0.01);
  }

  private shiftPop(t: number, boost: number) {
    // Crisp resonant exhaust ignition-cut pop routed to motor bus (so it echoes in tunnels!)
    this.burst(480 + boost * 220, 145, 0.068, 0.34, true, this.motor, "bandpass", 3.1);
    this.burst(175, 58, 0.055, 0.24, false, this.motor);
    // Momentary 40ms dip on engine gain to emulate quickshifter torque cut
    const g = this.engine.gain;
    g.cancelScheduledValues(t);
    g.setTargetAtTime(0.032, t, 0.006);
  }

  private decelCrackle(t: number) {
    const pops = Math.random() < 0.35 ? 2 : 1;
    for (let i = 0; i < pops; i++) {
      const delay = i * (0.028 + Math.random() * 0.03);
      const center = 260 + Math.random() * 340;
      const vol = 0.1 + Math.random() * 0.09;
      this.burst(center, center * 0.45, 0.034, vol, true, this.motor, "bandpass", 2.8, delay);
      this.burst(115 + Math.random() * 35, 48, 0.036, vol * 0.65, false, this.motor, "lowpass", 1, delay);
    }
    this.nextCrackleAt = t + 0.055 + Math.random() * 0.095;
  }

  private whoosh(dx: number, relSpeed = 24, highStart = 1800) {
    if (this.disposed) return;
    const c = this.context,
      t = c.currentTime,
      dur = 0.24,
      end = t + dur,
      sr = c.sampleRate;
    const source = c.createBufferSource();
    const filter = c.createBiquadFilter();
    const gain = c.createGain();
    source.buffer = this.noise;
    source.loop = true;

    filter.type = "bandpass";
    filter.Q.value = 2.6;
    filter.frequency.setValueAtTime(clampFreq(highStart, sr), t);
    filter.frequency.exponentialRampToValueAtTime(clampFreq(260, sr), end);

    const peak = Math.min(0.56, 0.2 + relSpeed * 0.0095);
    gain.gain.setValueAtTime(0.0001, t);
    gain.gain.linearRampToValueAtTime(peak, t + 0.042);
    gain.gain.exponentialRampToValueAtTime(0.0001, end);

    const nodes: AudioNode[] = [source, filter, gain];
    source.connect(filter).connect(gain);

    if (typeof c.createStereoPanner === "function") {
      const panner = c.createStereoPanner();
      panner.pan.setValueAtTime(Math.max(-0.92, Math.min(0.92, dx / 3.5)), t);
      gain.connect(panner).connect(this.effects);
      nodes.push(panner);
    } else {
      gain.connect(this.effects);
    }

    autoDisconnect(source, nodes);
    source.start(t, Math.random() * 1.5);
    source.stop(end + 0.01);
  }

  private playLandBoost() {
    // Punchy sub-thump + rising airy harmonic shimmer chord
    this.burst(132, 36, 0.26, 0.62, false, this.effects);
    this.burst(620, 4400, 0.36, 0.22, true, this.effects, "bandpass", 1.6);
    const notes = [523.25, 783.99, 1046.5, 1318.51];
    notes.forEach((hz, i) => {
      this.tone(hz, 0.34 + i * 0.06, i * 0.036, this.effects, 0.16, i < 2 ? "triangle" : "sine");
    });
  }

  private playNearMiss(dx: number, alreadyWhooshed: boolean) {
    if (!alreadyWhooshed) this.whoosh(dx, 32, 2350);
    // Crisp high stereo air-slice ping
    this.tone(1760, 0.19, 0.01, this.effects, 0.22, "sine");
    this.tone(2637, 0.24, 0.042, this.effects, 0.17, "triangle");
  }

  private playClash() {
    if (this.disposed) return;
    const c = this.context,
      t = c.currentTime,
      sr = c.sampleRate;
    // Metallic inharmonic ring pair (1480 Hz + 2210 Hz + overtone shimmer)
    const rings: readonly [number, number, number][] = [
      [1480, 0.32, 0.22],
      [2210, 0.28, 0.18],
      [3190, 0.19, 0.09],
    ];
    for (const [hz, dur, vol] of rings) {
      const osc = c.createOscillator(),
        env = c.createGain();
      osc.type = "triangle";
      osc.frequency.setValueAtTime(clampFreq(hz, sr), t);
      osc.frequency.exponentialRampToValueAtTime(clampFreq(hz * 0.97, sr), t + dur);
      env.gain.setValueAtTime(vol, t);
      env.gain.exponentialRampToValueAtTime(0.0001, t + dur);
      osc.connect(env).connect(this.effects);
      autoDisconnect(osc, [osc, env]);
      osc.start(t);
      osc.stop(t + dur + 0.01);
    }
    // Crisp spark burst + tight clash impact
    this.burst(4600, 1400, 0.16, 0.42, true, this.effects, "highpass", 1.2);
    this.burst(280, 68, 0.1, 0.34, false, this.effects);
  }

  private playKoBounty() {
    if (this.disposed) return;
    const c = this.context,
      t = c.currentTime,
      sr = c.sampleRate;
    // Heavy cinematic bass drop
    const sub = c.createOscillator(),
      subGain = c.createGain();
    sub.type = "sine";
    sub.frequency.setValueAtTime(clampFreq(112, sr), t);
    sub.frequency.exponentialRampToValueAtTime(28, t + 0.68);
    subGain.gain.setValueAtTime(0.72, t);
    subGain.gain.exponentialRampToValueAtTime(0.0001, t + 0.72);
    sub.connect(subGain).connect(this.effects);
    autoDisconnect(sub, [sub, subGain]);
    sub.start(t);
    sub.stop(t + 0.74);

    this.burst(2600, 220, 0.28, 0.4, true, this.effects, "lowpass", 1.1);

    // Triumphant triad stinger
    const chord = [440, 554.37, 659.25, 880];
    chord.forEach((hz, i) => {
      const at = t + 0.055 + i * 0.05;
      const dur = 0.62;
      const osc = c.createOscillator(),
        filter = c.createBiquadFilter(),
        env = c.createGain();
      osc.type = "sawtooth";
      osc.frequency.setValueAtTime(clampFreq(hz, sr), at);
      filter.type = "lowpass";
      filter.frequency.setValueAtTime(3200, at);
      filter.frequency.exponentialRampToValueAtTime(860, at + dur);
      filter.Q.value = 1.6;
      env.gain.setValueAtTime(0.0001, at);
      env.gain.linearRampToValueAtTime(0.16, at + 0.015);
      env.gain.exponentialRampToValueAtTime(0.0001, at + dur);
      osc.connect(filter).connect(env).connect(this.effects);
      autoDisconnect(osc, [osc, filter, env]);
      osc.start(at);
      osc.stop(at + dur + 0.02);
    });
  }

  lights(count: number) {
    if (this.disposed) return;
    this.tone(count ? 440 : 880, count ? 0.36 : 0.75);
    if (!count) this.tone(1320, 0.54, 0.075);
  }

  finish(won: boolean) {
    if (this.disposed) return;
    this.chime.gain.setTargetAtTime(this.effects.gain.value * 0.57, this.context.currentTime, 0.01);
    (won ? [330, 494, 659, 988, 1318] : [294, 440, 587]).forEach((n, i) =>
      this.tone(n, 0.94, i * 0.115, this.chime),
    );
  }

  enable(on: boolean) {
    if (this.disposed) return;
    this.enabled = on;
    const t = this.context.currentTime;
    this.chime.gain.setTargetAtTime(0, t, 0.02);
    if (on) {
      void this.context.resume();
      this.next = Math.max(this.next, t);
    } else {
      this.rivalReady = false;
      for (const bus of [this.engine, this.subEngine, this.whineGain, this.wind, this.skid, this.curbGain, this.tunnelSend]) {
        bus.gain.setTargetAtTime(0, t, 0.04);
      }
    }
    this.master.gain.setTargetAtTime(on ? 0.58 : 0, t, 0.035);
  }

  private scheduleStep(
    at: number,
    step: number,
    theme: TrackTheme,
    v: number,
    boost: number,
    intensity: number,
  ) {
    const c = this.context,
      sr = c.sampleRate;
    const bar = Math.floor(step / 16) % 4;
    const pos = step % 16;
    const root = theme.roots[bar];

    // Layer 1 (always): Punchy kick on quarter notes + driving sub-bass pulse
    if (pos % 4 === 0) {
      const kick = c.createOscillator(),
        env = c.createGain();
      kick.type = "sine";
      kick.frequency.setValueAtTime(148, at);
      kick.frequency.exponentialRampToValueAtTime(42, at + 0.085);
      env.gain.setValueAtTime(0.36, at);
      env.gain.exponentialRampToValueAtTime(0.0001, at + 0.22);
      kick.connect(env).connect(this.music);
      autoDisconnect(kick, [kick, env]);
      kick.start(at);
      kick.stop(at + 0.24);
    }

    // Driving 8th/16th synthwave bass pulse (sidechain-ducked on kick)
    if (pos % 2 === 0 || boost > 0) {
      const bass = c.createOscillator(),
        filter = c.createBiquadFilter(),
        env = c.createGain();
      const duck = pos % 4 === 0 ? 0.52 : 1;
      const bassHz = root * theme.bassOctave * (pos % 4 === 2 ? 2 : 1);
      bass.type = "sawtooth";
      bass.frequency.setValueAtTime(clampFreq(bassHz, sr), at);
      filter.type = "lowpass";
      filter.Q.value = 1.6;
      filter.frequency.setValueAtTime(clampFreq(240 + v * 7 + boost * 750 + intensity * 480, sr), at);
      filter.frequency.exponentialRampToValueAtTime(clampFreq(140 + v * 2.5, sr), at + 0.2);
      env.gain.setValueAtTime(0.16 * duck, at);
      env.gain.exponentialRampToValueAtTime(0.0001, at + 0.22);
      bass.connect(filter).connect(env).connect(this.music);
      autoDisconnect(bass, [bass, filter, env]);
      bass.start(at);
      bass.stop(at + 0.24);
    }

    // Layer 2 (speed > 130 km/h): Crisp off-beat hi-hats + gated snare/clap on beats 2 & 4
    if (this.layer2 > 0.02) {
      const l2 = this.layer2;
      if (pos % 4 === 2 || (pos % 2 === 1 && intensity > 0.2)) {
        const hat = c.createBufferSource(),
          hp = c.createBiquadFilter(),
          env = c.createGain();
        hat.buffer = this.noise;
        hat.loop = true;
        hp.type = "highpass";
        hp.frequency.value = pos % 4 === 2 ? 6200 : 7600;
        const open = pos % 4 === 2;
        const dur = open ? 0.075 : 0.036;
        env.gain.setValueAtTime((open ? 0.09 : 0.038 + intensity * 0.025) * l2, at);
        env.gain.exponentialRampToValueAtTime(0.0001, at + dur);
        hat.connect(hp).connect(env).connect(this.music);
        autoDisconnect(hat, [hat, hp, env]);
        hat.start(at, Math.random() * 1.5);
        hat.stop(at + dur + 0.01);
      }
      if (pos === 4 || pos === 12) {
        // Gated synthwave snare/clap
        const snap = c.createBufferSource(),
          bp = c.createBiquadFilter(),
          env = c.createGain();
        snap.buffer = this.noise;
        snap.loop = true;
        bp.type = "bandpass";
        bp.frequency.value = 1850;
        bp.Q.value = 0.85;
        env.gain.setValueAtTime(0.145 * l2, at);
        env.gain.exponentialRampToValueAtTime(0.0001, at + 0.14);
        snap.connect(bp).connect(env).connect(this.music);
        autoDisconnect(snap, [snap, bp, env]);
        snap.start(at, Math.random() * 1.5);
        snap.stop(at + 0.155);

        const body = c.createOscillator(),
          bodyEnv = c.createGain();
        body.type = "triangle";
        body.frequency.setValueAtTime(210, at);
        body.frequency.exponentialRampToValueAtTime(115, at + 0.065);
        bodyEnv.gain.setValueAtTime(0.11 * l2, at);
        bodyEnv.gain.exponentialRampToValueAtTime(0.0001, at + 0.09);
        body.connect(bodyEnv).connect(this.music);
        autoDisconnect(body, [body, bodyEnv]);
        body.start(at);
        body.stop(at + 0.1);
      }
    }

    // Layer 3 (speed > 180 km/h or boost): Rhythmic synthwave 16th-note arpeggio with filter movement
    if (this.layer3 > 0.02) {
      const l3 = this.layer3;
      const deg = theme.arp[pos % theme.arp.length];
      const ratio = theme.scale[deg % theme.scale.length];
      const arpHz = root * 4 * ratio;
      const osc = c.createOscillator(),
        filter = c.createBiquadFilter(),
        env = c.createGain();
      const lfo = 0.5 + 0.5 * Math.sin(step * 0.24);
      const cutStart = 720 + lfo * 1800 + boost * 1400 + intensity * 900;
      osc.type = pos % 2 ? "triangle" : "sawtooth";
      osc.frequency.setValueAtTime(clampFreq(arpHz, sr), at);
      filter.type = "lowpass";
      filter.Q.value = 2.6;
      filter.frequency.setValueAtTime(clampFreq(cutStart, sr), at);
      filter.frequency.exponentialRampToValueAtTime(clampFreq(cutStart * 0.38, sr), at + 0.14);
      env.gain.setValueAtTime(0.0001, at);
      env.gain.linearRampToValueAtTime(0.095 * l3, at + 0.006);
      env.gain.exponentialRampToValueAtTime(0.0001, at + 0.15);
      osc.connect(filter).connect(env).connect(this.music);
      autoDisconnect(osc, [osc, filter, env]);
      osc.start(at);
      osc.stop(at + 0.165);
    }

    // Layer 4 (Final lap / boost / high chain / combat intensity): Soaring octave lead melody
    if (this.layer4 > 0.02 && pos % 2 === 0) {
      const leadIdx = ((bar % 2) * 8 + (pos >> 1)) % theme.lead.length;
      const deg = theme.lead[leadIdx];
      if (deg >= 0) {
        const l4 = this.layer4;
        const ratio = theme.scale[deg % theme.scale.length];
        const leadHz = root * 8 * ratio;
        const dur = 0.34;
        const osc = c.createOscillator(),
          oct = c.createOscillator(),
          filter = c.createBiquadFilter(),
          env = c.createGain();
        osc.type = "sawtooth";
        oct.type = "triangle";
        osc.frequency.setValueAtTime(clampFreq(leadHz, sr), at);
        oct.frequency.setValueAtTime(clampFreq(leadHz * 2, sr), at);
        filter.type = "lowpass";
        filter.Q.value = 1.8;
        filter.frequency.setValueAtTime(clampFreq(2400 + boost * 1600, sr), at);
        filter.frequency.exponentialRampToValueAtTime(clampFreq(1050, sr), at + dur);
        env.gain.setValueAtTime(0.0001, at);
        env.gain.linearRampToValueAtTime(0.072 * l4, at + 0.018);
        env.gain.exponentialRampToValueAtTime(0.0001, at + dur);
        osc.connect(filter);
        oct.connect(filter);
        filter.connect(env).connect(this.music);
        autoDisconnect(osc, [osc, oct, filter, env]);
        osc.start(at);
        oct.start(at);
        osc.stop(at + dur + 0.02);
        oct.stop(at + dur + 0.02);
      }
    }
  }

  update(sim: RaceView) {
    if (this.disposed || !this.enabled) return;
    const s = sim.now,
      t = this.context.currentTime;
    const simTime = s[0];
    const view = sim.viewSlot;
    const viewBase = HEADER + view * STRIDE;

    // Reset race-scoped trackers cleanly on race restart / track change
    if (simTime < this.lastSimTime - 0.1 || this.lastSimTime < 0) {
      this.lastGear = 1;
      this.lastV = sim.value(F.Speed, view);
      this.lastShiftAt = -1;
      this.shiftCutUntil = 0;
      this.nextCrackleAt = t;
      this.rivalReady = false;
      this.beat = 0;
      this.intensity = 0;
      this.next = t;
      this.whooshCooldown.fill(0);
    }
    this.lastSimTime = simTime;

    const v = sim.value(F.Speed, view);
    const kmh = v * 3.6;
    const { gear, rpm } = drivetrain(v);
    const boost = s[viewBase + F.Boost];
    const flags = s[viewBase + F.Events];
    const distance = s[viewBase + F.Distance];
    const offset = s[viewBase + F.Offset];
    const crashed = s[viewBase + F.Crash] > 0;
    const airborne = s[viewBase + F.Y] - sim.road.sample(distance, 1);
    const grounded = airborne < 0.12;
    const lap = s[viewBase + F.Lap];
    const totalLaps = Math.max(1, s[3]);
    const finalLap = totalLaps > 1 ? lap >= totalLaps : distance / Math.max(1, sim.road.length) > 0.68;

    // Combat & action intensity envelope + Phase 4 Flow tier lift
    const flowTier = sim.flowTier;
    if (flags & (Signal.Strike | Signal.Hit | Signal.Shock | Signal.Clash | Signal.KoBounty | Signal.NearMiss)) {
      this.intensity = Math.max(this.intensity, t + 2.2);
    }
    const baseIntensity = Math.max(0, Math.min(1, (this.intensity - t) / 2.2));
    const intensity = Math.min(1, baseIntensity + (flowTier >= 3 ? 0.45 : flowTier === 2 ? 0.25 : flowTier === 1 ? 0.1 : 0));

    // Smooth adaptive soundtrack layer targets (Flow Tier 2 unlocks Layer 3 + rising lead; Tier 3 OVERDRIVE unlocks full Layer 4 lead)
    const targetL2 = Math.max(0, Math.min(1, (kmh - 125) / 22), flowTier >= 1 ? 0.85 : 0);
    const targetL3 =
      boost > 0 || flowTier >= 2
        ? 1
        : Math.max(0, Math.min(1, (kmh - 175) / 25), flowTier === 1 ? 0.45 : 0);
    const targetL4 =
      finalLap || boost > 0 || flowTier >= 3 || sim.chain >= 3 || baseIntensity > 0.25
        ? 1
        : flowTier === 2
          ? 0.65
          : 0;
    this.layer2 += (targetL2 - this.layer2) * 0.12;
    this.layer3 += (targetL3 - this.layer3) * 0.12;
    this.layer4 += (targetL4 - this.layer4) * 0.1;

    // Adaptive multi-layer synthwave scheduler
    if (this.context.state === "running") {
      const theme = selectTheme(sim.road.length);
      if (this.next < t || t - this.next > 0.25) this.next = t;
      const flowBpm = flowTier >= 3 ? 4 : flowTier === 2 ? 2 : 0;
      const bpm = theme.bpm + Math.min(14, kmh * 0.045) + boost * 7 + flowBpm + (finalLap ? 5 : 0);
      const stepDur = 15 / bpm;
      while (this.next < t + 0.1) {
        const n = this.beat++;
        this.scheduleStep(this.next, n, theme, v, boost, intensity);
        this.next += stepDur;
      }
    }

    // 1. Multi-cylinder superbike engine synth, shift pop & decel crackle
    const upshift =
      ((flags & Signal.Shift) !== 0 || (gear > this.lastGear && v > 10 && !crashed)) &&
      t - this.lastShiftAt > 0.14;
    if (upshift) {
      this.lastShiftAt = t;
      this.shiftCutUntil = t + 0.042;
      this.shiftPop(t, boost);
    }

    if (v < this.lastV - 0.15 && v > 18 && !crashed && !boost && t >= this.nextCrackleAt) {
      if (Math.random() < 0.45) this.decelCrackle(t);
    }

    const inCut = t < this.shiftCutUntil;
    const baseHz = (42 + rpm * 134) * (inCut ? 0.86 : 1);
    const ratios = [0.995, 1.0, 1.502];
    for (let i = 0; i < 3; i++) {
      this.voices[i].frequency.setTargetAtTime(baseHz * ratios[i], t, inCut ? 0.008 : 0.032);
    }
    this.subVoice.frequency.setTargetAtTime(baseHz * 0.5, t, 0.034);
    const whineHz = clampFreq(baseHz * 4.0 + boost * 240, this.context.sampleRate);
    this.whineVoice.frequency.setTargetAtTime(whineHz, t, 0.04);
    this.whineFilter.frequency.setTargetAtTime(whineHz, t, 0.04);

    // Dynamic lowpass cutoff (~300 Hz idle -> ~3600 Hz high RPM/boost) + soft-clipping drive
    const cutoff = clampFreq(300 + rpm * rpm * 2300 + boost * 1000, this.context.sampleRate);
    this.engineFilter.frequency.setTargetAtTime(cutoff, t, 0.038);
    this.engineFilter.Q.setTargetAtTime(1.55 + rpm * 0.55 + boost * 0.5, t, 0.05);
    const drive = 0.9 + rpm * 1.45 + boost * 1.05;
    this.engineDrive.gain.setTargetAtTime(drive, t, 0.045);
    this.enginePost.gain.setTargetAtTime(0.95 / Math.sqrt(drive), t, 0.05);

    if (!inCut) {
      const activeScale = crashed ? 0.25 : 1;
      this.engine.gain.setTargetAtTime((0.068 + rpm * 0.062 + boost * 0.038) * activeScale, t, 0.045);
    }
    this.subEngine.gain.setTargetAtTime(crashed ? 0.015 : 0.055 + (1 - rpm * 0.35) * 0.035 + boost * 0.025, t, 0.05);
    this.whineGain.gain.setTargetAtTime(
      crashed ? 0 : Math.max(0, rpm - 0.55) * 0.024 + boost * 0.048,
      t,
      0.055,
    );

    // Wind, tire skid, and tactile curb rumble
    this.wind.gain.setTargetAtTime((v / 80) ** 2 * 0.27 + boost * 0.42, t, 0.1);
    this.skid.gain.setTargetAtTime(grounded && !crashed ? sim.value(F.Slip, view) * 0.67 : 0, t, 0.046);

    const onCurb = !crashed && grounded && Math.abs(offset) > sim.road.width - 1.0 && v > 5;
    if (onCurb) {
      const curbHz = 55 + Math.min(35, (v / 75) * 35);
      const pulse = 0.62 + 0.38 * Math.sin(distance * 2.5);
      this.curbOsc.frequency.setTargetAtTime(curbHz, t, 0.025);
      this.curbGain.gain.setTargetAtTime(Math.min(0.28, (v / 58) * 0.24) * pulse, t, 0.02);
    } else {
      this.curbGain.gain.setTargetAtTime(0, t, 0.035);
    }

    // 2a. Neo-Kowloon Tunnel Reverb wet mix
    const inTunnel =
      Math.abs(sim.road.length - 3200) < 2 && (((distance % 800) + 800) % 800) > 565;
    this.tunnelSend.gain.setTargetAtTime(inTunnel ? 0.64 : 0, t, 0.075);

    // 2b. Stereo Doppler Rival Whoosh tracking
    let closestDx = 1.6;
    let closestDist = Infinity;
    let whooshedThisFrame = false;
    if (!sim.solo) {
      for (let i = 0; i < RIDERS; i++) {
        if (i === view || !sim.activeSlots[i]) continue;
        const base = HEADER + i * STRIDE;
        if (s[base + F.Crash] > 0) {
          this.rivalDelta[i] = Number.NaN;
          continue;
        }
        const ds = sim.road.delta(distance, s[base + F.Distance]);
        const dx = s[base + F.Offset] - offset;
        const absDist = Math.hypot(ds, dx);
        if (absDist < closestDist) {
          closestDist = absDist;
          closestDx = dx;
        }
        const prev = this.rivalDelta[i];
        this.rivalDelta[i] = ds;
        if (
          this.rivalReady &&
          Number.isFinite(prev) &&
          Math.abs(prev) < 25 &&
          Math.abs(ds) < 25 &&
          ((prev > 0 && ds <= 0) || (prev <= 0 && ds > 0))
        ) {
          const relSpeed = Math.abs(v - s[base + F.Speed]);
          if (Math.abs(dx) < 3.5 && relSpeed > 6 && t > this.whooshCooldown[i]) {
            this.whoosh(dx, relSpeed);
            this.whooshCooldown[i] = t + 0.45;
            whooshedThisFrame = true;
          }
        }
      }
      this.rivalReady = true;
    } else {
      this.rivalReady = false;
    }

    // 3. Event SFX (existing + Phase 2/4 events)
    if (flags & (Signal.Gate | Signal.Pass | Signal.Draft | Signal.Apex)) {
      const root =
        flags & Signal.Gate ? 660 + Math.min(sim.chain, 6) * 55 : flags & Signal.Apex ? 880 : 494;
      this.tone(root, 0.35);
      this.tone(root * 1.5, 0.55, 0.07);
      if (flags & Signal.Pass) this.tone(root * 2, 0.5, 0.14);
    }
    if (flags & Signal.Boost) this.burst(320, 4800, 0.68, 0.83, true);
    if (flags & Signal.DriftBoost) {
      this.burst(420, 5600, 0.56, 0.72, true);
      this.burst(280, 1120, 0.28, 0.38);
      this.tone(740, 0.26, 0);
      this.tone(1108, 0.34, 0.055);
      this.tone(1480, 0.44, 0.11);
    }
    if (flags & Signal.Swing) this.burst(1850, 310, 0.23, 0.34, true);
    if (flags & (Signal.Hit | Signal.Strike | Signal.Wall)) {
      this.burst(5800, 390, 0.4, 0.8, true);
      for (const freq of [1080, 1630, 2350]) this.burst(freq, freq * 0.91, 0.29, 0.093);
      this.burst(140, 26, 0.29, 0.66);
    }
    if (flags & Signal.Crash) {
      this.burst(8300, 125, 1.64, 1, true);
      this.burst(240, 30, 0.77, 0.8);
    }
    if (flags & Signal.Shock) this.burst(2300, 50, 0.86, 0.39);
    if (flags & (Signal.Collect | Signal.Repair)) this.burst(590, 1240, 0.28, 0.234);
    if (flags & Signal.Oil) this.burst(2900, 490, 0.62, 0.51, true);

    // Phase 2 & 4 new event SFX
    if (flags & Signal.LandBoost) this.playLandBoost();
    if (flags & Signal.NearMiss) this.playNearMiss(closestDx, whooshedThisFrame);
    if (flags & Signal.Clash) this.playClash();
    if (flags & Signal.KoBounty) this.playKoBounty();

    this.lastGear = gear;
    this.lastV = v;
  }

  dispose() {
    if (this.disposed) return;
    this.disposed = true;
    this.enabled = false;
    for (const src of this.persistentSources) {
      try {
        src.stop();
      } catch {
        // Ignore already-stopped sources.
      }
      try {
        src.disconnect();
      } catch {
        // Ignore already-disconnected sources.
      }
    }
    for (const node of this.persistentNodes) {
      try {
        node.disconnect();
      } catch {
        // Ignore already-disconnected nodes.
      }
    }
    this.persistentSources.length = 0;
    this.persistentNodes.length = 0;
    this.voices.length = 0;
    void this.context.close();
  }
}
