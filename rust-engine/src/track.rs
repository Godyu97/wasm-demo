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
const CITY: &[[f32; 3]] = &[
    [0., 22., 0.],
    [0., 23., -200.],
    [65., 30., -290.],
    [290., 31., -300.],
    [350., 25., -400.],
    [425., 22., -490.],
    [625., 30., -465.],
    [670., 39., -325.],
    [570., 28., -210.],
    [620., 18., -120.],
    [800., 18., -80.],
    [820., 22., 155.],
    [725., 24., 210.],
    [510., 33., 180.],
    [410., 34., 270.],
    [365., 23., 390.],
    [100., 25., 390.],
    [0., 20., 290.],
];
const SPACE: &[[f32; 3]] = &[
    [0., 70., 0.],
    [0., 70., -200.],
    [0., 95., -310.],
    [0., 70., -420.],
    [90., 45., -650.],
    [400., 65., -720.],
    [690., 100., -590.],
    [820., 64., -260.],
    [800., 70., 50.],
    [780., 108., 190.],
    [760., 70., 340.],
    [620., 40., 580.],
    [260., 65., 560.],
    [0., 70., 320.],
];
const STEP: usize = 96;

// x y z, unit horizontal tangent x z, pitch, signed curvature
pub type Point = [f32; 7];
pub struct Track {
    pub id: u8,
    pub width: f32,
    pub points: Vec<Point>,
    pub length: f32,
}

fn spline(knots: &[[f32; 3]], u: f32) -> [f32; 3] {
    let i = u as usize;
    let t = u.fract();
    let knot = |offset| knots[(i + knots.len() - 1 + offset) % knots.len()];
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
    pub fn new(id: u8) -> Self {
        let (knots, width, target) = match id {
            1 => (CITY, 6.9, 3200.),
            2 => (SPACE, 9., 3800.),
            _ => (&KNOTS[..], 7.6, 0.),
        };
        let segments = STEP * knots.len();
        let spline = |u| spline(knots, u);
        let mut distances = Vec::with_capacity(segments + 1);
        let mut length = 0.;
        let mut last = spline(0.);
        for i in 0..=segments {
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
        if target > 0. {
            for p in &mut points {
                for n in &mut p[..3] {
                    *n *= target / length;
                }
            }
            length = target;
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
        Self {
            points,
            length,
            id,
            width,
        }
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
