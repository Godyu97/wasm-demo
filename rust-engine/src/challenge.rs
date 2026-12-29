// Distances in track metres, then lateral offset (+ right). Each route has
// deliberate apexes and lane changes, independent of the pickup spawns.
use crate::{
    DT, N, Race,
    combat::*,
    physics::Bike,
    track::{Bend, Track},
};

pub const GATES: [[(f32, f32); 10]; 7] = [
    [
        (145., 2.6),
        (392., 3.4),
        (678., -3.),
        (858., 2.8),
        (1085., 3.4),
        (1295., -3.2),
        (1650., 3.2),
        (1874., 2.7),
        (2090., -2.4),
        (2340., 3.1),
    ],
    [
        (212., 3.),
        (571., -3.2),
        (785., 2.8),
        (1020., 3.2),
        (1310., -3.),
        (1612., 3.),
        (1880., 3.3),
        (2170., -3.1),
        (2450., 2.8),
        (2850., 3.3),
    ],
    [
        (185., -3.),
        (540., 3.4),
        (875., -2.8),
        (1230., 3.7),
        (1570., -3.),
        (1890., 3.2),
        (2240., -3.5),
        (2710., 3.6),
        (3100., -3.4),
        (3500., 3.2),
    ],
    [
        (186., 2.8),
        (373., 2.7),
        (706., -3.2),
        (960., 3.1),
        (1290., 2.5),
        (1680., 3.2),
        (2015., -2.8),
        (2350., 2.8),
        (2780., -2.6),
        (3080., 3.1),
    ],
    [
        (146., -2.8),
        (417., 3.),
        (645., 2.7),
        (925., -3.1),
        (1300., 2.6),
        (1570., 3.),
        (1780., -3.),
        (2090., 3.),
        (2460., -2.8),
        (2820., 2.9),
    ],
    [
        (253., 3.3),
        (680., -3.5),
        (1090., 3.6),
        (1660., 3.2),
        (1870., -3.),
        (2050., -3.5),
        (2420., 3.4),
        (2790., 3.7),
        (3350., -3.2),
        (3820., 3.4),
    ],
    [
        (173., -2.7),
        (473., 2.8),
        (767., 3.),
        (1140., 3.2),
        (1450., -2.8),
        (1760., 3.),
        (2190., 3.2),
        (2500., -2.9),
        (2890., 2.7),
        (3310., 2.8),
    ],
];
pub const RADIUS: f32 = 1.8;

#[derive(Clone, Default)]
pub struct Challenge {
    pub gates: u32,
    pub chain: u32,
    pub longest: u32,
    pub charge: f32,
    pub passes: u32,
    pub clean: u32,
    pub drift_charge: f32,
    pub drift_boosts: u32,
    pub flow: f32,
    flow_hold: f32,
    pub near_misses: u32,
    near_miss_cd: [f32; N],
    apex_chain: u32,
    bend_index: usize,
    gate_index: usize,
    target: Option<usize>,
    window: f32,
}

impl Challenge {
    pub fn flow_tier(&self) -> u8 {
        if self.flow >= 0.95 {
            3
        } else if self.flow >= 0.66 {
            2
        } else if self.flow >= 0.33 {
            1
        } else {
            0
        }
    }

    pub fn add_flow(&mut self, amount: f32) {
        self.flow = (self.flow + amount).clamp(0., 1.);
        self.flow_hold = 3.8;
    }

