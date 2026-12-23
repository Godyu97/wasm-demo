mod ai;
mod challenge;
mod combat;
mod items;
mod physics;
mod track;

use challenge::{Challenge, GATES, RADIUS};
use combat::*;
use items::*;
use physics::{Bike, Input};
pub use track::bank_angle;
use track::Track;
#[cfg(target_arch = "wasm32")]
use wasm_bindgen::prelude::*;

const DT: f32 = 1. / 120.;
const N: usize = 8;
const LAPS: usize = 3;
const STRIDE: usize = 32;
const HEADER: usize = 8;
const SIZE: usize = HEADER + N * STRIDE + BOXES * 4 + N * 3;
const LEFT: u32 = 1;
const RIGHT: u32 = 2;
const GAS: u32 = 4;
const BRAKE: u32 = 8;
const NITRO: u32 = 16;
const JAB_LEFT: u32 = 32;
const JAB_RIGHT: u32 = 64;
const SWITCH: u32 = 128;
const ACTION: u32 = 256;
const START_BOOST: u32 = 512;

#[cfg_attr(target_arch = "wasm32", wasm_bindgen)]
pub struct Race {
    track: Track,
    weapon: usize,
    level: u8,
    solo: bool,
    standing: bool,
    axes: [f32; 3],
    tune: u8,
    lap_count: usize,
    challenge: Challenge,
    laps: [f32; LAPS],
    peak: f32,
    kos: u32,
    clashes: u32,
    hits_on_player: [u8; N],
    nemesis: Option<usize>,
    bikes: [Bike; N],
    boxes: [Pickup; BOXES],
    oil: [Slick; N],
    ticks: u32,
    position: usize,
    freeze: f32,
    touching: [u8; N],
    remainder: f64,
    pending: u32,
    states: [[f32; SIZE]; 2],
    current: usize,
}

impl Default for Race {
    fn default() -> Self {
        Self::new()
    }
}

