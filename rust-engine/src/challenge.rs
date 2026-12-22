// Distances in track metres, then lateral offset (+ right). Each route has
// deliberate apexes and lane changes, independent of the pickup spawns.
use crate::{DT, N, Race, combat::*};

pub const GATES: [[(f32, f32); 10]; 3] = [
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
];
pub const RADIUS: f32 = 1.8;

#[derive(Default)]
pub struct Challenge {
    pub gates: u32,
    pub chain: u32,
    pub longest: u32,
    pub charge: f32,
    pub passes: u32,
    gate_index: usize,
    target: Option<usize>,
    window: f32,
}

impl Race {
    pub(crate) fn skills(&mut self) {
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
