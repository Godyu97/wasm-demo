use crate::{
    DT,
    combat::*,
    track::{Track, bank_angle},
};

const GEAR_SPAN: f32 = 13.7;
const GEAR_TORQUE: [f32; 6] = [1.26, 1.16, 1.08, 1.02, 0.96, 0.94];

#[derive(Clone, Copy, Default)]
pub struct Bike {
    pub tune: u8,
    pub height: f32,
    vy: f32,
    pub air_peak: f32,
    pub s: f32,
    pub x: f32,
    pub speed: f32,
    pub vx: f32,
    pub lean: f32,
    pub roll_rate: f32,
    pub pitch: f32,
    pub pitch_vel: f32,
    pub steer: f32,
    pressure: f32,
    pub slip: f32,
    pub drifting: bool,
    pub drift_dir: f32,
    drift_counter: f32,
    pub gear: u8,
    shift_cut: f32,
    pub flow_tier: u8,
    pub last_attacker: i8,
    pub shove_timer: f32,
    pub emp_timer: f32,
    pub yaw: f32,
    pub hp: f32,
    pub stamina: f32,
    pub nitro: f32,
    pub boosting: bool,
    pub turbo: f32,
    pub exhausted: f32,
    pub weapon: usize,
    pub item: u8,
    pub cooldown: f32,
    pub attack_side: f32,
    pub attack_time: f32,
    pub connected: bool,
    pub stun: f32,
    pub shield: f32,
    pub crash: f32,
    pub slide: f32,
    pub hit: f32,
    pub ai_wait: f32,
    pub events: u32,
    pub finish: f32,
}

#[derive(Default)]
pub struct Input {
    pub gas: f32,
    pub brake: f32,
    pub steer: f32,
    pub boost: bool,
}

impl Bike {
    pub(crate) fn brake_force(&self) -> f32 {
        [26., 32., 23.][self.tune as usize]
    }

    pub(crate) fn sync_gear(&mut self) {
        self.gear = (1 + (self.speed / GEAR_SPAN) as u8).clamp(1, 6);
    }

    pub fn grid(i: usize) -> Self {
        let (x, s) = [
            (0., 0.),
            (-3.6, 5.8),
            (3.75, 8.8),
            (-0.85, 15.),
            (2.3, 20.),
            (-4.2, 25.),
            (0.4, 32.),
            (4., 40.),
        ][i];
        let mut bike = Self {
            x,
            s,
            speed: 36.,
            hp: 100.,
            stamina: 100.,
            nitro: 100.,
            ai_wait: 1.4 + i as f32 * 0.14,
            weapon: i % 4,
            last_attacker: -1,
            ..Default::default()
        };
        bike.sync_gear();
        bike
    }

    pub fn grid_slot(grid_pos: usize, slot: usize, tune: u8, weapon: u8) -> Self {
        let pos = grid_pos.min(7);
        let x = if pos.is_multiple_of(2) { -1.6 } else { 1.6 };
        let s = (7 - pos) as f32 * 1.5;
        let mut bike = Self {
            tune: tune.min(2),
            x,
            s,
            speed: 0.,
            hp: 100.,
            stamina: 100.,
            nitro: 100.,
            ai_wait: 1.4 + slot as f32 * 0.14,
            weapon: weapon as usize % MOVES.len(),
            last_attacker: -1,
            ..Default::default()
        };
        bike.sync_gear();
        bike
    }

    pub fn empty() -> Self {
        Self {
            last_attacker: -1,
            ..Default::default()
        }
    }

