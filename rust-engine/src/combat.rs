use crate::{Bike, DT};

pub const HIT: u32 = 1;
pub const CRASH: u32 = 2;
pub const WALL: u32 = 4;
pub const STRIKE: u32 = 8;
pub const COLLECT: u32 = 16;
pub const SHOCK: u32 = 32;
pub const REPAIR: u32 = 64;
pub const OIL: u32 = 128;
pub const SWING: u32 = 256;
pub const BOOST: u32 = 512;
// Contact side relative to each rider. A fairing scrape deals no damage.
pub const BUMP_LEFT: u32 = 1024;
pub const BUMP_RIGHT: u32 = 2048;

pub struct Move {
    pub wind: f32,
    pub active: f32,
    pub recovery: f32,
    pub reach: f32,
    pub cost: f32,
    pub damage: f32,
    pub impulse: f32,
}
pub const MOVES: [Move; 4] = [
    Move {
        wind: 0.08,
        active: 0.14,
        recovery: 0.18,
        reach: 2.1,
        cost: 12.,
        damage: 17.,
        impulse: 4.,
    },
    Move {
        wind: 0.15,
        active: 0.16,
        recovery: 0.28,
        reach: 2.65,
        cost: 19.,
        damage: 26.,
        impulse: 8.,
    },
    Move {
        wind: 0.24,
        active: 0.23,
        recovery: 0.36,
        reach: 3.75,
        cost: 32.,
        damage: 31.,
        impulse: 7.,
    },
    Move {
        wind: 0.19,
        active: 0.18,
        recovery: 0.34,
        reach: 3.05,
        cost: 28.,
        damage: 37.,
        impulse: 10.,
    },
];

impl Bike {
    pub fn attack(&mut self, side: f32) {
        let m = &MOVES[self.weapon];
        if self.attack_side == 0. && self.stamina >= m.cost && self.stun <= 0. && self.crash <= 0. {
            self.stamina -= m.cost;
            self.attack_side = side;
            self.attack_time = 0.;
            self.connected = false;
            self.events |= SWING;
        }
    }
    pub fn fight(&mut self) {
        if self.attack_side == 0. {
            self.stamina = (self.stamina + DT * 17.).min(100.);
            return;
        }
        let m = &MOVES[self.weapon];
        self.attack_time += DT;
        if self.attack_time >= m.wind + m.active + m.recovery {
            self.attack_side = 0.;
            self.attack_time = 0.;
        }
    }
    // Signed phase: negative wind-up, 0..1 strike, 1..2 retract.
    pub fn phase(&self) -> f32 {
        let m = &MOVES[self.weapon];
        let t = self.attack_time - m.wind;
        if self.attack_side == 0. {
            0.
        } else if t < 0. {
            t / m.wind
        } else if t < m.active {
            t / m.active
        } else {
            1. + (t - m.active) / m.recovery
        }
    }
    pub fn touches(&self, dx: f32, dz: f32) -> bool {
        let m = &MOVES[self.weapon];
        !self.connected
            && self.attack_side * dx > 0.
            && self.attack_time >= m.wind
            && self.attack_time < m.wind + m.active
            && (dx / m.reach).powi(2) + (dz / 2.65).powi(2) < 1.
    }
    pub fn damage(&mut self, amount: f32, impulse: f32) {
        if self.shield > 0. || self.crash > 0. {
            return;
        }
        self.hp = (self.hp - amount).max(0.);
        self.vx += impulse;
        self.hit = impulse.signum();
        self.stun = 0.24;
        self.speed *= 0.93;
        self.events |= HIT;
        if self.hp <= 0. {
            self.crash = 2.25;
            self.attack_side = 0.;
            self.events |= CRASH;
        }
    }
}

pub const GATE: u32 = 4096;
pub const DRAFT: u32 = 8192;
pub const PASS: u32 = 16384;
pub const LAUNCH: u32 = 32768;
pub const APEX: u32 = 65536;
pub const DRIFT_BOOST: u32 = 131072;
pub const SHIFT: u32 = 1 << 18;
pub const LAND_BOOST: u32 = 1 << 19;
// Reserved for Phase 4 combat/near-miss events (exact in f32 up to 1 << 23).
#[allow(dead_code)]
pub const NEAR_MISS: u32 = 1 << 20;
#[allow(dead_code)]
pub const CLASH: u32 = 1 << 21;
#[allow(dead_code)]
pub const KO_BOUNTY: u32 = 1 << 22;
