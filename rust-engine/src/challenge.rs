// Distances in track metres, then lateral offset (+ right). Each route has
// deliberate apexes and lane changes, independent of the pickup spawns.
use crate::{DT, N, Race, combat::*, track::Bend};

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

#[derive(Default)]
pub struct Challenge {
    pub gates: u32,
    pub chain: u32,
    pub longest: u32,
    pub charge: f32,
    pub passes: u32,
    pub clean: u32,
    pub drift_charge: f32,
    pub drift_boosts: u32,
    bend_index: usize,
    gate_index: usize,
    target: Option<usize>,
    window: f32,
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
            p.nitro = (p.nitro + 16.).min(100.);
            p.turbo = p.turbo.max(0.38);
            self.challenge.clean += 1;
            p.events |= APEX;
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
        }
        if self.solo {
            return;
        }

        // Stay in a single rider's wake, then pull out and actually pass.
        // A brief loss of alignment decays the charge instead of resetting it.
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
        let mut distance = 21.;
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
            c.charge = (c.charge + DT / 0.55).min(1.);
            if c.charge >= 1. {
                c.window = 2.4;
                self.bikes[0].turbo = self.bikes[0].turbo.max(0.68);
                self.bikes[0].events |= DRAFT;
            }
        } else {
            c.charge = (c.charge - DT * 2.5).max(0.);
        }
    }
}
