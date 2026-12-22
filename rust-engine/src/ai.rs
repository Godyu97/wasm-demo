use crate::{Bike, N, items::Slick, physics::Input, track::Track};

pub struct Decision {
    pub drive: Input,
    pub attack: f32,
    pub use_item: bool,
}

pub fn pilot(
    index: usize,
    bikes: &[Bike; N],
    track: &Track,
    oil: &[Slick; N],
    time: f32,
    level: u8,
    standing: bool,
) -> Decision {
    let b = &bikes[index];
    let id = index as f32;
    let curve = track.at(b.s + 26.)[6];
    let gap = (bikes[0].s - b.s).clamp(-105., 110.);
    let pace = [49., 54., 58.][level as usize];
    let line = (curve * 206.).clamp(-3., 3.);
    let mut aim = line + ((b.s * 0.009) + id * 3.7).sin() * 2.8;
    let mut target = pace + gap * 0.105 + id * 0.72 - curve.abs() * 240.;
    let mut attack = 0.;
    let mut urgency = 0.;
    let mut evade = 0.;
    for (j, r) in bikes.iter().enumerate() {
        if j == index || r.finish > 0. || r.crash > 0. {
            continue;
        }
        let dz = track.delta(b.s, r.s);
        let dx = r.x - b.x;
        if (j != 0 || level > 0 || r.stun == 0. && r.hp > 25.)
            && dz.abs() < 2.
            && dx.abs() < 2.35
            && b.ai_wait <= 0.
        {
            attack = dx.signum();
        }
        if j == 0
            && (level > 0 || index % 3 == 0)
            && dz.abs() < 9.
            && b.ai_wait < 0.9
            && dx.abs() < 5.
        {
            aim = r.x - dx.signum() * 1.58;
        }
        if (0.0..12.).contains(&dz) && dx.abs() < 1.7 {
            let risk = (1. - dz / 12.) * (1.7 - dx.abs());
            if risk > urgency {
                urgency = risk;
                evade = if b.x.abs() > 5. {
                    -b.x.signum()
                } else {
                    -dx.signum()
                };
                if dz < 3. {
                    target = target.min(r.speed - 2.);
                }
            }
        }
    }
    for hazard in oil {
        if hazard.life <= 0. {
            continue;
        }
        let dz = track.delta(b.s, hazard.s);
        if (0.0..42.).contains(&dz) && (hazard.x - b.x).abs() < 2.2 {
            aim = hazard.x + (b.x - hazard.x).signum() * 3.;
        }
    }
    if urgency > 0. {
        aim = b.x + evade * (1.8 + urgency);
    }
    let steer = ((aim.clamp(1.7 - track.width, track.width - 1.7) - b.x) * 0.38 - b.vx * 0.095
        + curve * b.speed * b.speed * 0.014)
        .clamp(-1., 1.);
    // Stagger boost windows rather than sending the entire pack at once.
    let pursuit = [24., 6., -13.][level as usize];
    let launch = [0.38, 0.95, 1.55][level as usize] * (0.34 + (index * 3 % 8) as f32 * 0.13);
    let boost = (standing && time < launch)
        || gap > pursuit
            && b.nitro > 12.
            && curve.abs() < 0.009
            && (time * 1.3 + id).sin() > 0.16 - level as f32 * 0.18;
    Decision {
        drive: Input {
            steer,
            gas: ((target - b.speed) * 0.36 + 0.8).clamp(0., 1.),
            brake: if boost || b.turbo > 0. {
                0.
            } else {
                ((b.speed - target - 3.) * 0.07).clamp(0., 0.45)
            },
            boost,
        },
        attack,
        use_item: b.item != 0 && (b.item != 4 || b.hp < 80.) && (b.item != 3 || gap.abs() < 16.),
    }
}
