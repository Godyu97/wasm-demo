use crate::{DT, combat::*, track::Track};

#[derive(Clone, Copy, Default)]
pub struct Bike {
    pub tune: u8,
    pub height: f32,
    vy: f32,
    pub s: f32,
    pub x: f32,
    pub speed: f32,
    pub vx: f32,
    pub lean: f32,
    pub roll_rate: f32,
    pub pitch: f32,
    pub steer: f32,
    pressure: f32,
    pub slip: f32,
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
        Self {
            x,
            s,
            speed: 36.,
            hp: 100.,
            stamina: 100.,
            nitro: 100.,
            ai_wait: 1.4 + i as f32 * 0.14,
            weapon: i % 4,
            ..Default::default()
        }
    }
    pub fn integrate(&mut self, track: &Track, input: Input, time: f32) {
        let dt = DT;
        for timer in [
            &mut self.stun,
            &mut self.shield,
            &mut self.slide,
            &mut self.cooldown,
            &mut self.turbo,
            &mut self.exhausted,
            &mut self.ai_wait,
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
                    ..Default::default()
                };
            }
            return;
        }
        // Street, grip, sprint. More downforce trades straight-line speed
        // for braking and less drift. All three share the same hard limiter.
        let (drag_scale, drift_scale, response) = match self.tune {
            1 => (1.16, 0.72, 15.),
            2 => (0.85, 1.18, 10.),
            _ => (1., 1., 12.),
        };
        let p = track.at(self.s);
        let curve = p[6];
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
        // Combined slip: trail braking and excess lateral load reduce available grip.
        let demand = v * v * curve.abs() / 36. + self.steer.abs() * 0.18 + brake * brake * 0.16;
        let drift = if self.slide > 0. {
            1.
        } else {
            ((demand - 0.88) * 1.45).clamp(0., 0.82)
        };
        self.slip += (drift - self.slip) * dt * 6.;
        let grip = 1. - 0.54 * self.slip;
        let push = gas * (17.0 - 0.095 * v) + if turbo { 24. } else { 0. };
        let drag = 1.3
            + 0.00266 * v * v * drag_scale
            + self.slip * 8.
            + (if track.id == 2 { 6. } else { 9.81 }) * p[5].sin();
        let engine_brake = (1. - gas) * (1. - brake) * (v * 0.045).min(2.4);
        let acc = push - drag - brake * self.brake_force() - engine_brake;
        self.speed = (v + dt * acc).clamp(0., 83.);
        self.pitch += ((acc * 0.004).clamp(-0.09, 0.07) - self.pitch) * dt * 7.;
        let authority = (v / 11.).min(1.);
        let wobble = (time * 32. + self.s * 0.055).sin() * ((v - 54.) * 0.00145).max(0.);
        let target =
            (-0.63 * self.steer - curve * v * v * 0.013).clamp(-0.86, 0.86) * authority + wobble;
        // Damped roll response. A brief opposite lock initiates the roll.
        self.roll_rate += ((target - self.lean) * 124. - self.roll_rate * 18.) * dt;
        self.lean += self.roll_rate * dt;
        let counter = (self.steer - previous) * -0.72;
        let line = self.steer * (8.6 + 0.034 * v) * authority;
        // Saturating lateral force keeps counter-steering effective in a
        // hairpin. Releasing the throttle or braking buys extra line control.
        let outward = (-curve * v * v * (0.095 + 0.14 * self.slip)).clamp(-9.5, 9.5)
            * (0.72 + 0.28 * gas - 0.18 * brake)
            * drift_scale;
        let skid = if self.slide > 0. {
            7. * (time * 10.).sin()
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
        self.vx += (line + outward + skid - self.vx) * damping * dt;
        self.vx = self.vx.clamp(-16., 16.);
        self.x += self.vx * dt;
        self.yaw += ((-self.vx / (v + 8.) - counter + self.slip * 0.28 * self.steer + wobble)
            - self.yaw)
            * dt
            * 11.;
        self.s += self.speed * dt * (1. - (self.vx / 42.).powi(2))
            / (1. - curve * self.x).clamp(0.84, 1.16);
        if matches!(track.id, 2 | 3 | 6) {
            let next = track.at(self.s);
            let gravity = if track.id == 2 { 6. } else { 9.81 };
            let (threshold, lookback, max_vy, min_speed) = if track.id == 2 {
                (6., 12., 6., 0.)
            } else {
                (3.2, 48., 3.2, 52.)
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
                    self.vy = (v * track.at(self.s - lookback)[5].sin()).clamp(0., max_vy);
                }
                self.vy -= gravity * dt;
                self.height = (self.height + self.vy * dt).max(0.);
                if self.height == 0. {
                    self.pitch = -0.09;
                }
            }
        }
        if self.x.abs() > track.width {
            let dir = self.x.signum();
            let intensity = (dir * self.vx).max(0.);
            self.x = dir * (track.width - 0.06);
            if intensity > 1. && self.stun <= 0. && self.speed > 3. {
                self.events |= WALL;
                self.damage(3. + 1.15 * intensity, -dir);
                self.speed *= 0.92;
            }
            self.vx = -dir * (2.5 + intensity * 0.52);
        }
    }
}
