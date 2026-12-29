const MAX_DPR = [0.85, 1, 1.35, 1.75];
const MIN_DPR = 0.68;

// Input is one second of racing. Keep presentation, loading and pause time out
// of the feedback loop. Re-evaluate after a resize before reallocating again.
export class RaceResolution {
  private cap = -1;
  private device = 1;
  private still = false;
  private slow = 0;
  private fast = 0;
  private recoveryDelay = 0;
  tier = 0;
  dpr = 1;

  configure(cap: number, device: number, still: boolean) {
    if (cap === this.cap && device === this.device && still === this.still) return false;
    this.cap = this.tier = cap;
    this.device = device;
    this.still = still;
    this.dpr = this.ceiling();
    this.resetSamples();
    return true;
  }

  resetSamples() {
    this.fast = this.slow = 0;
    this.recoveryDelay = 0;
  }

  private ceiling() {
    return Math.min(this.device, MAX_DPR[this.tier] ?? 1);
  }

  sample(fps: number) {
    if (this.still) return;
    if (this.recoveryDelay > 0) this.recoveryDelay--;
    this.slow = fps < 58 ? this.slow + 1 : 0;
    this.fast = fps >= 59 ? this.fast + 1 : 0;
    // A full second below 48 FPS immediately after an increase is enough
    // to undo it. Otherwise wait for two slow samples before changing size.
    if (this.slow >= 2 || (this.recoveryDelay >= 8 && fps < 48)) {
      if (this.dpr <= MIN_DPR + 0.01 && this.tier > 0) this.tier--;
      this.dpr = Math.min(this.ceiling(), Math.max(MIN_DPR, this.dpr - 0.1));
      // Under heavy load allow another step next second. Near 60 Hz require
      // fresh evidence instead of treating the resize itself as a slowdown.
      this.slow = fps < 54 ? 1 : 0;
    } else if (this.fast >= 6 && !this.recoveryDelay) {
      // Restore a full step at once. Leave time to assess it before another
      // upshift, especially if the previous one immediately had to be undone.
      if (this.tier < this.cap) this.tier++;
      else if (this.dpr < this.ceiling()) this.dpr = Math.min(this.ceiling(), this.dpr + 0.1);
      else return;
      this.recoveryDelay = 10;
      this.fast = 0;
    }
  }
}
