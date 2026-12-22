use std::f32::consts::TAU;

#[derive(Clone, Copy)]
struct Shade {
    x: f32,
    z: f32,
    hp: i32,
    flash: f32,
    wait: f32,
}

pub struct Arena {
    mobs: Vec<Shade>,
    seed: u32,
    x: f32,
    z: f32,
    hp: f32,
    guard: f32,
    cooldown: [f32; 4],
    kills: u32,
    combo: u32,
    chain: f32,
    // Linked cells for short-range crowd separation, relative to the player.
    heads: Vec<usize>,
    next: Vec<usize>,
}
const SIDE: usize = 112;
const EMPTY: usize = usize::MAX;

impl Arena {
    pub fn new() -> Self {
        Self {
            mobs: Vec::new(),
            seed: 37,
            x: 0.,
            z: 0.,
            hp: 100.,
            guard: 0.,
            cooldown: [0.; 4],
            kills: 0,
            combo: 0,
            chain: 0.,
            heads: vec![EMPTY; SIDE * SIDE],
            next: vec![EMPTY; 1200],
        }
    }
    pub fn population(&mut self, n: usize) {
        let n = n.min(1200);
        self.mobs.truncate(n);
        while self.mobs.len() < n {
            let i = self.mobs.len();
            let mut m = self.spawn();
            if i < 10 {
                let angle = (i as f32 - 4.5) * 0.205;
                let r = 8. + (i % 3) as f32 * 3.;
                m.x = r * angle.sin();
                m.z = -r * angle.cos();
            }
            self.mobs.push(m);
        }
    }

    // bits 0..3: chain, dash, nova, eclipse. Movement is camera-relative in JS.
    pub fn tick(&mut self, dt: f32, dx: f32, dz: f32, actions: u32, heading: f32) -> Vec<f32> {
        let dt = dt.clamp(0., 0.1);
        let mut fired = 0;
        if self.hp > 0. && dt > 0. {
            for (i, period) in [0.135, 0.85, 2.6, 8.].into_iter().enumerate() {
                self.cooldown[i] = (self.cooldown[i] - dt).max(0.);
                if self.cooldown[i] == 0. && actions & (1 << i) != 0 {
                    self.cooldown[i] = period;
                    fired |= 1 << i;
                }
            }
            let len = dx.hypot(dz);
            let (vx, vz) = if len > 0. {
                (dx / len, dz / len)
            } else {
                (-heading.sin(), -heading.cos())
            };
            let stride = if len > 0. { dt * 8. } else { 0. } + if fired & 2 != 0 { 6. } else { 0. };
            let (old_x, old_z) = (self.x, self.z);
            self.x += vx * stride;
            self.z += vz * stride;
            self.resolve_scenery();
            self.guard -= dt;
            if fired & 2 != 0 {
                self.guard = 0.48;
            }
            self.chain -= dt;
            if self.chain <= 0. {
                self.combo = 0;
            }
            self.advance(dt, self.x - old_x, self.z - old_z);
            if self.hp > 0. {
                self.attack(fired);
            }
        }
        // Fixed header followed by (relative x, z, hit flash, respawn delay).
        let mut out = Vec::with_capacity(12 + self.mobs.len() * 4);
        out.extend([
            self.x,
            self.z,
            self.hp,
            self.kills as f32,
            self.combo as f32,
            fired as f32,
            self.guard,
            self.chain,
        ]);
        out.extend(self.cooldown);
        for m in &self.mobs {
            out.extend([m.x, m.z, m.flash, m.wait]);
        }
        out
    }
}

impl Arena {
    // The same 32 m cells and landmark offsets as world.ts. Shades can
    // float through scenery, but the player slides around each footprint.
    fn resolve_scenery(&mut self) {
        let cx = (self.x / 32.).round();
        let cz = (self.z / 32.).round();
        let side = if self.x < cx * 32. { -1. } else { 1. };
        Self::landmarks(cx, cz, side, |x, z, r| {
            let dx = self.x - x;
            let dz = self.z - z;
            let d = dx.hypot(dz);
            if d < r {
                if d > 0.0001 {
                    self.x = x + dx * r / d;
                    self.z = z + dz * r / d
                } else {
                    self.x = x + r;
                }
            }
        });
    }

    // Native renderers request the collision footprints around the player.
    pub fn nearby(&self, mut visit: impl FnMut(f32, f32, f32)) {
        let cx = (self.x / 32.).round();
        let cz = (self.z / 32.).round();
        for side in [-1., 1.] {
            Self::landmarks(cx, cz, side, |x, z, r| visit(x - self.x, z - self.z, r));
        }
    }