#[cfg_attr(target_arch = "wasm32", wasm_bindgen)]
impl Race {
    #[cfg_attr(target_arch = "wasm32", wasm_bindgen(constructor))]
    pub fn new() -> Self {
        let mut r = Self {
            track: Track::new(0),
            weapon: 0,
            level: 1,
            solo: false,
            standing: false,
            axes: [0.; 3],
            tune: 0,
            lap_count: LAPS,
            challenge: Challenge::default(),
            laps: [0.; LAPS],
            peak: 0.,
            kos: 0,
            clashes: 0,
            hits_on_player: [0; N],
            nemesis: None,
            bikes: std::array::from_fn(Bike::grid),
            boxes: [Pickup::default(); BOXES],
            oil: [Slick::default(); N],
            ticks: 0,
            position: N,
            freeze: 0.,
            touching: [0; N],
            remainder: 0.,
            pending: 0,
            states: [[0.; SIZE]; 2],
            current: 0,
        };
        r.reset();
        r
    }
    pub fn configure(&mut self, track_id: u8, weapon_id: u8) {
        let id = track_id.min(GATES.len() as u8 - 1);
        if self.track.id != id {
            self.track = Track::new(id);
        }
        self.weapon = weapon_id as usize % MOVES.len();
        self.reset();
    }
    // The browser selects a standing start after configuring the circuit.
    // configure() alone still supports the original rolling-start replays.
    pub fn contest(&mut self, level: u8, laps: usize, solo: bool) {
        self.level = level.min(2);
        self.solo = solo;
        self.standing = true;
        self.lap_count = if solo { 1 } else { laps.clamp(1, LAPS) };
        self.reset();
    }
    // Setup is locked after the first physics tick.
    pub fn setup(&mut self, tune: u8) {
        if self.ticks == 0 {
            self.tune = tune.min(2);
            self.bikes[0].tune = self.tune;
        }
    }
    pub fn axes(&mut self, steer: f32, throttle: f32, brake: f32) {
        let valid = |v: f32, min: f32| if v.is_finite() { v.clamp(min, 1.) } else { 0. };
        self.axes = [valid(steer, -1.), valid(throttle, 0.), valid(brake, 0.)];
    }
    pub fn gate_count(&self) -> usize {
        GATES[self.track.id as usize].len()
    }
    pub fn gate_distance(&self, index: usize) -> f32 {
        GATES[self.track.id as usize]
            .get(index)
            .copied()
            .unwrap_or_default()
            .0
    }
    pub fn gate_offset(&self, index: usize) -> f32 {
        GATES[self.track.id as usize]
            .get(index)
            .copied()
            .unwrap_or_default()
            .1
    }
    pub fn gate_radius(&self) -> f32 {
        RADIUS
    }
    pub fn gates(&self) -> u32 {
        self.challenge.gates
    }
    pub fn chain(&self) -> u32 {
        self.challenge.chain
    }
    pub fn longest_chain(&self) -> u32 {
        self.challenge.longest
    }
    pub fn draft(&self) -> f32 {
        self.challenge.charge
    }
    pub fn draft_passes(&self) -> u32 {
        self.challenge.passes
    }
    pub fn clean_turns(&self) -> u32 {
        self.challenge.clean
    }
    pub fn drift_charge(&self) -> f32 {
        self.challenge.drift_charge
    }
    pub fn drift_boosts(&self) -> u32 {
        self.challenge.drift_boosts
    }
    pub fn flow(&self) -> f32 {
        self.challenge.flow
    }
    pub fn flow_tier(&self) -> u8 {
        self.challenge.flow_tier()
    }
    pub fn near_misses(&self) -> u32 {
        self.challenge.near_misses
    }
    pub fn clashes(&self) -> u32 {
        self.clashes
    }
    pub fn nemesis(&self) -> i32 {
        self.nemesis.map_or(-1, |idx| idx as i32)
    }
    pub fn turn_count(&self) -> usize {
        self.track.bends.len()
    }
    // Positive = right, negative = left. Zero means no bends before the finish.
    pub fn turn_speed(&self) -> f32 {
        self.next_bend().map_or(0., |(bend, _)| {
            bend.speed(self.tune) * bend.curve.signum() * 3.6
        })
    }
    pub fn turn_distance(&self) -> f32 {
        self.next_bend().map_or(0., |(_, gap)| gap)
    }
    pub fn brake_now(&self) -> bool {
        let Some((bend, gap)) = self.next_bend() else {
            return false;
        };
        let v = self.bikes[0].speed;
        let target = bend.speed(self.tune);
        // Reserve time for the player's reaction and brake-pressure ramp.
        let decel = self.bikes[0].brake_force();
        v > target + 1. && gap <= v * 0.42 + (v * v - target * target) / (2. * decel)
    }

    pub fn lap_time(&self, index: usize) -> f32 {
        self.laps.get(index).copied().unwrap_or_default()
    }
    pub fn knockdowns(&self) -> u32 {
        self.kos
    }
    pub fn top_speed(&self) -> f32 {
        self.peak
    }
    pub fn reset(&mut self) {
        self.bikes = std::array::from_fn(Bike::grid);
        self.bikes[0].weapon = self.weapon;
        self.bikes[0].tune = self.tune;
        self.axes = [0.; 3];
        self.challenge = Challenge::default();
        if self.standing {
            for b in &mut self.bikes {
                b.speed = 0.;
                b.sync_gear();
            }
        }
        self.laps.fill(0.);
        self.kos = 0;
        self.clashes = 0;
        self.hits_on_player.fill(0);
        self.nemesis = None;
        self.peak = self.bikes[0].speed;
        let edge = (self.track.width - 1.75).max(3.5);
        self.boxes = std::array::from_fn(|i| {
            let row = i / 3;
            let col = i % 3;
            let s = 92. + row as f32 * self.track.length / (BOXES / 3) as f32;
            let curve = self.track.at(s)[6];
            let dir = if curve.abs() > 0.0015 {
                curve.signum()
            } else if row % 2 == 0 {
                1.
            } else {
                -1.
            };
            // Riskier outer/inner lines carry aggressive high-value pickups (Nitro/EMP);
            // the center line carries balanced pickups along the apex.
            let x = match col {
                0 => -dir * edge * 0.78,
                1 => (curve * 120.).clamp(-0.9, 0.9),
                _ => dir * edge * 0.74,
            };
            let kind = match col {
                1 => 1 + ((i + i / 6 + 3) % 4) as u8,
                0 => if row % 2 == 0 { 1 } else { 3 },
                _ => if row % 3 == 0 { 3 } else if row % 3 == 1 { 1 } else { 2 },
            };
            Pickup {
                s,
                x,
                kind,
                wait: 0.,
            }
        });
        self.oil.fill(Slick::default());
        self.ticks = 0;
        self.position = if self.solo { 1 } else { N };
        self.freeze = 0.;
        self.touching.fill(0);
        self.remainder = 0.;
        self.pending = 0;
        self.write_state();
        self.write_state();
    }

