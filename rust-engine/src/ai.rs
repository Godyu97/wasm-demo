use crate::{Bike, N, items::Slick, physics::Input, track::Track};

#[derive(Clone, Copy, Debug)]
pub struct Personality {
    pub aggression: f32,
    pub corner_skill: f32,
    pub boost_eagerness: f32,
    pub line_tightness: f32,
    pub draft_bias: f32,
}

// Index 0 is an unused placeholder for the player; 1..=7 map to:
// Viper, Blaze, Nova, Ghost, Havoc, Jinx, Rook.
const PERSONALITIES: [Personality; N] = [
    Personality {
        aggression: 0.50,
        corner_skill: 0.50,
        boost_eagerness: 0.50,
        line_tightness: 0.50,
        draft_bias: 0.50,
    },
    // Viper: sharp opportunistic striker, tight lines
    Personality {
        aggression: 0.78,
        corner_skill: 0.72,
        boost_eagerness: 0.56,
        line_tightness: 0.84,
        draft_bias: 0.62,
    },
    // Blaze: all-out nitro sprinter, fiery but looser lines
    Personality {
        aggression: 0.62,
        corner_skill: 0.58,
        boost_eagerness: 0.94,
        line_tightness: 0.50,
        draft_bias: 0.45,
    },
    // Nova: clinical apex master, smooth and disciplined
    Personality {
        aggression: 0.34,
        corner_skill: 0.95,
        boost_eagerness: 0.68,
        line_tightness: 0.92,
        draft_bias: 0.54,
    },
    // Ghost: slipstream hunter, stalks wakes then passes
    Personality {
        aggression: 0.44,
        corner_skill: 0.82,
        boost_eagerness: 0.76,
        line_tightness: 0.74,
        draft_bias: 0.96,
    },
    // Havoc: heavy brawler, aggressively intercepts and swings
    Personality {
        aggression: 0.96,
        corner_skill: 0.48,
        boost_eagerness: 0.60,
        line_tightness: 0.38,
        draft_bias: 0.32,
    },
    // Jinx: erratic trickster, weaves wide, opportunistic boosts & jabs
    Personality {
        aggression: 0.70,
        corner_skill: 0.64,
        boost_eagerness: 0.82,
        line_tightness: 0.28,
        draft_bias: 0.72,
    },
    // Rook: steady defensive blocker, solid corners, patient
    Personality {
        aggression: 0.26,
        corner_skill: 0.76,
        boost_eagerness: 0.42,
        line_tightness: 0.80,
        draft_bias: 0.58,
    },
];

