use lab_core::{Arena, PhysicsWorld};
use rust_engine::Race;
use std::{fs, sync::Mutex};

uniffi::setup_scaffolding!();

#[derive(Debug, thiserror::Error, uniffi::Error)]
pub enum LabError {
    #[error("{reason}")]
    Image { reason: String },
    #[error("无法读取或写入缓存，请检查剩余空间")]
    Storage,
}

// Both paths are private cache files created by the app. Avoid copying full
// images into Java arrays, then into JNA buffers, and back again.
#[uniffi::export]
pub fn compress_file(
    input: String,
    output: String,
    quality: u8,
    width: u32,
) -> Result<(), LabError> {
    let data = fs::read(input).map_err(|_| LabError::Storage)?;
    let jpeg =
        lab_core::compress_image(&data, quality, width).map_err(|error| LabError::Image {
            reason: error.to_string(),
        })?;
    fs::write(output, jpeg).map_err(|_| LabError::Storage)
}

// One packed, owned array per frame. Kotlin reads floats in little-endian order.
fn pack(data: &[f32]) -> Vec<u8> {
    let mut bytes = Vec::with_capacity(data.len() * 4);
    for v in data {
        bytes.extend_from_slice(&v.to_le_bytes());
    }
    bytes
}

#[derive(uniffi::Object)]
pub struct Sandbox(Mutex<PhysicsWorld>);

#[uniffi::export]
impl Sandbox {
    #[uniffi::constructor]
    pub fn new() -> Self {
        let mut world = PhysicsWorld::new();
        for row in 0..7 {
            for column in -2..=2 {
                world.add_box(
                    column as f32 * 1.04,
                    0.51 + row as f32 * 1.02,
                    0.,
                    0.5,
                    0.5,
                    0.5,
                );
            }
        }
        world.add_sphere(0.35, 11., 0.2, 1.);
        Self(Mutex::new(world))
    }

    pub fn frame(&self, dt: f32, explode: bool, gravity: f32) -> Vec<u8> {
        let mut world = self.0.lock().unwrap();
        if explode {
            world.apply_explosion(0., 0., 0., 21.);
        }
        world.set_gravity(gravity);
        world.step(dt);
        pack(&world.get_transforms())
    }
}

#[derive(uniffi::Object)]
pub struct Battle(Mutex<Arena>);

#[uniffi::export]
impl Battle {
    #[uniffi::constructor]
    pub fn new(population: u32) -> Self {
        let mut arena = Arena::new();
        arena.population(population as usize);
        Self(Mutex::new(arena))
    }

    pub fn population(&self, count: u32) {
        self.0.lock().unwrap().population(count as usize);
    }

    pub fn frame(&self, dt: f32, x: f32, z: f32, actions: u32, heading: f32) -> Vec<u8> {
        let mut arena = self.0.lock().unwrap();
        let (sin, cos) = heading.sin_cos();
        let data = arena.tick(dt, x * cos + z * sin, z * cos - x * sin, actions, heading);
        pack(&data)
    }
}

#[derive(uniffi::Object)]
pub struct Circuit(Mutex<Race>);

#[uniffi::export]
impl Circuit {
    #[uniffi::constructor]
    pub fn new(track: u8) -> Self {
        let mut race = Race::new();
        race.configure(track, 0);
        race.contest(1, 1, false);
        Self(Mutex::new(race))
    }

    pub fn configure(&self, track: u8, weapon: u8, level: u8, laps: u8, solo: bool, tune: u8) {
        let mut race = self.0.lock().unwrap();
        race.configure(track, weapon);
        race.setup(tune);
        race.contest(level, laps as usize, solo);
    }

    // Separate from the packed frame so the HUD can read it at its own rate.
    pub fn guidance(&self) -> Vec<u8> {
        let r = self.0.lock().unwrap();
        pack(&[
            r.turn_distance(),
            r.turn_speed(),
            r.brake_now() as u8 as f32,
            r.clean_turns() as f32,
            r.turn_count() as f32,
            r.drift_charge(),
        ])
    }

    pub fn results(&self) -> Vec<u8> {
        let r = self.0.lock().unwrap();
        pack(&[
            r.gates() as f32,
            r.longest_chain() as f32,
            r.draft_passes() as f32,
            r.top_speed() * 3.6,
            r.knockdowns() as f32,
            r.lap_time(0),
            r.lap_time(1),
            r.lap_time(2),
            r.drift_boosts() as f32,
        ])
    }

    pub fn road(&self) -> Vec<u8> {
        pack(self.0.lock().unwrap().track_samples())
    }

    pub fn gates(&self) -> Vec<u8> {
        let race = self.0.lock().unwrap();
        let mut data = vec![race.gate_radius()];
        for i in 0..race.gate_count() {
            data.extend([race.gate_distance(i), race.gate_offset(i)]);
        }
        pack(&data)
    }

    pub fn frame(&self, dt: f64, held: u32, pressed: u32, steer: f32) -> Vec<u8> {
        let mut race = self.0.lock().unwrap();
        race.axes(steer, 0., 0.);
        let alpha = race.advance(dt, held, pressed);
        let (previous, current) = race.snapshots();
        let mut state = pack(current);
        for i in 0..8 {
            let start = 8 + 32 * i;
            for j in start..start + 3 {
                let v = previous[j] + (current[j] - previous[j]) * alpha;
                state[j * 4..j * 4 + 4].copy_from_slice(&v.to_le_bytes());
            }
        }
        state
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn packed_frame_matches_engine_views_at_different_render_rates() {
        let race = Circuit::new(1);
        let mut reference = Race::new();
        reference.configure(1, 0);
        reference.contest(1, 1, false);
        for hz in [30., 60., 90., 120., 144.] {
            let dt = 1. / hz;
            let alpha = reference.advance(dt, 4, 0);
            let (prev, current) = reference.snapshots();
            let bytes = race.frame(dt, 4, 0, 0.);
            assert_eq!(bytes.len(), current.len() * 4);
            for (i, chunk) in bytes.chunks_exact(4).enumerate() {
                let x = f32::from_le_bytes(chunk.try_into().unwrap());
                let expected = if (8..264).contains(&i) && (i - 8) % 32 < 3 {
                    prev[i] + (current[i] - prev[i]) * alpha
                } else {
                    current[i]
                };
                assert_eq!(x, expected);
            }
        }
        assert_eq!(race.guidance().len(), 6 * 4);
        assert_eq!(race.results().len(), 9 * 4);
    }
}
