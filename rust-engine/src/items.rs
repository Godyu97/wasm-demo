use crate::{DT, N, Race, combat::*, track::Track};

pub const BOXES: usize = 36;

pub(crate) fn spawn_boxes(track: &Track) -> [Pickup; BOXES] {
    let edge = (track.width - 1.75).max(3.5);
    std::array::from_fn(|i| {
        let row = i / 3;
        let col = i % 3;
        let s = 92. + row as f32 * track.length / (BOXES / 3) as f32;
        let curve = track.at(s)[6];
        let dir = if curve.abs() > 0.0015 {
            curve.signum()
        } else if row % 2 == 0 {
            1.
        } else {
            -1.
        };
        let x = match col {
            0 => -dir * edge * 0.78,
            1 => (curve * 120.).clamp(-0.9, 0.9),
            _ => dir * edge * 0.74,
        };
        let kind = match col {
            1 => 1 + ((i + i / 6 + 3) % 4) as u8,
            0 => {
                if row % 2 == 0 {
                    1
                } else {
                    3
                }
            }
            _ => {
                if row % 3 == 0 {
                    3
                } else if row % 3 == 1 {
                    1
                } else {
                    2
                }
            }
        };
        Pickup {
            s,
            x,
            kind,
            wait: 0.,
        }
    })
}
#[derive(Clone, Copy, Default)]
pub struct Pickup {
    pub s: f32,
    pub x: f32,
    pub kind: u8,
    pub wait: f32,
}
#[derive(Clone, Copy, Default)]
pub struct Slick {
    pub s: f32,
    pub x: f32,
    pub life: f32,
}

// Deterministically bias pickup items by current race standing so trailing
// riders receive comeback gear (Nitro/EMP/Repair) and leaders receive
// defensive gear (Oil/Repair).
pub(crate) fn pick_item(pos: usize, raw_kind: u8, seed: usize) -> u8 {
    const TRAIL_REPLACE: [u8; 6] = [1, 3, 4, 1, 3, 4];
    const LEAD_REPLACE: [u8; 6] = [2, 4, 2, 4, 2, 1];
    if pos >= 5 && raw_kind == 2 {
        TRAIL_REPLACE[seed % TRAIL_REPLACE.len()]
    } else if pos <= 2 && (raw_kind == 1 || raw_kind == 3) {
        LEAD_REPLACE[seed % LEAD_REPLACE.len()]
    } else {
        raw_kind
    }
}

impl Race {
    fn race_pos(&self, index: usize) -> usize {
        let p = self.bikes[index];
        1 + self
            .bikes
            .iter()
            .enumerate()
            .filter(|&(j, b)| {
                j != index && (b.finish > 0. && b.finish != p.finish || b.s > p.s)
            })
            .count()
    }

    pub fn deploy(&mut self, i: usize) {
        let b = &mut self.bikes[i];
        if b.item == 0 || b.cooldown > 0. || b.stun > 0. || b.crash > 0. {
            return;
        }
        let kind = b.item;
        b.item = 0;
        b.cooldown = 2.4;
        match kind {
            1 => {
                b.turbo = 2.1;
                b.nitro = (b.nitro + 35.).min(100.);
            }
            2 => {
                self.oil[i] = Slick {
                    s: b.s - 3.,
                    x: b.x,
                    life: 8.,
                };
                b.events |= OIL;
            }
            3 => {
                // 0.35s EMP telegraph before shockwave detonation.
                b.emp_timer = 0.35;
                b.events |= SHOCK;
            }
            4 => {
                b.hp = (b.hp + 55.).min(100.);
                b.shield = 1.4;
                b.events |= REPAIR;
            }
            _ => unreachable!(),
        }
    }

    pub(crate) fn step_emp(&mut self) {
        let count = if self.solo { 1 } else { N };
        for i in 0..count {
            if self.bikes[i].emp_timer <= 0. {
                continue;
            }
            if self.bikes[i].crash > 0. || self.bikes[i].finish > 0. {
                self.bikes[i].emp_timer = 0.;
                continue;
            }
            self.bikes[i].emp_timer = (self.bikes[i].emp_timer - DT).max(0.);
            if self.bikes[i].emp_timer == 0. {
                self.detonate_emp(i);
            }
        }
    }

    pub(crate) fn detonate_emp(&mut self, i: usize) {
        self.bikes[i].events |= SHOCK;
        let (s, x) = (self.bikes[i].s, self.bikes[i].x);
        let mut ko_victims = [false; N];
        let mut hit_player = false;
        for (j, r) in self.bikes.iter_mut().enumerate() {
            if i == j || r.finish > 0. || r.crash > 0. || r.shield > 0. {
                continue;
            }
            if self.track.delta(s, r.s).hypot(r.x - x) < 17. {
                r.damage(16., (r.x - x).signum() * 4.);
                r.stun = 0.76;
                r.turbo = 0.;
                r.speed *= 0.8;
                if i == 0 && r.crash > 0. {
                    ko_victims[j] = true;
                }
                if j == 0 && i != 0 {
                    hit_player = true;
                }
            }
        }
        if hit_player {
            self.record_rival_hit_on_player(i);
        }
        for (j, ko) in ko_victims.into_iter().enumerate() {
            if ko {
                self.award_ko(j);
            }
        }
    }
    pub fn pickups(&mut self) {
        let positions: [usize; N] = std::array::from_fn(|i| self.race_pos(i));
        let ticks = self.ticks as usize;
        for (box_idx, p) in self.boxes.iter_mut().enumerate() {
            if p.wait > 0. {
                p.wait = (p.wait - DT).max(0.);
                continue;
            }
            for (rider_idx, b) in self.bikes.iter_mut().enumerate() {
                if b.finish == 0.
                    && b.height < 1.5
                    && b.item == 0
                    && b.crash == 0.
                    && (b.x - p.x).abs() < 1.35
                    && self.track.delta(b.s, p.s).abs() < 1.3
                {
                    b.item = if self.solo {
                        p.kind
                    } else {
                        pick_item(
                            positions[rider_idx],
                            p.kind,
                            box_idx + rider_idx * 7 + ticks,
                        )
                    };
                    b.events |= COLLECT;
                    p.wait = 5.;
                    break;
                }
            }
        }
        for i in 0..N {
            let o = &mut self.oil[i];
            if o.life <= 0. {
                continue;
            }
            o.life = (o.life - DT).max(0.);
            for (j, b) in self.bikes.iter_mut().enumerate() {
                if b.finish == 0.
                    && b.height < 0.1
                    && j != i
                    && b.crash == 0.
                    && b.shield == 0.
                    && (b.x - o.x).abs() < 1.65
                    && self.track.delta(b.s, o.s).abs() < 1.45
                {
                    b.slide = 1.6;
                    b.speed *= 0.77;
                    b.events |= OIL;
                    o.life = 0.;
                    break;
                }
            }
        }
    }
}