    pub(crate) fn next_bend<'a>(
        &self,
        track: &'a Track,
        lap_count: usize,
        s: f32,
    ) -> Option<(&'a Bend, f32)> {
        let bends = &track.bends;
        let index = self.bend_index;
        if index >= bends.len() * lap_count {
            return None;
        }
        let bend = &bends[index % bends.len()];
        let lap = index / bends.len();
        Some((bend, bend.s + lap as f32 * track.length - s))
    }

    pub(crate) fn brake_now(&self, track: &Track, lap_count: usize, bike: &Bike) -> bool {
        let Some((bend, gap)) = self.next_bend(track, lap_count, bike.s) else {
            return false;
        };
        let v = bike.speed;
        let target = bend.speed(bike.tune);
        let decel = bike.brake_force();
        v > target + 1. && gap <= v * 0.42 + (v * v - target * target) / (2. * decel)
    }

    pub(crate) fn step_skills(
        &mut self,
        slot: usize,
        bikes: &mut [Bike; N],
        active: &[bool; N],
        track: &Track,
        lap_count: usize,
    ) {
        // 1. Clean apex check
        if let Some((bend, gap)) = self.next_bend(track, lap_count, bikes[slot].s)
            && gap <= 0.
        {
            let sign = bend.curve.signum();
            let target = bend.speed(bikes[slot].tune);
            self.bend_index += 1;
            let p = &mut bikes[slot];
            let inside = p.x * sign;
            if (0.7..track.width - 1.).contains(&inside)
                && -p.lean * sign > 0.21
                && (0.72..=1.24).contains(&(p.speed / target))
                && p.stun == 0.
                && p.slide == 0.
                && p.crash == 0.
                && p.height == 0.
            {
                self.apex_chain += 1;
                let nitro_gain = if track.id == 4 {
                    match self.apex_chain {
                        1 => 16.,
                        2 => 20.,
                        _ => 24.,
                    }
                } else {
                    16.
                };
                p.nitro = (p.nitro + nitro_gain).min(100.);
                p.turbo = p.turbo.max(0.38);
                self.clean += 1;
                p.events |= APEX;
            } else {
                self.apex_chain = 0;
            }
        }

        // 2. Drift boost charge / release
        {
            let p = &mut bikes[slot];
            if p.crash > 0. || p.slide > 0. || p.events & WALL != 0 {
                self.drift_charge = 0.;
            } else if p.drifting && p.slip > 0.34 && p.speed > 24. && p.stun == 0. && p.height == 0.
            {
                let rate = 0.48 + (p.slip - 0.34).clamp(0., 0.52);
                self.drift_charge = (self.drift_charge + DT * rate).min(1.);
            } else if !p.drifting && self.drift_charge >= 0.35 && p.stun == 0. && p.height == 0. {
                let (nitro_bonus, turbo_dur) = if self.drift_charge >= 0.92 {
                    (26., 1.10)
                } else if self.drift_charge >= 0.65 {
                    (18., 0.75)
                } else {
                    (10., 0.45)
                };
                p.nitro = (p.nitro + nitro_bonus).min(100.);
                p.turbo = p.turbo.max(turbo_dur);
                self.drift_boosts += 1;
                self.drift_charge = 0.;
                p.events |= DRIFT_BOOST;
            } else if !p.drifting {
                self.drift_charge = (self.drift_charge - DT * 0.32).max(0.);
            }
        }

        // 3. Boost gates
        {
            let gates = &GATES[track.id as usize];
            let p = &mut bikes[slot];
            let (s, x) = gates[self.gate_index % gates.len()];
            let lap = self.gate_index / gates.len();
            if lap < lap_count && p.s >= s + lap as f32 * track.length {
                self.gate_index += 1;
                if p.crash == 0. && (p.x - x).abs() <= RADIUS {
                    self.gates += 1;
                    self.chain += 1;
                    self.longest = self.longest.max(self.chain);
                    p.nitro = (p.nitro + 14.).min(100.);
                    p.hp = (p.hp + 6.).min(100.);
                    p.turbo = p.turbo.max(0.32 + 0.05 * self.chain.min(5) as f32);
                    p.events |= GATE;
                } else {
                    self.chain = 0;
                }
            }
            if p.crash > 0. {
                self.chain = 0;
                self.apex_chain = 0;
            }
        }

        // 4. Slipstream draft & overtake pass
        let p = bikes[slot];
        if p.speed < 16. || p.crash > 0. || p.stun > 0. {
            self.target = None;
            self.charge = 0.;
            self.window = 0.;
            return;
        }
        if let Some(i) = self.target.filter(|_| self.window > 0.) {
            self.window = (self.window - DT).max(0.);
            if active[i] && p.s > bikes[i].s && bikes[i].finish == 0. {
                let rider = &mut bikes[slot];
                rider.nitro = (rider.nitro + 20.).min(100.);
                rider.turbo = rider.turbo.max(0.55);
                rider.events |= PASS;
                self.passes += 1;
                self.window = 0.;
            }
            if self.window == 0. {
                self.charge = 0.;
                self.target = None;
            }
            return;
        }
        let mut distance = if track.id == 5 { 26. } else { 21. };
        let charge_time = if track.id == 5 { 0.42 } else { 0.55 };
        let mut nearest = None;
        for (i, b) in bikes.iter().enumerate() {
            if i == slot || !active[i] {
                continue;
            }
            let gap = b.s - p.s;
            if b.crash == 0.
                && b.finish == 0.
                && gap > 1.9
                && gap < distance
                && (p.x - b.x).abs() < 1.7
                && (b.height - p.height).abs() < 1.
            {
                nearest = Some(i);
                distance = gap;
            }
        }
        if let Some(i) = nearest {
            if self.target != Some(i) {
                self.charge = 0.;
            }
            self.target = nearest;
            self.charge = (self.charge + DT / charge_time).min(1.);
            if self.charge >= 1. {
                self.window = 2.4;
                bikes[slot].turbo = bikes[slot].turbo.max(0.68);
                bikes[slot].events |= DRAFT;
            }
        } else {
            self.charge = (self.charge - DT * 2.5).max(0.);
        }
    }

    pub(crate) fn step_near_miss(
        &mut self,
        slot: usize,
        bikes: &mut [Bike; N],
        active: &[bool; N],
        touching: &[u8; N],
        track: &Track,
    ) {
        for cd in &mut self.near_miss_cd {
            *cd = (*cd - DT).max(0.);
        }
        let p = bikes[slot];
        if p.crash > 0.
            || p.finish > 0.
            || p.speed <= 42.
            || p.events & (HIT | STRIKE | BUMP_LEFT | BUMP_RIGHT | CLASH) != 0
        {
            return;
        }
        for i in 0..N {
            if i == slot
                || !active[i]
                || self.near_miss_cd[i] > 0.
                || touching[slot] & (1 << i) != 0
            {
                continue;
            }
            let r = bikes[i];
            if r.crash > 0. || r.finish > 0. {
                continue;
            }
            let dz = track.delta(p.s, r.s).abs();
            let dx = (r.x - p.x).abs();
            let dh = (r.height - p.height).abs();
            let dv = (p.speed - r.speed).abs();
            if dz < 1.8 && (1.08..=2.35).contains(&dx) && dh < 1.0 && dv > 6.5 {
                self.near_miss_cd[i] = 2.5;
                self.near_misses += 1;
                bikes[slot].nitro = (bikes[slot].nitro + 8.).min(100.);
                bikes[slot].events |= NEAR_MISS;
            }
        }
    }

    pub(crate) fn step_flow(&mut self, bike: &mut Bike, tick_events: u32) {
        if tick_events & CRASH != 0 || bike.crash > 0. {
            self.flow = 0.;
            self.flow_hold = 0.;
        } else {
            if tick_events & WALL != 0 {
                self.flow = (self.flow - 0.30).max(0.);
            }
            let mut gain = 0.0_f32;
            if tick_events & LAUNCH != 0 {
                gain += 0.28;
            }
            if tick_events & GATE != 0 {
                gain += 0.22;
            }
            if tick_events & APEX != 0 {
                gain += 0.24;
            }
            if tick_events & DRIFT_BOOST != 0 {
                gain += 0.26;
            }
            if tick_events & DRAFT != 0 {
                gain += 0.15;
            }
            if tick_events & PASS != 0 {
                gain += 0.28;
            }
            if tick_events & LAND_BOOST != 0 {
                gain += 0.24;
            }
            if tick_events & NEAR_MISS != 0 {
                gain += 0.20;
            }
            if tick_events & CLASH != 0 && bike.stun == 0. {
                gain += 0.30;
            }
            if tick_events & KO_BOUNTY != 0 {
                gain += 0.45;
            }
            if gain > 0. {
                self.add_flow(gain);
            } else if self.flow_hold > 0. {
                self.flow_hold = (self.flow_hold - DT).max(0.);
            } else {
                self.flow = (self.flow - 0.14 * DT).max(0.);
            }
        }
        bike.flow_tier = self.flow_tier();
    }
}