    fn landmarks(cx: f32, cz: f32, side: f32, mut avoid: impl FnMut(f32, f32, f32)) {
        let a = cx * 32. + side * 8.;
        for row in [cz, cz + 1.] {
            let z = row * 32. - 16.;
            for k in [-1., 1.] {
                avoid(a + side * 1.9, z + 6. * k, 0.55);
            }
            match ((cx - row) as i32).rem_euclid(3) {
                0 => avoid(a, z, 1.55),
                1 => {
                    for k in [0., 1., 2.] {
                        avoid(a + side * k * 2.4, z + k * 4., 0.77);
                    }
                }
                _ => {
                    for k in [0., 1., 2., 3.] {
                        avoid(a + side * k * 1.9, z + k * 1.7, 1.4);
                    }
                }
            }
        }
    }
    fn rand(&mut self) -> f32 {
        self.seed = self.seed.wrapping_mul(1664525).wrapping_add(1013904223);
        (self.seed >> 8) as f32 / 16777216.
    }
    fn spawn(&mut self) -> Shade {
        let angle = self.rand() * TAU;
        let r = 14. + self.rand() * 31.;
        Shade {
            x: r * angle.sin(),
            z: r * angle.cos(),
            hp: 2,
            flash: 0.,
            wait: 0.,
        }
    }
    fn advance(&mut self, dt: f32, sx: f32, sz: f32) {
        self.heads.fill(EMPTY);
        for i in 0..self.mobs.len() {
            let mut m = self.mobs[i];
            m.wait = (m.wait - dt).max(0.);
            m.flash = (m.flash - dt).max(0.);
            m.x -= sx;
            m.z -= sz;
            let d = m.x.hypot(m.z);
            if d > 53. || (m.hp <= 0 && m.wait <= 0.) {
                m = self.spawn();
            }
            if m.hp > 0 {
                let speed = 1.8 + (i % 11) as f32 * 0.18;
                let step = (dt * speed).min((d - 1.).max(0.)) / d.max(0.01);
                m.x -= m.x * step;
                m.z -= m.z * step;
                let cell = (m.x + 56.) as usize + SIDE * (m.z + 56.) as usize;
                for off in [0, 1, SIDE - 1, SIDE, SIDE + 1] {
                    for c in [cell + off, cell - off] {
                        let mut j = self.heads[c];
                        while j != EMPTY {
                            let other = &mut self.mobs[j];
                            let (a, b) = (m.x - other.x, m.z - other.z);
                            let dist2 = a * a + b * b;
                            if dist2 < 0.81 {
                                let push = (0.9 / dist2.max(0.00001).sqrt() - 1.) * 0.35;
                                m.x += a * push;
                                m.z += b * push;
                                other.x -= a * push;
                                other.z -= b * push;
                            }
                            j = self.next[j];
                        }
                        if off == 0 {
                            break;
                        }
                    }
                }
                self.next[i] = self.heads[cell];
                self.heads[cell] = i;
                if d < 1.45 && self.guard <= 0. {
                    self.hp = (self.hp - 8.).max(0.);
                    self.guard = 0.65;
                }
            }
            self.mobs[i] = m;
        }
    }
    fn attack(&mut self, fired: u32) {
        if fired == 0 {
            return;
        }
        let mut target = (0., 0.);
        let mut nearest = 32.;
        if fired & 1 != 0 {
            for m in &self.mobs {
                let d = m.x.hypot(m.z);
                if m.hp > 0 && d < nearest {
                    nearest = d;
                    target = (m.x, m.z);
                }
            }
        }
        for m in &mut self.mobs {
            if m.hp <= 0 {
                continue;
            }
            let d = m.x.hypot(m.z);
            let surge =
                fired & 8 != 0 && d < 34. || fired & 4 != 0 && d < 15. || fired & 2 != 0 && d < 5.;
            if surge
                || (fired & 1 != 0 && nearest < 32. && (m.x - target.0).hypot(m.z - target.1) < 4.5)
            {
                m.hp -= if surge { 2 } else { 1 };
                m.flash = 0.12;
                if m.hp <= 0 {
                    self.kills += 1;
                    self.combo += 1;
                    self.chain = 3.;
                    self.hp = (self.hp + 1.5).min(100.);
                    m.wait = 0.65;
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn attacks_and_cooldowns() {
        let mut a = Arena::new();
        a.population(50);
        let s = a.tick(0.016, 0., 0., 4, 0.);
        assert!(s[3] >= 9. && s[5] == 4.);
        assert_eq!(a.tick(0.016, 0., 0., 4, 0.)[5], 0.);
        assert_eq!(a.tick(0.016, 0., 0., 2, 0.)[1], -6.);
    }
    #[test]
    fn movement_stops_at_gate_and_pause_freezes_simulation() {
        let mut a = Arena::new();
        a.x = 8.;
        for _ in 0..60 {
            a.tick(0.05, 0., -1., 0, 0.);
        }
        assert!((a.z + 14.45).abs() < 0.001);
        let before = a.tick(0., 0., 0., 0, 0.);
        assert_eq!(before, a.tick(0., 1., 1., 15, 0.));
    }
    #[test]
    fn dense_crowd_and_resize() {
        let mut a = Arena::new();
        a.population(2000);
        for _ in 0..400 {
            let s = a.tick(0.033, 1., -1., 15, 0.);
            assert_eq!(s.len(), 4812);
            assert!(s.iter().all(|x| x.is_finite()));
        }
        assert!(a.kills > 0);
        a.population(50);
        assert_eq!(a.mobs.len(), 50);
    }
}