    pub fn grid_weapon(&mut self) {
        if self.ticks == 0 {
            self.bikes[0].weapon = (self.bikes[0].weapon + 1) % MOVES.len();
            self.write_state();
            self.write_state();
        }
    }
    pub fn track_ptr(&self) -> *const f32 {
        self.track.points.as_ptr().cast()
    }
    pub fn track_count(&self) -> usize {
        self.track.points.len()
    }
    pub fn state_ptr(&self) -> *const f32 {
        self.states.as_ptr().cast()
    }
    pub fn state_size(&self) -> usize {
        SIZE
    }
    pub fn current(&self) -> usize {
        self.current
    }

    // Inputs are a held mask and a latched rising-edge mask. Even a keypress
    // shorter than one physics tick survives until the next tick is consumed.
    pub fn advance(&mut self, seconds: f64, held: u32, pressed: u32) -> f32 {
        self.pending |= pressed;
        for b in &mut self.bikes {
            b.events = 0;
        }
        let dt = seconds.clamp(0., 0.25);
        let frozen = (self.freeze as f64).min(dt);
        self.freeze = (self.freeze - frozen as f32).max(0.);
        self.remainder += (dt - frozen) * 120.;
        while self.remainder >= 1. && self.bikes[0].finish == 0. {
            self.remainder -= 1.;
            self.tick(held | self.pending);
            self.pending = 0;
            self.write_state();
            if self.freeze > 0. {
                let pause = (self.freeze as f64 * 120.).min(self.remainder);
                self.freeze = (self.freeze - (pause / 120.) as f32).max(0.);
                self.remainder -= pause;
            }
        }
        // Events describe this presentation frame, including sub-tick frames.
        for i in 0..N {
            self.states[self.current][HEADER + i * STRIDE + 24] = self.bikes[i].events as f32;
        }
        self.remainder.min(1.) as f32
    }
}

impl Race {
    #[cfg(not(target_arch = "wasm32"))]
    pub fn snapshots(&self) -> (&[f32], &[f32]) {
        (&self.states[self.current ^ 1], &self.states[self.current])
    }

    #[cfg(not(target_arch = "wasm32"))]
    pub fn track_samples(&self) -> &[f32] {
        self.track.points.as_flattened()
    }

    pub(crate) fn record_rival_hit_on_player(&mut self, attacker: usize) {
        if attacker > 0 && attacker < N {
            self.hits_on_player[attacker] = self.hits_on_player[attacker].saturating_add(1);
            if self.hits_on_player[attacker] >= 2 {
                let cur_hits = self.nemesis.map_or(0, |n| self.hits_on_player[n]);
                if self.nemesis.is_none() || self.hits_on_player[attacker] >= cur_hits {
                    self.nemesis = Some(attacker);
                }
            }
        }
    }

    pub(crate) fn award_ko(&mut self, victim: usize) {
        self.kos += 1;
        let is_nemesis = self.nemesis == Some(victim);
        let mult = if is_nemesis { 2. } else { 1. };
        let p = &mut self.bikes[0];
        p.nitro = (p.nitro + 35. * mult).min(100.);
        p.hp = (p.hp + 25. * mult).min(100.);
        p.turbo = p.turbo.max(1.0);
        p.events |= KO_BOUNTY;
        self.freeze = self.freeze.max(0.06);
        if is_nemesis {
            self.nemesis = None;
            self.hits_on_player[victim] = 0;
        }
    }

