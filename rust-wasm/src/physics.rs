use wasm_bindgen::prelude::*;

#[wasm_bindgen]
pub struct PhysicsWorld(lab_core::PhysicsWorld);

#[wasm_bindgen]
impl PhysicsWorld {
    #[wasm_bindgen(constructor)]
    pub fn new() -> Self {
        Self(lab_core::PhysicsWorld::new())
    }

    pub fn step(&mut self, dt: f32) {
        self.0.step(dt)
    }

    pub fn add_box(&mut self, x: f32, y: f32, z: f32, hx: f32, hy: f32, hz: f32) -> usize {
        self.0.add_box(x, y, z, hx, hy, hz)
    }

    pub fn add_sphere(&mut self, x: f32, y: f32, z: f32, radius: f32) -> usize {
        self.0.add_sphere(x, y, z, radius)
    }

    pub fn set_gravity(&mut self, y: f32) {
        self.0.set_gravity(y)
    }

    pub fn apply_explosion(&mut self, x: f32, y: f32, z: f32, force: f32) {
        self.0.apply_explosion(x, y, z, force)
    }

    pub fn reset(&mut self) {
        self.0.reset()
    }

    pub fn get_transforms(&self) -> Vec<f32> {
        self.0.get_transforms()
    }
}
