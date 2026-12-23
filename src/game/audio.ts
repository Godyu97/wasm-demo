import { Field as F, HEADER, Signal, Simulation } from "./simulation";

export function drivetrain(speed: number) {
  const gear = Math.min(6, 1 + Math.floor(speed / 13.7));
  const rpm = gear === 1 ? 0.105 + speed * 0.062 : 0.51 + ((speed - (gear - 1) * 13.7) / 13.7) * 0.458;
  return { gear, rpm: Math.min(1, rpm) };
}

export class Synth {
  private context = new AudioContext();
  private master = this.context.createGain();
  private music = this.context.createGain();
  private effects = this.context.createGain();
  private motor = this.context.createGain();
  private beat = 0;
  private next = 0;
  mix(vol: number[]) {
    [this.motor, this.music, this.effects].forEach((bus, i) =>
      bus.gain.setTargetAtTime(Math.min(1, vol[i] / 100), this.context.currentTime, 0.035),
    );
  }
  private chime = this.context.createGain();
  private engine = this.context.createGain();
  private wind = this.context.createGain();
  private skid = this.context.createGain();
  private voices: OscillatorNode[] = [];
  private noise: AudioBuffer;
  constructor() {
    const c = this.context;
    this.master.gain.value = this.engine.gain.value = this.wind.gain.value = this.skid.gain.value = 0;
    const compressor = c.createDynamicsCompressor();
    for (const bus of [this.music, this.effects, this.motor]) bus.connect(this.master);
    this.chime.gain.value = 0;
    this.chime.connect(compressor);
    this.master.connect(compressor).connect(c.destination);
    const low = c.createBiquadFilter();
    low.type = "lowpass";
    low.frequency.value = 870;
    this.engine.connect(low).connect(this.motor);
    const wave = c.createPeriodicWave(
      new Float32Array(10),
      new Float32Array([0, 1, 0.51, 0.27, 0.36, 0.1, 0.18, 0.11, 0.08, 0.025]),
    );
    for (let i = 0; i < 3; i++) {
      const osc = c.createOscillator();
      osc.setPeriodicWave(wave);
      osc.connect(this.engine);
      osc.start();
      this.voices.push(osc);
    }
    this.noise = c.createBuffer(1, c.sampleRate * 2, c.sampleRate);
    const samples = this.noise.getChannelData(0);
    for (let i = 0; i < samples.length; i++) samples[i] = Math.random() * 2 - 1;
    this.loop(this.wind, 640, 0.86);
    this.loop(this.skid, 1740, 15);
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
  }
  private burst(from: number, to: number, duration: number, volume: number, noise = false) {
    const c = this.context,
      t = c.currentTime;
    const gain = c.createGain();
    gain.connect(this.effects);
    gain.gain.setValueAtTime(volume, t);
    gain.gain.exponentialRampToValueAtTime(0.0001, t + duration);
    if (noise) {
      const source = c.createBufferSource(),
        filter = c.createBiquadFilter();
      source.buffer = this.noise;
      filter.type = "lowpass";
      filter.frequency.setValueAtTime(from, t);
      filter.frequency.exponentialRampToValueAtTime(to, t + duration);
      source.connect(filter).connect(gain);
      source.start(t);
      source.stop(t + duration);
    } else {
      const osc = c.createOscillator();
      osc.type = "triangle";
      osc.frequency.setValueAtTime(from, t);
      osc.frequency.exponentialRampToValueAtTime(to, t + duration);
      osc.connect(gain);
      osc.start();
      osc.stop(t + duration);
    }
  }
  private tone(hz: number, length: number, delay = 0, out = this.effects) {
    const c = this.context, at = c.currentTime + delay;
    const osc = c.createOscillator(), env = c.createGain();
    osc.type = "triangle";
    osc.frequency.value = hz;
    env.gain.setValueAtTime(0, at);
    env.gain.linearRampToValueAtTime(0.31, at + 0.008);
    env.gain.exponentialRampToValueAtTime(0.0001, at + length);
    osc.connect(env).connect(out);
    osc.start(at);
    osc.stop(at + length);
  }
  lights(count: number) {
    this.tone(count ? 440 : 880, count ? 0.36 : 0.75);
    if (!count) this.tone(1320, 0.54, 0.075);
  }
  finish(won: boolean) {
    this.chime.gain.setTargetAtTime(this.effects.gain.value * 0.57, this.context.currentTime, 0.01);
    (won ? [330, 494, 659, 988, 1318] : [294, 440, 587]).forEach((n, i) =>
      this.tone(n, 0.94, i * 0.115, this.chime));
  }
  enable(on: boolean) {
    this.chime.gain.setTargetAtTime(0, this.context.currentTime, 0.02);
    if (on) void this.context.resume();
    else for (const bus of [this.engine, this.wind, this.skid])
      bus.gain.setTargetAtTime(0, this.context.currentTime, 0.04);
    this.master.gain.setTargetAtTime(on ? 0.58 : 0, this.context.currentTime, 0.035);
  }
  private percussion(at: number, step: number, intensity: number) {
    const c = this.context;
    const env = c.createGain();
    env.connect(this.music);
    if (step % 4 === 0) {
      const kick = c.createOscillator();
      kick.frequency.setValueAtTime(138, at);
      kick.frequency.exponentialRampToValueAtTime(42, at + 0.085);
      env.gain.setValueAtTime(0.34, at);
      env.gain.exponentialRampToValueAtTime(0.001, at + 0.22);
      kick.connect(env);
      kick.start(at);
      kick.stop(at + 0.24);
    } else {
      const hat = c.createBufferSource(),
        eq = c.createBiquadFilter();
      hat.buffer = this.noise;
      eq.type = "highpass";
      eq.frequency.value = 5100;
      env.gain.setValueAtTime(step % 2 ? 0.024 + 0.035 * intensity : 0.08, at);
      env.gain.exponentialRampToValueAtTime(0.001, at + 0.065);
      hat.connect(eq).connect(env);
      hat.start(at);
      hat.stop(at + 0.07);
    }
  }
  private intensity = 0;
  update(sim: Simulation) {
    const s = sim.now,
      t = this.context.currentTime;
    const v = sim.value(F.Speed),
      rpm = drivetrain(v).rpm,
      boost = s[HEADER + F.Boost];
    const flags = s[HEADER + F.Events];
    if (flags & (Signal.Strike | Signal.Hit | Signal.Shock)) this.intensity = t + 1.5;
    const intensity = Math.max(0, (this.intensity - t) / 1.5);
    if (this.next < t) this.next = t;
    while (this.next < t + 0.1) {
      const n = this.beat++,
        root = [55, 41.203, 49, 36.708][Math.floor(n / 16) % 4];
      const osc = this.context.createOscillator(),
        gain = this.context.createGain(),
        filter = this.context.createBiquadFilter();
      this.percussion(this.next, n, intensity);
      osc.type = n % 2 ? "triangle" : "sawtooth";
      osc.frequency.value = root * (n % 2 ? [4, 6, 8, 12][(n >> 1) % 4] : 1);
      filter.frequency.value = 260 + v * 9 + boost * 1600 + intensity * 1050;
      gain.gain.setValueAtTime(0.18, this.next);
      gain.gain.exponentialRampToValueAtTime(0.001, this.next + 0.32);
      osc.connect(filter).connect(gain).connect(this.music);
      osc.start(this.next);
      osc.stop(this.next + 0.35);
      this.next += 15 / (102 + v * 0.32 + boost * 10);
    }
    for (let i = 0; i < 3; i++) {
      this.voices[i].frequency.setTargetAtTime((37 + rpm * 126) * [0.5, 1, 1.013][i], t, 0.036);
    }
    this.engine.gain.setTargetAtTime(0.067 + rpm * 0.057 + boost * 0.034, t, 0.056);
    this.wind.gain.setTargetAtTime((v / 80) ** 2 * 0.27 + boost * 0.42, t, 0.1);
    this.skid.gain.setTargetAtTime(sim.value(F.Slip) * 0.67, t, 0.046);
    if (flags & (Signal.Gate | Signal.Pass | Signal.Draft | Signal.Apex)) {
      const root = flags & Signal.Gate ? 660 + Math.min(sim.chain, 6) * 55 : flags & Signal.Apex ? 880 : 494;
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
      for (const tone of [1080, 1630, 2350]) this.burst(tone, tone * 0.91, 0.29, 0.093);
      this.burst(140, 26, 0.29, 0.66);
    }
    if (flags & Signal.Crash) {
      this.burst(8300, 125, 1.64, 1, true);
      this.burst(240, 30, 0.77, 0.8);
    }
    if (flags & Signal.Shock) this.burst(2300, 50, 0.86, 0.39);
    if (flags & (Signal.Collect | Signal.Repair)) this.burst(590, 1240, 0.28, 0.234);
    if (flags & Signal.Oil) this.burst(2900, 490, 0.62, 0.51, true);
  }
  dispose() {
    void this.context.close();
  }
}