    fn tick(&mut self, keys: u32) {
        let saved_events: [u32; N] = std::array::from_fn(|i| self.bikes[i].events);
        for b in &mut self.bikes {
            b.events = 0;
        }
        self.ticks += 1;
        let time = self.ticks as f32 * DT;
        let old = self.bikes;
        if self.standing
            && self.ticks == 1
            && keys & START_BOOST != 0
            && keys & BRAKE == 0
            && self.axes[2] == 0.
        {
            self.bikes[0].turbo = 0.85;
            self.bikes[0].events |= LAUNCH;
        }
        let mut wall_slam_kos = [false; N];
        for i in 0..if self.solo { 1 } else { N } {
            if old[i].finish > 0. {
                continue;
            }
            let ai = if i == 0 {
                None
            } else {
                Some(ai::pilot(
                    i,
                    &old,
                    &self.track,
                    &self.oil,
                    time,
                    self.level,
                    self.standing,
                ))
            };
            if ai.as_ref().map_or(keys & ACTION != 0, |a| a.use_item) {
                self.deploy(i);
            }
            let b = &mut self.bikes[i];
            let input = if let Some(a) = ai {
                if a.attack != 0. {
                    b.attack(a.attack);
                    b.ai_wait = (2.1 - ai::personality(i).aggression * 0.95).clamp(0.95, 2.2);
                }
                a.drive
            } else {
                if !self.solo && keys & SWITCH != 0 && b.attack_side == 0. {
                    b.weapon = (b.weapon + 1) % 4;
                }
                if !self.solo && keys & (JAB_LEFT | JAB_RIGHT) != 0 {
                    b.attack(if keys & JAB_LEFT != 0 { -1. } else { 1. });
                }
                let held = |bit| if keys & bit != 0 { 1. } else { 0. };
                let brake = self.axes[2].max(held(BRAKE));
                Input {
                    steer: if keys & (LEFT | RIGHT) != 0 {
                        held(RIGHT) - held(LEFT)
                    } else {
                        self.axes[0]
                    },
                    gas: self.axes[1].max(held(GAS)) * (1. - brake),
                    brake,
                    boost: keys & NITRO != 0,
                }
            };
            if i != 0 && self.standing {
                let behind = old[0].s - b.s;
                let (start_gap, refill_slope, max_refill) = match self.level {
                    0 => (42., 0.72, 34.5),
                    1 => (22., 0.78, 35.5),
                    _ => (6., 0.85, 36.0),
                };
                if behind > start_gap {
                    let rate = ((behind - start_gap) * refill_slope).clamp(10., max_refill);
                    b.nitro = (b.nitro + DT * rate).min(100.);
                }
                if behind > 115. {
                    b.turbo = b.turbo.max(0.22);
                    // Faster off-screen recovery so crashed rivals rejoin the visible pack.
                    if b.crash > 0. {
                        b.crash = (b.crash - DT * 0.9).max(0.);
                    }
                }
                b.flow_tier = match self.level {
                    0 => {
                        if behind > 90. {
                            3
                        } else if behind > 65. {
                            2
                        } else if behind > 42. {
                            1
                        } else {
                            0
                        }
                    }
                    1 => {
                        if behind > 60. {
                            3
                        } else if behind > 35. {
                            2
                        } else if behind > 18. {
                            1
                        } else {
                            0
                        }
                    }
                    _ => {
                        if behind > 25. {
                            3
                        } else if behind > 0. {
                            2
                        } else {
                            1
                        }
                    }
                };
            }
            b.fight();
            b.integrate(&self.track, input, time);
            if i != 0 && self.standing && b.crash == 0. {
                let behind = old[0].s - b.s;
                if behind > 125. {
                    let bonus_v = ((behind - 125.) * 0.16).clamp(0., 9.5);
                    b.speed = (b.speed + bonus_v * DT * 4.).min(96.);
                }
            }
            if i != 0 && old[i].crash == 0. && b.crash > 0. && b.last_attacker == 0 {
                wall_slam_kos[i] = true;
            }
            if i == 0 {
                self.peak = self.peak.max(b.speed);
                let lap = (old[0].s / self.track.length) as usize;
                if lap < self.lap_count && b.s >= self.track.length * (lap + 1) as f32 {
                    self.laps[lap] = time - self.laps[..lap].iter().sum::<f32>();
                }
            }
            if b.s >= self.track.length * self.lap_count as f32 && b.finish == 0. {
                b.finish = time;
            }
        }
        for (i, ko) in wall_slam_kos.into_iter().enumerate() {
            if ko {
                self.award_ko(i);
            }
        }
        self.step_emp();
        self.skills();
        if !self.solo {
            self.contacts();
            self.near_miss_check();
            self.pickups();
            let player = self.bikes[0];
            self.position = 1 + self.bikes[1..]
                .iter()
                .filter(|b| b.finish > 0. && b.finish != player.finish || b.s > player.s)
                .count();
        }
        let player_tick_events = self.bikes[0].events;
        self.update_flow(player_tick_events);
        for i in 0..N {
            self.bikes[i].events |= saved_events[i];
        }
    }

