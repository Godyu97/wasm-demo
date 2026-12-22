use wasm_bindgen::prelude::*;

#[wasm_bindgen]
pub struct Arena(lab_core::Arena);

#[wasm_bindgen]
impl Arena {
    #[wasm_bindgen(constructor)]
    pub fn new() -> Self {
        Self(lab_core::Arena::new())
    }

    pub fn population(&mut self, n: usize) {
        self.0.population(n)
    }

    pub fn tick(&mut self, dt: f32, dx: f32, dz: f32, actions: u32, heading: f32) -> Vec<f32> {
        self.0.tick(dt, dx, dz, actions, heading)
    }
}
