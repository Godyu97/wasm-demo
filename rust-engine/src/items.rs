use crate::{DT, N, Race, combat::*};

pub const BOXES: usize = 36;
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

impl Race {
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
                b.events |= SHOCK;
                let (s, x) = (b.s, b.x);
                for (j, r) in self.bikes.iter_mut().enumerate() {
                    if i == j || r.finish > 0. || r.crash > 0. || r.shield > 0. {
                        continue;
                    }
                    if self.track.delta(s, r.s).hypot(r.x - x) < 17. {
                        r.damage(16., (r.x - x).signum() * 4.);
                        if i == 0 && r.crash > 0. {
                            self.kos += 1;
                        }
                        r.stun = 0.76;
                        r.turbo = 0.;
                        r.speed *= 0.8;
                    }
                }
            }
            4 => {
                b.hp = (b.hp + 55.).min(100.);
                b.shield = 1.4;
                b.events |= REPAIR;
            }
            _ => unreachable!(),
        }
    }
    pub fn pickups(&mut self) {
        for p in &mut self.boxes {
            if p.wait > 0. {
                p.wait = (p.wait - DT).max(0.);
                continue;
            }
            for b in &mut self.bikes {
                if b.finish == 0.
                    && b.height < 1.5
                    && b.item == 0
                    && b.crash == 0.
                    && (b.x - p.x).abs() < 1.35
                    && self.track.delta(b.s, p.s).abs() < 1.3
                {
                    b.item = p.kind;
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