pub fn personality(index: usize) -> Personality {
    PERSONALITIES[index.min(N - 1)]
}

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
    let p = personality(index);
    let id = index as f32;
    let curve = track.at(b.s + 26.)[6];
    let raw_gap = bikes[0].s - b.s;
    let pace = [55.5, 59.5, 63.0][level as usize];
    let line = (curve * (176. + p.line_tightness * 55.)).clamp(-3.2, 3.2);
    let weave = (1.15 - p.line_tightness * 0.85) * 2.8;
    let mut aim = line + ((b.s * 0.009) + id * 3.7).sin() * weave;
    let corner_drag = 155. * (1.20 - p.corner_skill * 0.45);
    // Tighter Street/Pro pursuit curve keeps the pack visible and competitive
    // without rubber-banding Elite unfairly ahead.
    let gap_adjust = if raw_gap >= 0. {
        let rate = [0.22, 0.24, 0.20][level as usize];
        let cap = [24.0, 26.0, 24.0][level as usize];
        (raw_gap * rate).min(cap)
    } else {
        let rate = [0.09, 0.06, 0.035][level as usize];
        let cap = [-8.5, -5.5, -3.5][level as usize];
        (raw_gap * rate).max(cap)
    };
    let mut target = pace + gap_adjust + id * 0.58 - curve.abs() * corner_drag;
    let mut attack = 0.;
    let mut urgency = 0.;
    let mut evade = 0.;
    let mut draft_dist = 24.;
    let mut draft_x = None;
    let strike_dz = 1.85 + p.aggression * 0.55;
    let strike_dx = 2.15 + p.aggression * 0.45;
    let intercept_dz = 6. + p.aggression * 6.5;
    let intercept_dx = 3.8 + p.aggression * 2.4;
    for (j, r) in bikes.iter().enumerate() {
        if j == index || r.finish > 0. || r.crash > 0. {
            continue;
        }
        let dz = track.delta(b.s, r.s);
        let dx = r.x - b.x;
        if (j != 0 || level > 0 || r.stun == 0. && r.hp > 25.)
            && dz.abs() < strike_dz
            && dx.abs() < strike_dx
            && b.ai_wait <= 0.
        {
            attack = dx.signum();
        }
        if j == 0
            && (level > 0 || p.aggression > 0.6 || index % 3 == 0)
            && dz.abs() < intercept_dz
            && b.ai_wait < 0.7 + p.aggression * 0.5
            && dx.abs() < intercept_dx
        {
            aim = r.x - dx.signum() * 1.58;
        }
        if (4.5..draft_dist).contains(&dz) && dx.abs() < 4.5 {
            draft_dist = dz;
            draft_x = Some(r.x);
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
    if let Some(wake_x) = draft_x
        && urgency == 0.
        && curve.abs() < 0.008
    {
        aim += (wake_x - aim) * p.draft_bias * 0.65;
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
    let gain = 0.34 + p.corner_skill * 0.14;
    let feed = 0.012 + p.corner_skill * 0.004;
    let steer = ((aim.clamp(1.7 - track.width, track.width - 1.7) - b.x) * gain - b.vx * 0.095
        + curve * b.speed * b.speed * feed)
        .clamp(-1., 1.);
    // Stagger boost windows rather than sending the entire pack at once.
    // Trailing rivals engage pursuit boost aggressively so the pack stays
    // visible and dramatic without rubber-banding unfairly past a clean leader.
    let chase_gap = [48., 28., 10.][level as usize] - (p.boost_eagerness - 0.5) * 14.;
    let pursuit = [18., 6., -10.][level as usize] - (p.boost_eagerness - 0.5) * 16.;
    let min_nitro = 26. - p.boost_eagerness * 18.;
    let launch = [0.42, 0.95, 1.55][level as usize]
        * (0.34 + (index * 3 % 8) as f32 * 0.13)
        * (0.85 + p.boost_eagerness * 0.35);
    let boost = (standing && time < launch)
        || (raw_gap > 95. && b.nitro > 4.)
        || (raw_gap > chase_gap && b.nitro > 6. && curve.abs() < 0.022)
        || raw_gap > pursuit
            && b.nitro > min_nitro
            && curve.abs() < 0.009 + p.boost_eagerness * 0.002
            && (time * (1.1 + p.boost_eagerness * 0.4) + id).sin()
                > 0.34 - p.boost_eagerness * 0.38 - level as f32 * 0.16;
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
        use_item: b.item != 0
            && (b.item != 4 || b.hp < 80.)
            && (b.item != 3 || raw_gap.abs() < 16.),
    }
}

/// Fair multiplayer AI pilot with zero single-player rubber-banding toward any slot.
#[allow(clippy::too_many_arguments)]
pub fn pilot_multiplayer(
    index: usize,
    bikes: &[Bike; N],
    active: &[bool; N],
    track: &Track,
    oil: &[Slick; N],
    time: f32,
    level: u8,
    combat_enabled: bool,
) -> Decision {
    let b = &bikes[index];
    let p = personality(index);
    let id = index as f32;
    let level = level.min(2);
    let curve = track.at(b.s + 26.)[6];
    let pace = [56.0, 61.5, 66.5][level as usize];
    let line = (curve * (176. + p.line_tightness * 55.)).clamp(-3.2, 3.2);
    let weave = (1.15 - p.line_tightness * 0.85) * 2.4;
    let mut aim = line + ((b.s * 0.009) + id * 3.7).sin() * weave;
    let corner_drag = 155. * (1.20 - p.corner_skill * 0.45);
    let mut target = pace + (p.boost_eagerness - 0.5) * 2.0 - curve.abs() * corner_drag;
    let mut attack = 0.;
    let mut urgency = 0.;
    let mut evade = 0.;
    let mut draft_dist = 24.;
    let mut draft_x = None;
    let mut emp_target_near = false;
    let mut oil_target_behind = false;
    let mut intercept_best = f32::INFINITY;
    let mut intercept_aim = None;
    let strike_dz = 1.85 + p.aggression * 0.55;
    let strike_dx = 2.15 + p.aggression * 0.45;
    let intercept_dz = 6. + p.aggression * 6.5;
    let intercept_dx = 3.8 + p.aggression * 2.4;

    for (j, r) in bikes.iter().enumerate() {
        if j == index || !active[j] || r.finish > 0. || r.crash > 0. {
            continue;
        }
        let dz = track.delta(b.s, r.s);
        let dx = r.x - b.x;
        let dist = dz.hypot(dx);
        if dist < 15.5 {
            emp_target_near = true;
        }
        if (-26.0..-2.0).contains(&dz) && dx.abs() < 2.8 {
            oil_target_behind = true;
        }
        if combat_enabled && dz.abs() < strike_dz && dx.abs() < strike_dx && b.ai_wait <= 0. {
            attack = if dx >= 0. { 1. } else { -1. };
        }
        if combat_enabled
            && (level > 0 || p.aggression > 0.6)
            && dz.abs() < intercept_dz
            && b.ai_wait < 0.7 + p.aggression * 0.5
            && dx.abs() < intercept_dx
            && dist < intercept_best
        {
            intercept_best = dist;
            let side = if dx >= 0. { 1. } else { -1. };
            intercept_aim = Some(r.x - side * 1.58);
        }
        if (4.5..draft_dist).contains(&dz) && dx.abs() < 4.5 {
            draft_dist = dz;
            draft_x = Some(r.x);
        }
        if (0.0..12.).contains(&dz) && dx.abs() < 1.7 {
            let risk = (1. - dz / 12.) * (1.7 - dx.abs());
            if risk > urgency {
                urgency = risk;
                evade = if b.x.abs() > 5. {
                    -b.x.signum()
                } else if dx >= 0. {
                    -1.
                } else {
                    1.
                };
                if dz < 3. {
                    target = target.min(r.speed - 2.);
                }
            }
        }
    }

    if let Some(ia) = intercept_aim {
        aim = ia;
    } else if let Some(wake_x) = draft_x
        && urgency == 0.
        && curve.abs() < 0.008
    {
        aim += (wake_x - aim) * p.draft_bias * 0.65;
    }
    if combat_enabled {
        for hazard in oil {
            if hazard.life <= 0. {
                continue;
            }
            let dz = track.delta(b.s, hazard.s);
            if (0.0..42.).contains(&dz) && (hazard.x - b.x).abs() < 2.2 {
                let side = if b.x >= hazard.x { 1. } else { -1. };
                aim = hazard.x + side * 3.;
            }
        }
    }
    if urgency > 0. {
        aim = b.x + evade * (1.8 + urgency);
    }

    let gain = 0.34 + p.corner_skill * 0.14;
    let feed = 0.012 + p.corner_skill * 0.004;
    let steer = ((aim.clamp(1.7 - track.width, track.width - 1.7) - b.x) * gain - b.vx * 0.095
        + curve * b.speed * b.speed * feed)
        .clamp(-1., 1.);

    let min_nitro = 30. - p.boost_eagerness * 18. - level as f32 * 4.;
    let launch = [0.42, 0.85, 1.30][level as usize]
        * (0.45 + (index * 3 % 8) as f32 * 0.08)
        * (0.85 + p.boost_eagerness * 0.30);
    let boost = (time < launch && b.nitro > 10.)
        || (b.nitro > min_nitro
            && curve.abs() < 0.009 + p.boost_eagerness * 0.002
            && (time * (1.1 + p.boost_eagerness * 0.4) + id).sin()
                > 0.36 - p.boost_eagerness * 0.35 - level as f32 * 0.14);

    let use_item = combat_enabled
        && match b.item {
            1 => curve.abs() < 0.012 && b.speed > 25.,
            2 => oil_target_behind,
            3 => emp_target_near,
            4 => b.hp < 80.,
            _ => false,
        };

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
        use_item,
    }
}
