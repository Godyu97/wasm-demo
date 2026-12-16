// The rendering mesh, AI and motorcycle transforms all use this arc-length table.
const KNOTS: [[f32; 3]; 19] = [
    [0., 14., 0.],
    [7., 11., -108.],
    [98., 13., -235.],
    [120., 22., -361.],
    [245., 33., -433.],
    [374., 22., -391.],
    [523., 9., -410.],
    [637., 12., -328.],
    [610., 29., -190.],
    [485., 37., -100.],
    [478., 25., 20.],
    [566., 10., 163.],
    [537., 11., 264.],
    [381., 18., 315.],
    [245., 28., 262.],
    [110., 22., 316.],
    [-24., 13., 262.],
    [-31., 12., 174.],
    [0., 16., 92.],
];
pub const SAMPLES: usize = 1536;
pub const WIDTH: f32 = 7.6;
const STEP: usize = 96;
const SEGMENTS: usize = STEP * KNOTS.len();

// x y z, unit horizontal tangent x z, pitch, signed curvature
pub type Point = [f32; 7];
pub struct Track {
    pub points: Vec<Point>,
    pub length: f32,
}

fn spline(u: f32) -> [f32; 3] {
    let i = u as usize;
    let t = u.fract();
    let knot = |offset| KNOTS[(i + KNOTS.len() - 1 + offset) % KNOTS.len()];
    let [a, b, c, d] = [knot(0), knot(1), knot(2), knot(3)];
    std::array::from_fn(|j| {
        b[j] + 0.5
            * t
            * (c[j] - a[j]
                + t * (2. * a[j] - 5. * b[j] + 4. * c[j] - d[j]
                    + t * (3. * (b[j] - c[j]) + d[j] - a[j])))
    })
}
impl Track {
    pub fn new() -> Self {
        let mut distances = Vec::with_capacity(SEGMENTS + 1);
        let mut length = 0.;
        let mut last = spline(0.);
        for i in 0..=SEGMENTS {
            let p = spline(i as f32 / STEP as f32);
            length += (p[0] - last[0]).hypot(p[2] - last[2]).hypot(p[1] - last[1]);
            distances.push(length);
            last = p;
        }
        let mut points = vec![[0.; 7]; SAMPLES];
        let mut i = 1;
        for (n, p) in points.iter_mut().enumerate() {
            let s = n as f32 * length / SAMPLES as f32;
            while distances[i] < s {
                i += 1;
            }
            let t = (s - distances[i - 1]) / (distances[i] - distances[i - 1]);
            p[..3].copy_from_slice(&spline((i as f32 - 1. + t) / STEP as f32));
        }
        for i in 0..SAMPLES {
            let (a, b) = (
                points[(i + SAMPLES - 1) % SAMPLES],
                points[(i + 1) % SAMPLES],
            );
            let (dx, dz) = (b[0] - a[0], b[2] - a[2]);
            let h = dx.hypot(dz);
            points[i][3] = dx / h;
            points[i][4] = dz / h;
            points[i][5] = (b[1] - a[1]).atan2(h);
        }
        for i in 0..SAMPLES {
            let (a, b) = (
                points[(i + SAMPLES - 3) % SAMPLES],
                points[(i + 3) % SAMPLES],
            );
            points[i][6] = (a[3] * b[4] - a[4] * b[3]) * SAMPLES as f32 / (length * 6.);
        }
        Self { points, length }
    }

    pub fn at(&self, distance: f32) -> Point {
        let v = distance.rem_euclid(self.length) * SAMPLES as f32 / self.length;
        let i = v as usize % SAMPLES;
        let (a, b) = (self.points[i], self.points[(i + 1) % SAMPLES]);
        std::array::from_fn(|j| a[j] + (b[j] - a[j]) * v.fract())
    }

    pub fn delta(&self, from: f32, to: f32) -> f32 {
        let half = self.length * 0.5;
        (to - from + half).rem_euclid(self.length) - half
    }
}