impl Race {
    pub(crate) fn next_bend(&self) -> Option<(&Bend, f32)> {
        let bends = &self.track.bends;
        let index = self.challenge.bend_index;
        if index >= bends.len() * self.lap_count {
            return None;
        }
        let bend = &bends[index % bends.len()];
        let lap = index / bends.len();
        Some((
            bend,
            bend.s + lap as f32 * self.track.length - self.bikes[0].s,
        ))
    }

    fn apex(&mut self) {
        let Some((bend, gap)) = self.next_bend() else {
            return;
        };
        if gap > 0. {
            return;
        }
        let sign = bend.curve.signum();
        let target = bend.speed(self.tune);
        self.challenge.bend_index += 1;
        let p = &mut self.bikes[0];
        let inside = p.x * sign;
        if (0.7..self.track.width - 1.).contains(&inside)
            && -p.lean * sign > 0.21
            && (0.72..=1.24).contains(&(p.speed / target))
            && p.stun == 0.
            && p.slide == 0.
            && p.crash == 0.
            && p.height == 0.
        {
            self.challenge.apex_chain += 1;
            // Track 4 (Li River): consecutive clean apex streak scales nitro bonus.
            let nitro_gain = if self.track.id == 4 {
                match self.challenge.apex_chain {
                    1 => 16.,
                    2 => 20.,
                    _ => 24.,
                }
            } else {
                16.
            };
            p.nitro = (p.nitro + nitro_gain).min(100.);
            p.turbo = p.turbo.max(0.38);
            self.challenge.clean += 1;
            p.events |= APEX;
        } else {
            self.challenge.apex_chain = 0;
        }
    }

