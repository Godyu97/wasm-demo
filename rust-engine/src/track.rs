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
// The world routes use metres after arc-length normalization. Keep the grid
// straight, with room behind it for the launch camera and the finish gantry.
const FUJI: &[[f32; 3]] = &[
    [0., 24., 0.],
    [0., 29., -167.],
    [85., 39., -269.],
    [267., 57., -310.],
    [319., 69., -389.],
    [258., 80., -471.],
    [104., 93., -485.],
    [51., 106., -551.],
    [124., 118., -637.],
    [332., 128., -671.],
    [532., 108., -593.],
    [618., 83., -394.],
    [557., 60., -243.],
    [655., 47., -113.],
    [686., 38., 70.],
    [553., 24., 213.],
    [323., 17., 179.],
    [157., 19., 272.],
    [21., 22., 197.],
];
const LI_RIVER: &[[f32; 3]] = &[
    [0., 10., 0.],
    [0., 12., -148.],
    [-93., 19., -263.],
    [-54., 16., -408.],
    [102., 8., -454.],
    [253., 11., -360.],
    [378., 22., -393.],
    [478., 32., -533.],
    [627., 25., -518.],
    [707., 12., -350.],
    [617., 9., -188.],
    [673., 18., -27.],
    [628., 25., 101.],
    [462., 17., 126.],
    [321., 9., 48.],
    [215., 11., 128.],
    [97., 14., 209.],
    [4., 12., 150.],
];
const SHANGHAI: &[[f32; 3]] = &[
    [0., 18., 0.],
    [0., 18., -243.],
    [112., 16., -468.],
    [434., 12., -573.],
    [749., 19., -540.],
    [859., 30., -422.],
    [850., 35., -257.],
    [721., 24., -168.],
    [685., 15., -43.],
    [779., 14., 29.],
    [951., 16., 52.],
    [1022., 26., 198.],
    [954., 29., 357.],
    [648., 15., 431.],
    [295., 12., 390.],
    [31., 16., 278.],
];
const BROOKLYN: &[[f32; 3]] = &[
    [0., 24., 0.],
    [0., 31., -224.],
    [0., 24., -466.],
    [28., 17., -590.],
    [118., 13., -623.],
    [375., 12., -623.],
    [469., 12., -544.],
    [496., 16., -376.],
    [583., 17., -314.],
    [757., 15., -333.],
    [825., 14., -253.],
    [825., 24., 26.],
    [753., 31., 104.],
    [573., 26., 100.],
    [481., 19., 185.],
    [416., 14., 341.],
    [196., 13., 350.],
    [26., 16., 271.],
    [0., 20., 130.],
];
const STEP: usize = 96;

// x y z, unit horizontal tangent x z, pitch, signed curvature
pub type Point = [f32; 7];

// Deterministic road banking (camber) shared across physics and rendering.
pub fn bank_angle(track_id: u8, curve: f32) -> f32 {
    let gain = [16., 12., 20., 15., 14., 13., 11.][track_id.min(6) as usize];
    (-curve * gain).clamp(-0.22, 0.22)
}

pub struct Track {
    pub id: u8,
    pub width: f32,
    pub points: Vec<Point>,
    pub length: f32,
    pub bends: Vec<Bend>,
}

pub struct Bend {
    pub s: f32,
    pub curve: f32,
}

impl Bend {
    // Same lateral load scale as the combined-slip model.
    pub fn speed(&self, tune: u8) -> f32 {
        ([39., 43., 36.][tune as usize] / self.curve.abs())
            .sqrt()
            .min(81.)
    }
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
            3 => (FUJI, 7.2, 3450.),
            4 => (LI_RIVER, 7.8, 3050.),
            5 => (SHANGHAI, 8.6, 4100.),
            6 => (BROOKLYN, 7.3, 3650.),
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
        // Pick the strongest curvature within a 115 m window on either side.
        // This keeps the cue stable and scores a long sweeper only once.
        let radius = (115. * SAMPLES as f32 / length).round() as usize;
        let mut bends = Vec::new();
        for (i, p) in points.iter().enumerate() {
            let k = p[6].abs();
            if k >= 0.006
                && (1..=radius).all(|d| {
                    k > points[(i + SAMPLES - d) % SAMPLES][6].abs()
                        && k >= points[(i + d) % SAMPLES][6].abs()
                })
            {
                bends.push(Bend {
                    s: i as f32 * length / SAMPLES as f32,
                    curve: p[6],
                });
            }
        }
        Self {
            bends,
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
