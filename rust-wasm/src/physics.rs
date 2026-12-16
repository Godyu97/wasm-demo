use rapier3d::prelude::*;
use wasm_bindgen::prelude::*;

#[wasm_bindgen]
pub struct PhysicsWorld {
    gravity: Vector<Real>,
    pipeline: PhysicsPipeline,
    islands: IslandManager,
    broad: BroadPhaseMultiSap,
    narrow: NarrowPhase,
    bodies: RigidBodySet,
    colliders: ColliderSet,
    impulses: ImpulseJointSet,
    multibody: MultibodyJointSet,
    ccd: CCDSolver,
    dynamic: Vec<RigidBodyHandle>,
}

impl PhysicsWorld {
    fn insert(&mut self, position: Vector<Real>, shape: ColliderBuilder) -> usize {
        let id = self.bodies.insert(
            RigidBodyBuilder::dynamic()
                .translation(position)
                .ccd_enabled(true),
        );
        self.colliders.insert_with_parent(
            shape.restitution(0.42).friction(0.65),
            id,
            &mut self.bodies,
        );
        self.dynamic.push(id);
        self.dynamic.len()
    }
}

#[wasm_bindgen]
impl PhysicsWorld {
    #[wasm_bindgen(constructor)]
    pub fn new() -> PhysicsWorld {
        let mut bodies = RigidBodySet::new();
        let mut colliders = ColliderSet::new();
        let ground = bodies.insert(RigidBodyBuilder::fixed());
        colliders.insert_with_parent(
            ColliderBuilder::halfspace(Vector::y_axis()),
            ground,
            &mut bodies,
        );
        Self {
            gravity: vector![0., -9.81, 0.],
            pipeline: PhysicsPipeline::new(),
            islands: IslandManager::new(),
            broad: BroadPhaseMultiSap::new(),
            narrow: NarrowPhase::new(),
            bodies,
            colliders,
            impulses: ImpulseJointSet::new(),
            multibody: MultibodyJointSet::new(),
            ccd: CCDSolver::new(),
            dynamic: Vec::new(),
        }
    }

    pub fn step(&mut self, dt: f32) {
        if !dt.is_finite() || dt <= 0. {
            return;
        }
        let params = IntegrationParameters {
            dt: dt.min(0.05),
            ..Default::default()
        };
        self.pipeline.step(
            &self.gravity,
            &params,
            &mut self.islands,
            &mut self.broad,
            &mut self.narrow,
            &mut self.bodies,
            &mut self.colliders,
            &mut self.impulses,
            &mut self.multibody,
            &mut self.ccd,
            None,
            &(),
            &(),
        );
    }

    pub fn add_box(&mut self, x: f32, y: f32, z: f32, hx: f32, hy: f32, hz: f32) -> usize {
        self.insert(vector![x, y, z], ColliderBuilder::cuboid(hx, hy, hz))
    }

    pub fn add_sphere(&mut self, x: f32, y: f32, z: f32, radius: f32) -> usize {
        self.insert(vector![x, y, z], ColliderBuilder::ball(radius))
    }

    pub fn set_gravity(&mut self, y: f32) {
        self.gravity.y = y;
        for &id in &self.dynamic {
            self.bodies[id].wake_up(true);
        }
    }

    pub fn apply_explosion(&mut self, x: f32, y: f32, z: f32, force: f32) {
        for &id in &self.dynamic {
            let body = &mut self.bodies[id];
            let delta = body.translation() - vector![x, y, z];
            let direction = delta.try_normalize(1e-6).unwrap_or_else(Vector::y);
            body.apply_impulse(
                direction * (body.mass() * force / (1. + delta.norm())),
                true,
            );
        }
    }

    pub fn reset(&mut self) {
        let gravity = self.gravity;
        *self = Self::new();
        self.gravity = gravity;
    }

    pub fn get_transforms(&self) -> Vec<f32> {
        let mut data = Vec::with_capacity(self.dynamic.len() * 7);
        for &id in &self.dynamic {
            let body = &self.bodies[id];
            data.extend_from_slice(body.translation().as_slice());
            data.extend_from_slice(body.rotation().coords.as_slice());
        }
        data
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ground_impulse_and_reset_keep_transform_order() {
        let mut world = PhysicsWorld::new();
        world.add_box(0., 4., 0., 0.5, 0.5, 0.5);
        world.add_sphere(2., 4., 0., 0.75);
        for _ in 0..240 {
            world.step(1. / 60.);
        }
        let poses = world.get_transforms();
        assert_eq!(poses.len(), 14);
        assert!((poses[1] - 0.5).abs() < 0.02);
        assert!((poses[8] - 0.75).abs() < 0.02);
        assert!((poses[13] - 1.).abs() < 0.01);
        world.apply_explosion(0., 0., 0., 12.);
        world.step(1. / 60.);
        assert!(world.get_transforms()[1] > poses[1]);
        world.set_gravity(0.);
        world.reset();
        assert!(world.get_transforms().is_empty());
        world.add_sphere(0., 3., 0., 0.5);
        world.step(1. / 60.);
        assert_eq!(world.get_transforms()[1], 3.);
    }
}