    fn contacts(&mut self) {
        // One bit per pair, with a small release margin so the separation
        // impulse doesn't cause a fresh burst of sparks on every tick.
        let mut touching = [0u8; N];
        for (i, row) in touching.iter_mut().enumerate() {
            if self.bikes[i].crash > 0. || self.bikes[i].finish > 0. {
                continue;
            }
            for j in 0..N {
                if i == j {
                    continue;
                }
                let a = self.bikes[i];
                let b = &mut self.bikes[j];
                if b.crash > 0. || b.finish > 0. {
                    continue;
                }
                let dz = self.track.delta(a.s, b.s);
                if (a.height - b.height).abs() > 1. || dz.abs() > 2.7 {
                    continue;
                }
                let dx = b.x - a.x;
                let ongoing = self.touching[i] & (1 << j) != 0;
                if ongoing && dz.abs() < 2.05 && dx.abs() < 1.18 {
                    *row |= 1 << j;
                }
                if a.touches(dx, dz) {
                    let bm = &MOVES[b.weapon];
                    let rival_attacking = b.attack_side != 0. && b.attack_time < bm.wind + bm.active;
                    // Fist (0) Parry / Clash against an incoming rival swing.
                    if i == 0 && a.weapon == 0 && rival_attacking {
                        let push_dir = if dx != 0. { dx.signum() } else { a.attack_side };
                        b.attack_side = 0.;
                        b.attack_time = 0.;
                        b.connected = false;
                        b.stun = b.stun.max(0.65);
                        b.vx += push_dir * 6.5;
                        self.bikes[0].stamina = (self.bikes[0].stamina + 12.).min(100.);
                        self.bikes[0].nitro = (self.bikes[0].nitro + 10.).min(100.);
                        self.bikes[0].connected = true;
                        self.bikes[0].events |= CLASH;
                        self.freeze = self.freeze.max(0.045);
                        self.clashes += 1;
                    } else if b.shield <= 0. || a.weapon == 3 {
                        // Bat (3) shatters enemy shields before dealing impact damage.
                        if a.weapon == 3 && b.shield > 0. {
                            b.shield = 0.;
                        }
                        let m = &MOVES[a.weapon];
                        b.damage(
                            m.damage * if i == 0 { 1. } else { 0.68 },
                            a.attack_side * m.impulse,
                        );
                        b.last_attacker = i as i8;
                        b.shove_timer = 0.9;
                        // Chain (2) whips target: zeroes turbo, cuts nitro, induces oil-like wobble.
                        if a.weapon == 2 {
                            b.turbo = 0.;
                            b.nitro *= 0.65;
                            b.slide = b.slide.max(0.9);
                        }
                        let victim_ko = b.crash > 0.;
                        self.bikes[i].connected = true;
                        self.bikes[i].events |= STRIKE;
                        if i == 0 {
                            let hitstop = [0.025, 0.025, 0.04, 0.06][a.weapon];
                            self.freeze = self.freeze.max(hitstop);
                            if victim_ko {
                                self.award_ko(j);
                            }
                        } else if j == 0 {
                            self.record_rival_hit_on_player(i);
                            if a.weapon >= 2 {
                                self.freeze = self.freeze.max(if a.weapon == 3 { 0.06 } else { 0.04 });
                            }
                        }
                    }
                } else if i < j && dz.abs() < 1.95 && dx.abs() < 1.08 {
                    let side = if dx >= 0. { 1. } else { -1. };
                    *row |= 1 << j;
                    let bump = !ongoing
                        && ((a.vx - b.vx) * side > 1. || (a.speed - b.speed) * dz.signum() > 3.);
                    if bump {
                        b.events |= if side > 0. { BUMP_LEFT } else { BUMP_RIGHT };
                    }
                    let separate = side * (1.08 - dx.abs()) * 0.5;
                    let impulse = side * (0.7 + ((a.vx - b.vx) * side).max(0.) * 0.57);
                    b.x += separate;
                    b.vx += impulse;
                    if dz > 0. && a.speed > b.speed + 2. {
                        b.speed += 1.;
                    }
                    if dz < 0. && b.speed > a.speed + 2. {
                        b.speed *= 0.96;
                    }
                    self.bikes[i].x -= separate;
                    self.bikes[i].vx -= impulse;
                    if bump {
                        self.bikes[i].events |= if side > 0. { BUMP_RIGHT } else { BUMP_LEFT };
                    }
                    if dz > 0. && a.speed > self.bikes[j].speed + 1. {
                        self.bikes[i].speed *= 0.96;
                    }
                }
            }
        }
        self.touching = touching;
    }