    pub fn coast_after_finish(&mut self, track: &Track, time: f32) {
        self.attack_side = 0.;
        self.attack_time = 0.;
        self.connected = false;
        self.emp_timer = 0.;
        self.turbo = 0.;
        self.boosting = false;
        self.slide = 0.;
        self.stun = 0.;
        self.crash = 0.;
        self.hp = self.hp.max(1.);
        self.shield = self.shield.max(0.5);
        if self.speed <= 0.15 && self.height <= 0. {
            self.speed = 0.;
            self.vx = 0.;
            self.lean *= 0.85;
            self.yaw *= 0.85;
            self.steer = 0.;
            self.drifting = false;
            self.events = 0;
            return;
        }
        let curve = track.at(self.s + 18.)[6];
        let steer = (-self.x * 0.35 - self.vx * 0.12 + curve * self.speed * self.speed * 0.012)
            .clamp(-0.7, 0.7);
        let brake = if self.speed > 12. { 0.22 } else { 0.45 };
        self.integrate(
            track,
            Input {
                gas: 0.,
                brake,
                steer,
                boost: false,
            },
            time,
        );
        self.events = 0;
    }

    pub fn integrate(&mut self, track: &Track, input: Input, time: f32) {
        let dt = DT;
        if self.gear == 0 {
            self.sync_gear();
        }
        for timer in [
            &mut self.stun,
            &mut self.shield,
            &mut self.slide,
            &mut self.cooldown,
            &mut self.turbo,
            &mut self.exhausted,
            &mut self.ai_wait,
            &mut self.shift_cut,
            &mut self.shove_timer,
        ] {
            *timer = (*timer - dt).max(0.);
        }
        if self.crash > 0. {
            self.crash = (self.crash - dt).max(0.);
            if self.height > 0. {
                self.vy -= 6. * dt;
                self.height = (self.height + self.vy * dt).max(0.);
            }
            self.speed *= 1. - dt * 2.;
            self.s += self.speed * dt;
            self.boosting = false;
            self.drifting = false;
            self.drift_dir = 0.;
            self.drift_counter = 0.;
            self.air_peak = 0.;
            self.emp_timer = 0.;
            if self.crash == 0. {
                let (s, weapon, finish) = (self.s, self.weapon, self.finish);
                *self = Self {
                    s,
                    tune: self.tune,
                    speed: 27.,
                    hp: 100.,
                    stamina: 100.,
                    nitro: 55.,
                    shield: 3.,
                    weapon,
                    finish,
                    last_attacker: -1,
                    ..Default::default()
                };
                self.sync_gear();
            }
            return;
        }
        // Street, grip, sprint. Grip trades ~8-10 km/h top straight speed for
        // best corner grip & braking while keeping snappy 0-200 km/h pull.
        let (drag_scale, drift_scale, response) = match self.tune {
            1 => (1.065, 0.72, 15.),
            2 => (0.89, 1.18, 10.),
            _ => (1.00, 1.00, 12.),
        };
        let p = track.at(self.s);
        let curve = p[6];
        let bank = bank_angle(track.id, curve);
        // Deterministic road camber reduces outward centrifugal pull on banked bends.
        let curve_eff = curve + bank.sin() * 0.018;
        let can_drive = self.stun <= 0.;
        let turbo = can_drive
            && input.brake == 0.
            && (self.turbo > 0. || (input.boost && self.nitro > 0. && self.exhausted <= 0.));
        if turbo && !self.boosting {
            self.events |= BOOST;
        }
        self.boosting = turbo;
        if turbo && self.turbo <= 0. {
            self.nitro = (self.nitro - 31. * dt).max(0.);
            self.exhausted = 0.;
            if self.nitro == 0. {
                self.exhausted = 2.5;
            }
        } else {
            self.nitro = (self.nitro + 6. * dt).min(100.);
        }

        let previous = self.steer;
        let v = self.speed;
        let fast = ((v - 32.) / 44.).clamp(0., 1.);
        let stick = if can_drive {
            input.steer * if self.height > 0. { 0.35 } else { 1. }
        } else {
            0.
        };
        // Give taps a short, precise stroke at speed. Returning to neutral or
        // crossing centre is faster than winding on lock. A held key or stick
        // can still reach full lean even at the limiter.
        let unwinding = stick * previous < 0. || stick.abs() < previous.abs();
        let rate = if unwinding {
            26.
        } else {
            response + 4. - 5. * fast
        };
        self.steer += (stick - previous) * dt * rate;
        // The lever bites immediately, then builds pressure. Release it
        // quickly to settle the chassis before powering out of a corner.
        self.pressure += (input.brake - self.pressure)
            * dt
            * if input.brake > self.pressure {
                14.
            } else {
                32.
            };
        let brake = input.brake * 0.35 + self.pressure * 0.65;
        let gas = if turbo {
            1.
        } else if can_drive {
            input.gas
        } else {
            0.
        };

        // Grip state vs Intentional Drift state.
        if !can_drive || self.height > 0. || self.slide > 0. || v < 20. {
            self.drifting = false;
            self.drift_dir = 0.;
            self.drift_counter = 0.;
        } else if !self.drifting {
            let brake_drift = brake > 0.08 && self.steer.abs() > 0.28;
            let hard_bend_drift = self.steer.abs() > 0.72
                && v * v * curve.abs() > 34.
                && self.steer * curve > 0.;
            if v > 24. && (brake_drift || hard_bend_drift) {
                self.drifting = true;
                self.drift_dir = self.steer.signum();
                self.drift_counter = 0.;
            }
        } else {
            let into = self.steer * self.drift_dir;
            if into < -0.55 && brake < 0.08 {
                self.drift_counter += dt;
            } else {
                self.drift_counter = (self.drift_counter - dt * 2.).max(0.);
            }
            let straightened = stick.abs() < 0.14 && self.steer.abs() < 0.18 && brake < 0.08;
            let snapped_out = self.drift_counter > 0.22;
            if straightened || snapped_out {
                self.drifting = false;
                self.drift_dir = 0.;
                self.drift_counter = 0.;
            }
        }

        let (target_slip, slip_rate) = if self.slide > 0. {
            (1., 8.)
        } else if self.drifting {
            let into = (self.steer * self.drift_dir).clamp(-1., 1.);
            let drift_resp = if track.id == 6 { 10. } else { 8. };
            (
                (0.68 + 0.17 * into + 0.06 * brake).clamp(0.55, 0.85),
                drift_resp,
            )
        } else {
            let demand =
                v * v * curve_eff.abs() / 48. + self.steer.abs() * 0.12 + brake * brake * 0.12;
            (((demand - 0.55) * 0.25).clamp(0., 0.24), 12.)
        };
        self.slip += (target_slip - self.slip) * dt * slip_rate;
        // Track 1 (Neo-Kowloon): wet tunnels reduce lateral grip for silky tunnel drifts.
        let in_wet_tunnel = track.id == 1 && self.s.rem_euclid(800.) > 565.;
        let grip = (1. - 0.54 * self.slip) * if in_wet_tunnel { 0.88 } else { 1. };

        // 6-speed torque curve matching audio.ts (13.7 m/s per gear) + Flow tier bonus.
        let flow_bonus = [0.0, 0.03, 0.06, 0.09][self.flow_tier.min(3) as usize];
        let g = self.gear.clamp(1, 6) as usize;
        let gear_lo = (g - 1) as f32 * GEAR_SPAN;
        let u = ((v - gear_lo) / GEAR_SPAN).clamp(0., 1.);
        let rpm_band = 0.92 + 0.14 * (1. - ((u - 0.68) / 0.68).powi(2)).max(0.);
        let shift_mult = if self.shift_cut > 0. { 0.35 } else { 1. };
        let push = gas
            * 13.3
            * (1. + flow_bonus)
            * GEAR_TORQUE[g - 1]
            * rpm_band
            * shift_mult
            + if turbo { 25. } else { 0. };

        let curb_rumble = self.height == 0. && self.x.abs() > track.width - 1. && v > 8.;
        let slip_drag = if self.slide > 0. {
            self.slip * 8.
        } else if self.drifting {
            self.slip * 4.8
        } else {
            self.slip * 6.
        };
        // Track 3 (Mount Fuji): pronounced downhill acceleration on switchback descents.
        let slope_g = if track.id == 2 {
            6.
        } else if track.id == 3 && p[5] < 0. {
            11.2
        } else {
            9.81
        };
        let drag = 1.3
            + 0.00298 * v * v * drag_scale
            + slip_drag
            + if curb_rumble { 1.5 } else { 0. }
            + slope_g * p[5].sin();
        let engine_brake = (1. - gas) * (1. - brake) * (v * 0.045).min(2.4);
        // Track 6 (Brooklyn Bridge): responsive urban braking bite.
        let brake_power = self.brake_force() * if track.id == 6 { 1.08 } else { 1. };
        let acc = push - drag - brake * brake_power - engine_brake;
        self.speed = (v + dt * acc).clamp(0., 83. * (1. + flow_bonus));

        // Upshift / downshift transitions with hysteresis to prevent chatter.
        let up_threshold = self.gear as f32 * GEAR_SPAN;
        let down_threshold = (self.gear.saturating_sub(1)) as f32 * GEAR_SPAN - 2.6;
        if self.gear < 6 && self.speed >= up_threshold {
            self.gear = (1 + (self.speed / GEAR_SPAN) as u8).clamp(1, 6);
            if can_drive && gas > 0.25 && input.brake == 0. && self.height == 0. {
                self.shift_cut = 0.04;
                self.events |= SHIFT;
                self.pitch_vel += 0.55;
            }
        } else if self.gear > 1 && self.speed < down_threshold {
            self.sync_gear();
        }

        // Spring-damper pitch suspension (launch/turbo squat, braking nose-dive, curb rumble).
        let curb_osc = if curb_rumble {
            (self.s * 3.8 + time * 42.).sin() * 0.022 * (v / 45.).clamp(0.2, 1.)
        } else {
            0.
        };
        let (spring_k, spring_c) = if self.height > 0. {
            (24., 7.)
        } else {
            (76., 12.5)
        };
        let pitch_target = if self.height > 0. {
            (self.vy * 0.028).clamp(-0.12, 0.13)
        } else {
            (acc * 0.0052 + if turbo { 0.025 } else { 0. } + curb_osc).clamp(-0.14, 0.13)
        };
        self.pitch_vel += ((pitch_target - self.pitch) * spring_k - self.pitch_vel * spring_c) * dt;
        self.pitch = (self.pitch + self.pitch_vel * dt).clamp(-0.16, 0.15);

        let authority = (v / 11.).min(1.);
        let wobble = (time * 32. + self.s * 0.055).sin() * ((v - 54.) * 0.00145).max(0.);
        let target =
            (-0.63 * self.steer - curve * v * v * 0.013).clamp(-0.86, 0.86) * authority + wobble;
        // Damped roll response. A brief opposite lock initiates the roll.
        self.roll_rate += ((target - self.lean) * 124. - self.roll_rate * 18.) * dt;
        self.lean += self.roll_rate * dt;
        let counter = (self.steer - previous) * -0.72;
        let line = if self.drifting {
            // Controllable drift arc: steer into drift_dir to tighten, countersteer to widen.
            let base_carve = self.drift_dir * (3.6 + 0.025 * v);
            let modulate = self.steer * (6.2 + 0.024 * v);
            (base_carve + modulate) * authority
        } else {
            self.steer * (8.6 + 0.034 * v) * authority
        };
        // Saturating lateral force keeps counter-steering effective in a
        // hairpin. Releasing the throttle or braking buys extra line control.
        let outward = (-curve_eff * v * v * (0.095 + 0.14 * self.slip)).clamp(-9.5, 9.5)
            * (0.72 + 0.28 * gas - 0.18 * brake)
            * drift_scale;
        let skid = if self.slide > 0. {
            7. * (time * 10.).sin()
        } else {
            0.
        };
        // Track 0 (Pacific Coast): mild clifftop crosswind gust at high speed.
        let crosswind = if track.id == 0 && v > 45. {
            (self.s * 0.017 + time * 0.7).sin() * 0.55 * ((v - 45.) / 20.).clamp(0.25, 1.)
        } else {
            0.
        };
        let damping = if !can_drive {
            1.65
        } else if unwinding || stick * self.vx < 0. {
            15. * grip
        } else {
            10. * grip
        };
        self.vx += (line + outward + skid + crosswind - self.vx) * damping * dt;
        self.vx = self.vx.clamp(-16., 16.);
        self.x += self.vx * dt;
        let target_yaw = if self.drifting {
            let into = (self.steer * self.drift_dir).clamp(-1., 1.);
            let slide_t = ((self.slip - 0.55) / 0.30).clamp(0., 1.);
            let drift_angle = (0.38 + 0.11 * slide_t + 0.03 * into).clamp(0.38, 0.52);
            -self.drift_dir * drift_angle + wobble
        } else {
            -self.vx / (v + 8.) - counter + self.slip * 0.18 * self.steer + wobble
        };
        self.yaw += (target_yaw - self.yaw) * dt * 11.;
        self.s += self.speed * dt * (1. - (self.vx / 42.).powi(2))
            / (1. - curve * self.x).clamp(0.84, 1.16);
        if matches!(track.id, 2 | 3 | 6) {
            let next = track.at(self.s);
            let gravity = if track.id == 2 { 6. } else { 9.81 };
            let (threshold, lookback, max_vy, min_speed, launch_gain) = match track.id {
                2 => (6., 12., 6., 0., 1.),
                6 => (3.0, 48., 3.5, 48., 1.24),
                _ => (3.2, 48., 3.2, 52., 1.18),
            };
            // Integrate along the road normal. Launch once at the crest, using
            // the approach grade over the preceding metres. World tracks (Mount
            // Fuji and Brooklyn Bridge) use real gravity for a subtle hop.
            let crest = p[5] > 0.
                && next[5] <= 0.
                && v > min_speed
                && (p[5] - next[5]) * v > threshold * dt;
            if self.height > 0. || crest {
                if self.height == 0. {
                    self.vy =
                        (v * track.at(self.s - lookback)[5].sin() * launch_gain).clamp(0., max_vy);
                    self.air_peak = 0.;
                }
                self.vy -= gravity * dt;
                self.height = (self.height + self.vy * dt).max(0.);
                self.air_peak = self.air_peak.max(self.height);
                if self.height == 0. {
                    self.pitch_vel -= (0.85 + self.air_peak * 1.35).min(2.4);
                    if self.air_peak > 0.32
                        && self.crash == 0.
                        && self.stun == 0.
                        && self.lean.abs() < 0.45
                        && (gas > 0.3 || input.boost)
                    {
                        let land_turbo = if track.id == 2 { 0.75 } else { 0.55 };
                        self.nitro = (self.nitro + 14.).min(100.);
                        self.turbo = self.turbo.max(land_turbo);
                        self.events |= LAND_BOOST;
                    }
                    self.air_peak = 0.;
                }
            }
        }
        if self.x.abs() > track.width {
            let dir = self.x.signum();
            let intensity = (dir * self.vx).max(0.);
            self.x = dir * (track.width - 0.06);
            let shoved = self.shove_timer > 0. && self.last_attacker >= 0;
            if intensity > 1. && (self.stun <= 0. || shoved) && self.speed > 3. {
                self.events |= WALL;
                let bonus = if shoved { 28. } else { 0. };
                self.damage(3. + 1.15 * intensity + bonus, -dir);
                self.speed *= 0.92;
                self.drifting = false;
                self.drift_dir = 0.;
                self.drift_counter = 0.;
                if shoved {
                    self.shove_timer = 0.;
                }
            }
            self.vx = -dir * (2.5 + intensity * 0.52);
        }
        if self.shove_timer == 0. && self.crash == 0. {
            self.last_attacker = -1;
        }
    }
}