    fn drift_boost(&mut self) {
        let c = &mut self.challenge;
        let p = &mut self.bikes[0];
        if p.crash > 0. || p.slide > 0. || p.events & WALL != 0 {
            c.drift_charge = 0.;
            return;
        }
        if p.drifting && p.slip > 0.34 && p.speed > 24. && p.stun == 0. && p.height == 0. {
            let rate = 0.48 + (p.slip - 0.34).clamp(0., 0.52);
            c.drift_charge = (c.drift_charge + DT * rate).min(1.);
        } else if !p.drifting && c.drift_charge >= 0.35 && p.stun == 0. && p.height == 0. {
            let (nitro_bonus, turbo_dur) = if c.drift_charge >= 0.92 {
                (26., 1.10)
            } else if c.drift_charge >= 0.65 {
                (18., 0.75)
            } else {
                (10., 0.45)
            };
            p.nitro = (p.nitro + nitro_bonus).min(100.);
            p.turbo = p.turbo.max(turbo_dur);
            c.drift_boosts += 1;
            c.drift_charge = 0.;
            p.events |= DRIFT_BOOST;
        } else if !p.drifting {
            c.drift_charge = (c.drift_charge - DT * 0.32).max(0.);
        }
    }

    pub(crate) fn skills(&mut self) {
        self.apex();
        self.drift_boost();
        let gates = &GATES[self.track.id as usize];
        let c = &mut self.challenge;
        let p = &mut self.bikes[0];
        let (s, x) = gates[c.gate_index % gates.len()];
        let lap = c.gate_index / gates.len();
        if lap < self.lap_count && p.s >= s + lap as f32 * self.track.length {
            c.gate_index += 1;
            if p.crash == 0. && (p.x - x).abs() <= RADIUS {
                c.gates += 1;
                c.chain += 1;
                c.longest = c.longest.max(c.chain);
                p.nitro = (p.nitro + 14.).min(100.);
                p.hp = (p.hp + 6.).min(100.);
                p.turbo = p.turbo.max(0.32 + 0.05 * c.chain.min(5) as f32);
                p.events |= GATE;
            } else {
                c.chain = 0;
            }
        }
        if p.crash > 0. {
            c.chain = 0;
            c.apex_chain = 0;
        }
        if self.solo {
            return;
        }

        // Stay in a single rider's wake, then pull out and actually pass.
        // A brief loss of alignment decays the charge instead of resetting it.
        // Track 5 (The Bund): extended highway slipstream range and faster charge.
        let p = self.bikes[0];
        if p.speed < 16. || p.crash > 0. || p.stun > 0. {
            c.target = None;
            c.charge = 0.;
            c.window = 0.;
            return;
        }
        if let Some(i) = c.target.filter(|_| c.window > 0.) {
            c.window = (c.window - DT).max(0.);
            if p.s > self.bikes[i].s && self.bikes[i].finish == 0. {
                let player = &mut self.bikes[0];
                player.nitro = (player.nitro + 20.).min(100.);
                player.turbo = player.turbo.max(0.55);
                player.events |= PASS;
                c.passes += 1;
                c.window = 0.;
            }
            if c.window == 0. {
                c.charge = 0.;
                c.target = None;
            }
            return;
        }
        let mut distance = if self.track.id == 5 { 26. } else { 21. };
        let charge_time = if self.track.id == 5 { 0.42 } else { 0.55 };
        let mut nearest = None;
        for i in 1..N {
            let b = &self.bikes[i];
            let gap = b.s - p.s;
            if b.crash == 0.
                && b.finish == 0.
                && gap > 1.9
                && gap < distance
                && (p.x - b.x).abs() < 1.7
                && (b.height - p.height).abs() < 1.
            {
                nearest = Some(i);
                distance = gap;
            }
        }
        if let Some(i) = nearest {
            if c.target != Some(i) {
                c.charge = 0.;
            }
            c.target = nearest;
            c.charge = (c.charge + DT / charge_time).min(1.);
            if c.charge >= 1. {
                c.window = 2.4;
                self.bikes[0].turbo = self.bikes[0].turbo.max(0.68);
                self.bikes[0].events |= DRAFT;
            }
        } else {
            c.charge = (c.charge - DT * 2.5).max(0.);
        }
    }