    fn write_state(&mut self) {
        self.current ^= 1;
        let state = &mut self.states[self.current];
        state[..HEADER].copy_from_slice(&[
            self.ticks as f32 * DT,
            self.position as f32,
            self.track.length,
            self.lap_count as f32,
            self.bikes[0].finish,
            BOXES as f32,
            self.freeze,
            self.track.width,
        ]);
        for (i, b) in self.bikes.iter().enumerate() {
            let [x, y, z, tx, tz, pitch, _] = self.track.at(b.s);
            let (sy, cy) = (((-tx).atan2(-tz) + b.yaw) * 0.5).sin_cos();
            let (sx, cx) = ((pitch + b.pitch) * 0.5).sin_cos();
            let n = HEADER + i * STRIDE;
            state[n..n + STRIDE].copy_from_slice(&[
                x - tz * b.x,
                y + b.height,
                z + tx * b.x,
                cy * sx,
                sy * cx,
                -sy * sx,
                cy * cx,
                b.lean,
                b.speed,
                b.s,
                b.x,
                b.vx,
                b.slip,
                b.hp,
                b.stamina,
                b.nitro,
                b.boosting as u8 as f32,
                b.weapon as f32,
                b.attack_side,
                b.phase(),
                b.item as f32,
                b.cooldown,
                b.crash,
                b.stun,
                b.events as f32,
                b.hit,
                b.shield,
                b.steer,
                b.slide,
                (1. + (b.s / self.track.length).floor()).min(self.lap_count as f32),
                b.finish,
                b.pitch,
            ]);
        }
        let base = HEADER + STRIDE * N;
        for (i, p) in self.boxes.iter().enumerate() {
            let n = base + 4 * i;
            state[n..n + 4].copy_from_slice(&[p.s, p.x, p.kind as f32, p.wait]);
        }
        for (i, p) in self.oil.iter().enumerate() {
            let n = base + BOXES * 4 + 3 * i;
            state[n..n + 3].copy_from_slice(&[p.s, p.x, p.life]);
        }
    }
}

#[cfg(test)]
mod tests;