    pub(crate) fn near_miss_check(&mut self) {
        if self.solo {
            return;
        }
        for cd in &mut self.challenge.near_miss_cd {
            *cd = (*cd - DT).max(0.);
        }
        let p = self.bikes[0];
        if p.crash > 0.
            || p.finish > 0.
            || p.speed <= 42.
            || p.events & (HIT | STRIKE | BUMP_LEFT | BUMP_RIGHT | CLASH) != 0
        {
            return;
        }
        for i in 1..N {
            if self.challenge.near_miss_cd[i] > 0. || self.touching[0] & (1 << i) != 0 {
                continue;
            }
            let r = self.bikes[i];
            if r.crash > 0. || r.finish > 0. {
                continue;
            }
            let dz = self.track.delta(p.s, r.s).abs();
            let dx = (r.x - p.x).abs();
            let dh = (r.height - p.height).abs();
            let dv = (p.speed - r.speed).abs();
            if dz < 1.8 && (1.08..=2.35).contains(&dx) && dh < 1.0 && dv > 6.5 {
                self.challenge.near_miss_cd[i] = 2.5;
                self.challenge.near_misses += 1;
                self.bikes[0].nitro = (self.bikes[0].nitro + 8.).min(100.);
                self.bikes[0].events |= NEAR_MISS;
            }
        }
    }

    pub(crate) fn update_flow(&mut self, tick_events: u32) {
        let c = &mut self.challenge;
        if tick_events & CRASH != 0 || self.bikes[0].crash > 0. {
            c.flow = 0.;
            c.flow_hold = 0.;
        } else {
            if tick_events & WALL != 0 {
                c.flow = (c.flow - 0.30).max(0.);
            }
            let mut gain = 0.0_f32;
            if tick_events & LAUNCH != 0 {
                gain += 0.28;
            }
            if tick_events & GATE != 0 {
                gain += 0.22;
            }
            if tick_events & APEX != 0 {
                gain += 0.24;
            }
            if tick_events & DRIFT_BOOST != 0 {
                gain += 0.26;
            }
            if tick_events & DRAFT != 0 {
                gain += 0.15;
            }
            if tick_events & PASS != 0 {
                gain += 0.28;
            }
            if tick_events & LAND_BOOST != 0 {
                gain += 0.24;
            }
            if tick_events & NEAR_MISS != 0 {
                gain += 0.20;
            }
            if tick_events & CLASH != 0 {
                gain += 0.30;
            }
            if tick_events & KO_BOUNTY != 0 {
                gain += 0.45;
            }
            if gain > 0. {
                c.add_flow(gain);
            } else if c.flow_hold > 0. {
                c.flow_hold = (c.flow_hold - DT).max(0.);
            } else {
                c.flow = (c.flow - 0.14 * DT).max(0.);
            }
        }
        self.bikes[0].flow_tier = c.flow_tier();
    }
}
