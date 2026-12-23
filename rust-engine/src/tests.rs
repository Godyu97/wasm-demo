use super::*;

#[test]
fn fixed_steps_and_shared_views() {
    let (mut a, mut b) = (Race::new(), Race::new());
    let ptr = a.state_ptr();
    for _ in 0..120 {
        a.advance(1. / 120., GAS | LEFT, 0);
    }
    for _ in 0..30 {
        b.advance(1. / 30., GAS | LEFT, 0);
    }
    assert_eq!(a.bikes[0].s, b.bikes[0].s);
    assert!(a.bikes[0].lean > 0. && a.bikes[0].x < 0.);
    assert!(a.bikes[0].speed > 36.);
    a.reset();
    assert_eq!(ptr, a.state_ptr());
    assert_eq!(a.states[0], a.states[1]);
}

#[test]
fn short_input_and_stamina() {
    let mut a = Race::new();
    a.advance(0.001, 0, SWITCH);
    a.advance(0.02, 0, JAB_RIGHT);
    assert_eq!(a.bikes[0].weapon, 1);
    assert!(a.bikes[0].stamina < 100.);
    assert!(a.bikes[0].phase() < 0.);
    assert_eq!(a.bikes[0].attack_side, 1.);
}

#[test]
fn strike_has_side_window_single_contact_and_stop() {
    let mut a = Race::new();
    a.bikes[0].weapon = 3;
    a.bikes[1].s = 0.;
    a.bikes[1].x = -2.;
    a.bikes[0].attack(-1.);
    assert!(!a.bikes[0].touches(-2., 0.));
    a.bikes[0].attack_time = 0.2;
    assert!(!a.bikes[0].touches(2., 0.));
    a.contacts();
    assert_eq!(a.bikes[1].hp, 60.);
    assert!(a.bikes[1].vx < 0.);
    a.contacts();
    assert_eq!(a.bikes[1].hp, 60.);
    a.advance(0.059, GAS, 0);
    assert_eq!(a.ticks, 0);
    a.advance(0.012, GAS, 0);
    assert_eq!(a.ticks, 1);
}

#[test]
fn fairing_contact_reports_each_side_once_without_damage() {
    let mut race = Race::new();
    for side in [-1., 1.] {
        race.reset();
        race.bikes[1].s = 0.;
        race.bikes[1].x = side;
        race.bikes[0].vx = side * 4.;
        race.advance(1. / 60., GAS, 0);
        let frame = &race.states[race.current];
        let (near, far) = if side > 0. {
            (BUMP_RIGHT, BUMP_LEFT)
        } else {
            (BUMP_LEFT, BUMP_RIGHT)
        };
        assert_eq!(frame[HEADER + 24] as u32, near);
        assert_eq!(frame[HEADER + STRIDE + 24] as u32, far);
        assert_eq!(race.bikes[0].hp, 100.);
        assert_eq!(race.bikes[1].hp, 100.);

        // Keep pushing, then separate and hit the same opponent again.
        for separated in [false, true] {
            if separated {
                race.bikes[1].x = 3. * side;
                race.advance(1. / 60., GAS, 0);
            }
            race.bikes[1].x = race.bikes[0].x + side;
            race.bikes[0].vx = side * 5.;
            race.bikes[1].vx = 0.;
            race.advance(1. / 60., GAS, 0);
            assert_eq!(race.bikes[0].events, if separated { near } else { 0 });
        }
    }
}

#[test]
fn airborne_item_use_ignores_empty_slot_and_allows_nitro() {
    let mut race = Race::new();
    race.configure(2, 0);
    race.bikes[0].height = 2.;
    race.advance(1. / 60., GAS, ACTION);
    assert_eq!(race.bikes[0].cooldown, 0.);
    assert!(!race.bikes[0].boosting);

    race.bikes[0].item = 1;
    race.advance(1. / 60., GAS, ACTION);
    assert_eq!(race.bikes[0].item, 0);
    assert!(race.bikes[0].boosting);
    assert_ne!(race.bikes[0].events & BOOST, 0);
}

#[test]
fn pickups_apply_and_expire() {
    let mut a = Race::new();
    a.boxes[1].s = 0.;
    a.pickups();
    assert_eq!(a.bikes[0].item, 1);
    a.deploy(0);
    assert!(a.bikes[0].turbo > 0.);
    a.bikes[0].item = 2;
    a.deploy(0);
    assert_eq!(a.oil[0].life, 0.);
    a.bikes[0].cooldown = 0.;
    a.deploy(0);
    a.bikes[1].s = -3.;
    a.bikes[1].x = 0.;
    a.pickups();
    assert!(a.bikes[1].slide > 0.);
    assert_eq!(a.oil[0].life, 0.);
    a.bikes[0].item = 3;
    a.bikes[0].cooldown = 0.;
    a.deploy(0);
    // EMP has a 0.35s telegraph before detonating.
    assert!(a.bikes[0].emp_timer > 0.3);
    assert_eq!(a.bikes[1].stun, 0.);
    for _ in 0..45 {
        a.step_emp();
    }
    assert!(a.bikes[1].stun > 0.);
    a.bikes[0].hp = 20.;
    a.bikes[0].item = 4;
    a.bikes[0].cooldown = 0.;
    a.deploy(0);
    assert_eq!(a.bikes[0].hp, 75.);
}

#[test]
fn death_respawn_and_finish() {
    let mut a = Race::new();
    a.bikes[0].damage(100., 5.);
    assert!(a.bikes[0].crash > 0.);
    for _ in 0..300 {
        a.advance(1. / 120., GAS, 0);
    }
    assert_eq!(a.bikes[0].hp, 100.);
    assert!(a.bikes[0].shield > 0.);
    for _ in 0..960 {
        let steer = if a.bikes[0].x > 1. {
            LEFT
        } else if a.bikes[0].x < -1. {
            RIGHT
        } else {
            0
        };
        a.advance(0.25, GAS | steer, 0);
        assert!(a.states[a.current].iter().all(|x| x.is_finite()));
    }
    assert!(a.bikes[0].finish > 0.);
    assert!(a.bikes[1..].iter().all(|b| b.s > a.track.length));
    let t = a.ticks;
    a.advance(0.1, GAS, 0);
    assert_eq!(t, a.ticks);
}

#[test]
fn tracks_and_flight() {
    let lengths = [2567.66, 3200., 3800., 3450., 3050., 4100., 3650.];
    assert_eq!(lengths.len(), GATES.len());
    for (id, length) in lengths.into_iter().enumerate() {
        let mut r = Race::new();
        r.configure(id as u8, 3);
        assert_eq!(r.track_count(), 1536);
        assert!((r.track.length - length).abs() < 0.1);
        assert_eq!(r.track.at(0.), r.track.at(r.track.length));
        let mut airborne = false;
        let mut landed = false;
        for _ in 0..40000 {
            let steer = if r.bikes[0].x > 1. {
                LEFT
            } else if r.bikes[0].x < -1. {
                RIGHT
            } else {
                0
            };
            r.advance(1. / 120., GAS | NITRO | steer, 0);
            assert!(r.bikes.iter().all(|b| (0.0..=3.0).contains(&b.height)));
            if r.bikes[0].height > 0.1 {
                airborne = true;
            } else if airborne {
                landed = true;
            }
            if r.bikes[0].finish > 0. {
                break;
            }
        }
        assert_eq!(landed, matches!(id, 2 | 3 | 6));
        assert!(r.laps.iter().all(|t| *t > 0.));
        assert!((r.laps.iter().sum::<f32>() - r.bikes[0].finish).abs() < 0.001);
        assert!(r.top_speed() > 36.);
        r.reset();
        assert_eq!(r.bikes[0].weapon, 3);
        r.bikes[0].item = 3;
        r.bikes[1].hp = 10.;
        r.deploy(0);
        for _ in 0..45 {
            r.step_emp();
        }
        assert_eq!(r.knockdowns(), 1);
    }
}

#[test]
fn high_speed_taps_settle_but_holding_reaches_full_lock() {
    let mut r = Race::new();
    r.configure(2, 0);
    r.contest(0, 1, true);
    for _ in 0..330 {
        r.advance(DT.into(), GAS | NITRO, 0);
    }
    assert!(r.bikes[0].speed > 75.);
    for _ in 0..12 {
        r.advance(DT.into(), GAS | RIGHT, 0);
    }
    let initial = r.bikes[0].x;
    assert!(initial > 0.12);
    for _ in 0..48 {
        r.advance(DT.into(), GAS, 0);
    }
    assert!((r.bikes[0].x - initial).abs() < 0.52);
    assert!(r.bikes[0].vx.abs() < 0.1);
    for _ in 0..54 {
        r.advance(DT.into(), GAS | LEFT, 0);
    }
    assert!(r.bikes[0].steer < -0.98);
    r.advance(DT.into(), BRAKE | NITRO, 0);
    assert!(!r.bikes[0].boosting);
}

#[test]
fn corner_guidance_follows_the_race_and_rewards_each_apex_once() {
    for id in 0..GATES.len() {
        let mut r = Race::new();
        r.configure(id as u8, 0);
        r.contest(0, 2, false);
        let turns = r.turn_count();
        assert!(turns > 0);
        for i in 0..2 * turns {
            let s = r.track.bends[i % turns].s + (i / turns) as f32 * r.track.length;
            let target = r.turn_speed() / 3.6;
            assert!(r.turn_distance() > 0.);
            r.bikes[0].s = s - 1.;
            r.bikes[0].speed = target.abs() + 10.;
            assert!(r.brake_now());
            r.bikes[0].speed = target.abs();
            assert!(!r.brake_now());
            r.bikes[0].s = s;
            r.bikes[0].x = target.signum() * 2.;
            r.bikes[0].lean = -target.signum() * 0.45;
            r.bikes[0].nitro = 0.;
            r.bikes[0].events = 0;
            r.skills();
            assert_ne!(r.bikes[0].events & APEX, 0);
            assert!(r.bikes[0].nitro >= 16.);
            assert!(r.bikes[0].turbo >= 0.38);
            r.skills();
            assert_eq!(r.clean_turns(), (i + 1) as u32);
        }
        assert_eq!(r.turn_speed(), 0.);
        assert_eq!(r.turn_distance(), 0.);
        r.reset();
        assert_eq!(r.clean_turns(), 0);
        let target = r.turn_speed() / 3.6;
        r.bikes[0].s = r.turn_distance();
        r.bikes[0].speed = target.abs();
        r.bikes[0].x = -target.signum() * 2.;
        r.bikes[0].lean = -target.signum() * 0.45;
        r.skills();
        assert_eq!(r.clean_turns(), 0);
    }
}

#[test]
fn vertical_clearance_and_direct_knockdown() {
    let mut r = Race::new();
    r.configure(2, 3);
    r.bikes[0].attack(-1.);
    r.bikes[0].attack_time = 0.2;
    r.bikes[0].height = 2.;
    r.bikes[1].s = 0.;
    r.bikes[1].x = -2.;
    r.bikes[1].hp = 20.;
    r.contacts();
    assert_eq!(r.bikes[1].hp, 20.);
    r.boxes[1].s = 0.;
    r.pickups();
    assert_eq!(r.bikes[0].item, 0);
    r.bikes[0].height = 0.;
    r.contacts();
    r.contacts();
    assert_eq!(r.knockdowns(), 1);
}

#[test]
fn launch_only_fires_on_the_grid_and_reset_keeps_contest_rules() {
    let mut r = Race::new();
    r.contest(2, 2, false);
    assert_eq!(r.top_speed(), 0.);
    assert_eq!(r.states[r.current][3], 2.);
    r.advance(1. / 120., GAS, START_BOOST);
    assert_ne!(r.bikes[0].events & LAUNCH, 0);
    assert!(r.bikes[0].boosting);
    assert_eq!(r.bikes[0].nitro, 100.);
    r.advance(1. / 120., GAS, START_BOOST);
    assert_eq!(r.bikes[0].events & LAUNCH, 0);
    r.reset();
    assert_eq!(r.lap_count, 2);
    assert_eq!(r.bikes[0].speed, 0.);
    r.advance(1. / 60., BRAKE, START_BOOST);
    assert!(!r.bikes[0].boosting);
}

#[test]
fn gates_score_once_per_crossing_and_repeat_next_lap() {
    let mut r = Race::new();
    r.contest(1, 2, false);
    for i in 0..=r.gate_count() {
        r.bikes[0].s = r.gate_distance(i % 10) + r.track.length * (i / 10) as f32;
        r.bikes[0].x = if i == 2 { 0. } else { r.gate_offset(i % 10) };
        r.bikes[0].nitro = 0.;
        r.skills();
        r.skills();
        if i == 2 {
            assert_eq!(r.chain(), 0);
            assert_eq!(r.bikes[0].nitro, 0.);
        } else {
            assert_eq!(r.bikes[0].nitro, 14.);
        }
    }
    assert_eq!(r.gates(), 10);
    assert_eq!(r.longest_chain(), 8);
    r.reset();
    assert_eq!((r.gates(), r.chain(), r.longest_chain()), (0, 0, 0));
}

#[test]
fn draft_requires_alignment_and_overtaking_the_charged_target() {
    let mut r = Race::new();
    r.bikes[3].x = -4.;
    for _ in 0..90 {
        r.skills();
    }
    assert_eq!(r.draft(), 0.);
    r.bikes[1].x = 0.;
    for _ in 0..70 {
        r.skills();
    }
    assert_eq!(r.draft(), 1.);
    assert_ne!(r.bikes[0].events & DRAFT, 0);
    r.bikes[0].nitro = 10.;
    r.bikes[0].s = 6.;
    r.skills();
    r.skills();
    assert_eq!(r.draft_passes(), 1);
    assert_eq!(r.bikes[0].nitro, 30.);
    r.reset();
    assert_eq!(r.draft_passes(), 0);
}

#[test]
fn time_trial_has_no_rivals_combat_or_pickups() {
    let mut r = Race::new();
    r.contest(1, 3, true);
    let grid = r.bikes[1].s;
    for _ in 0..500 {
        r.advance(0.25, GAS | JAB_LEFT, ACTION);
        assert_eq!(r.bikes[0].stamina, 100.);
        assert_eq!(r.bikes[0].item, 0);
        assert_eq!(r.position, 1);
    }
    assert_eq!(grid, r.bikes[1].s);
    assert_eq!(r.draft_passes(), 0);
    assert!(r.bikes[0].finish > 0.);
    assert_eq!(r.bikes[0].finish, r.lap_time(0));
    assert_eq!(r.lap_time(1), 0.);
}

#[test]
fn analog_inputs_have_dead_stop_and_setup_changes_the_ride() {
    let mut r = Race::new();
    r.contest(0, 1, true);
    r.axes(f32::NAN, f32::INFINITY, -1.);
    assert_eq!(r.axes, [0.; 3]);
    r.axes(0.42, 0.68, 0.);
    for _ in 0..6 {
        r.advance(0.25, 0, 0);
    }
    assert!(r.bikes[0].x > 0.);
    assert!((0.41..0.43).contains(&r.bikes[0].steer));
    r.axes(0., 1., 1.);
    for _ in 0..5 {
        r.advance(0.25, 0, 0);
    }
    assert_eq!(r.bikes[0].speed, 0.);
    let mut speeds = [0.; 3];
    for tune in [0, 1, 2] {
        r.reset();
        r.setup(tune);
        assert_eq!(r.axes, [0.; 3]);
        for _ in 0..10 {
            r.advance(0.25, GAS, 0);
        }
        speeds[tune as usize] = r.bikes[0].speed;
        r.setup(0);
        assert_eq!(r.bikes[0].tune, tune);
    }
    assert!(speeds[1] < speeds[0] && speeds[0] < speeds[2]);
}

#[test]
fn drift_boost_charges_decays_and_triggers_three_tiers() {
    let mut r = Race::new();
    r.contest(0, 1, true);
    let cases = [
        (0.45_f32, 10.0_f32, 0.45_f32),
        (0.75_f32, 18.0_f32, 0.75_f32),
        (0.95_f32, 26.0_f32, 1.10_f32),
    ];
    for (idx, (charge, expected_nitro, expected_turbo)) in cases.into_iter().enumerate() {
        r.challenge.drift_charge = charge;
        r.bikes[0].drifting = false;
        r.bikes[0].slip = 0.1;
        r.bikes[0].speed = 40.;
        r.bikes[0].nitro = 10.;
        r.bikes[0].turbo = 0.;
        r.bikes[0].events = 0;
        r.skills();
        assert_eq!(r.drift_boosts(), idx as u32 + 1);
        assert_eq!(r.drift_charge(), 0.);
        assert_ne!(r.bikes[0].events & DRIFT_BOOST, 0);
        assert_eq!(r.bikes[0].nitro, 10. + expected_nitro);
        assert_eq!(r.bikes[0].turbo, expected_turbo);
    }

    // Charging requires intentional drift, slip > 0.34, speed > 24, grounded, healthy.
    r.reset();
    assert_eq!((r.drift_charge(), r.drift_boosts()), (0., 0));
    // Passive high slip without intentional drift does NOT charge.
    r.bikes[0].speed = 45.;
    r.bikes[0].slip = 0.6;
    r.bikes[0].drifting = false;
    r.skills();
    assert_eq!(r.drift_charge(), 0.);

    // Too slow while drifting does not charge.
    r.bikes[0].speed = 23.;
    r.bikes[0].drifting = true;
    r.skills();
    assert_eq!(r.drift_charge(), 0.);

    // Intentional drift at speed charges cleanly.
    r.bikes[0].speed = 45.;
    for _ in 0..35 {
        r.skills();
    }
    let charged = r.drift_charge();
    assert!(charged > 0.15 && charged < 0.35);

    // Exiting drift below Tier 1 threshold decays slowly without releasing.
    r.bikes[0].drifting = false;
    r.bikes[0].slip = 0.28;
    r.skills();
    assert!(r.drift_charge() < charged && r.drift_charge() > 0.);
    assert_eq!(r.drift_boosts(), 0);

    // Oil slick clears drift charge immediately.
    r.bikes[0].drifting = true;
    r.bikes[0].slide = 1.;
    r.skills();
    assert_eq!(r.drift_charge(), 0.);
    r.bikes[0].slide = 0.;

    // Airborne or stunned blocks release; crash clears charge.
    r.challenge.drift_charge = 0.6;
    r.bikes[0].drifting = false;
    r.bikes[0].slip = 0.1;
    r.bikes[0].stun = 0.2;
    r.bikes[0].events = 0;
    r.skills();
    assert_eq!(r.drift_boosts(), 0);
    assert_eq!(r.bikes[0].events & DRIFT_BOOST, 0);
    r.bikes[0].stun = 0.;
    r.bikes[0].height = 0.5;
    r.skills();
    assert_eq!(r.drift_boosts(), 0);
    r.bikes[0].crash = 1.;
    r.skills();
    assert_eq!(r.drift_charge(), 0.);
}

#[test]
fn position_weighted_pickups_favor_comeback_and_defense() {
    let mut trail_counts = [0usize; 5];
    let mut lead_counts = [0usize; 5];
    let mut mid_counts = [0usize; 5];
    for i in 0..36 {
        let raw = 1 + ((i + i / 6 + 3) % 4) as u8;
        trail_counts[items::pick_item(8, raw, i) as usize] += 1;
        lead_counts[items::pick_item(1, raw, i) as usize] += 1;
        mid_counts[items::pick_item(4, raw, i) as usize] += 1;
    }
    // Trailing riders heavily favor Nitro (1), EMP (3), Repair (4); no Oil (2).
    assert_eq!(trail_counts[2], 0);
    assert_eq!(trail_counts[1] + trail_counts[3] + trail_counts[4], 36);
    // Leaders heavily favor Oil (2) and Repair (4).
    assert!(lead_counts[2] + lead_counts[4] >= 28);
    assert_eq!(lead_counts[3], 0);
    // Mid-pack preserves the raw box distribution unchanged.
    let mut raw_counts = [0usize; 5];
    for i in 0..36 {
        raw_counts[(1 + ((i + i / 6 + 3) % 4)) as usize] += 1;
    }
    assert_eq!(&mid_counts[1..=4], &raw_counts[1..=4]);

    // End-to-end check via Race::pickups() stays deterministic.
    let mut r = Race::new();
    r.bikes[0].s = 500.; // leader (ahead of rivals at 5.8..40)
    r.boxes[0].s = 500.;
    r.boxes[0].x = 0.;
    r.boxes[0].kind = 3; // EMP remapped for leader
    r.pickups();
    assert!(matches!(r.bikes[0].item, 2 | 4 | 1));
    assert_ne!(r.bikes[0].item, 3);
}

#[test]
fn seven_rivals_have_distinct_personalities_and_driving_choices() {
    let personalities: Vec<_> = (1..N).map(ai::personality).collect();
    for i in 0..personalities.len() {
        for j in (i + 1)..personalities.len() {
            let (a, b) = (personalities[i], personalities[j]);
            assert!(
                (a.aggression - b.aggression).abs() > 0.05
                    || (a.corner_skill - b.corner_skill).abs() > 0.05
                    || (a.boost_eagerness - b.boost_eagerness).abs() > 0.05
                    || (a.line_tightness - b.line_tightness).abs() > 0.05
                    || (a.draft_bias - b.draft_bias).abs() > 0.05
            );
        }
    }
    // Havoc (5) is the most aggressive; Rook (7) is the least aggressive.
    assert!(ai::personality(5).aggression > ai::personality(7).aggression);
    // Blaze (2) is the most boost-eager; Rook (7) is the least.
    assert!(ai::personality(2).boost_eagerness > ai::personality(7).boost_eagerness);
    // Nova (3) has the highest corner_skill; Ghost (4) has the highest draft_bias.
    assert!(ai::personality(3).corner_skill > ai::personality(5).corner_skill);
    assert!(ai::personality(4).draft_bias > ai::personality(5).draft_bias);

    // Verify Ghost (high draft_bias) reacts more strongly to a bike ahead's
    // lateral offset than Havoc (low draft_bias), isolating draft_bias from
    // each rival's base weave phase.
    let track = Track::new(3); // straight start grid
    let oil = [Slick::default(); N];
    let measure = |idx: usize, target_x: f32| {
        let mut bikes = std::array::from_fn(Bike::grid);
        for b in &mut bikes {
            b.s = 500.;
        }
        bikes[1].s = 32.;
        bikes[1].x = target_x;
        bikes[idx].s = 20.;
        bikes[idx].x = 0.;
        bikes[idx].speed = 50.;
        bikes[idx].ai_wait = 2.;
        ai::pilot(idx, &bikes, &track, &oil, 5., 1, false).drive.steer
    };
    let ghost_delta = measure(4, 2.5) - measure(4, -2.5);
    let havoc_delta = measure(5, 2.5) - measure(5, -2.5);
    assert!(
        ghost_delta > havoc_delta,
        "ghost delta={ghost_delta} havoc delta={havoc_delta}"
    );
}

#[test]
fn crest_jumps_work_on_fuji_and_brooklyn_with_normal_gravity() {
    for id in [3u8, 6u8] {
        let mut r = Race::new();
        r.configure(id, 0);
        r.contest(0, 1, true);
        let mut peak_height = 0.0_f32;
        for _ in 0..8000 {
            let x = r.bikes[0].x;
            let steer = if x > 1. {
                LEFT
            } else if x < -1. {
                RIGHT
            } else {
                0
            };
            r.advance(DT.into(), GAS | NITRO | steer, 0);
            peak_height = peak_height.max(r.bikes[0].height);
            if r.bikes[0].finish > 0. {
                break;
            }
        }
        assert!(
            peak_height > 0.1 && peak_height < 1.2,
            "track {id} unexpected peak height {peak_height}"
        );
    }
}

#[test]
fn passive_gas_cruise_never_auto_drifts_while_brake_tap_drift_fires_all_three_tiers() {
    // Holding gas only across a full lap on Track 0 keeps passive slip <= 0.25 and 0 drift boosts.
    let mut r = Race::new();
    r.configure(0, 0);
    r.contest(0, 1, true);
    let mut max_passive_slip = 0.0_f32;
    for _ in 0..12000 {
        r.advance(DT.into(), GAS, 0);
        max_passive_slip = max_passive_slip.max(r.bikes[0].slip);
        if r.bikes[0].finish > 0. {
            break;
        }
    }
    assert!(r.bikes[0].finish > 0.);
    assert_eq!(r.drift_boosts(), 0);
    assert!(
        max_passive_slip <= 0.25,
        "passive slip exceeded 0.25: {max_passive_slip}"
    );

    // Brake-tap + steer intentional drift reliably charges and fires all 3 tiers.
    let tiers = [
        (65usize, 0.45_f32),  // Tier 1
        (110usize, 0.75_f32), // Tier 2
        (170usize, 1.10_f32), // Tier 3
    ];
    for (hold_ticks, expected_turbo) in tiers {
        let mut d = Race::new();
        d.configure(2, 0); // wide straight for clean drift measurement
        d.contest(0, 1, true);
        for _ in 0..420 {
            d.axes(0., 1., 0.);
            d.advance(DT.into(), 0, 0);
        }
        let mut max_slip = 0.0_f32;
        let mut max_yaw = 0.0_f32;
        let mut fired_turbo = 0.0_f32;
        // Initiate with brief brake tap + steer, sustain while modulating countersteer to stay off walls.
        for i in 0..hold_ticks {
            let brake = if i < 12 { 0.7 } else { 0. };
            // Modulate steer inside/countersteer to keep x within track bounds without exiting drift.
            let steer = if d.bikes[0].x > 4.5 {
                -0.35
            } else {
                0.75
            };
            d.axes(steer, 1., brake);
            d.advance(DT.into(), 0, 0);
            if d.bikes[0].drifting {
                max_slip = max_slip.max(d.bikes[0].slip);
                max_yaw = max_yaw.max(d.bikes[0].yaw.abs());
            }
        }
        // Straighten out to release drift boost.
        for _ in 0..60 {
            d.axes(0., 1., 0.);
            d.advance(DT.into(), 0, 0);
            if d.bikes[0].events & DRIFT_BOOST != 0 {
                fired_turbo = d.bikes[0].turbo;
                break;
            }
        }
        assert!(
            (0.55..=0.86).contains(&max_slip),
            "hold={hold_ticks} max_slip={max_slip}"
        );
        assert!(
            (0.36..=0.54).contains(&max_yaw),
            "hold={hold_ticks} max_yaw={max_yaw}"
        );
        assert_eq!(d.drift_boosts(), 1, "hold={hold_ticks} failed to fire");
        assert!(
            (fired_turbo - expected_turbo).abs() < 0.02,
            "hold={hold_ticks} turbo={fired_turbo} expected={expected_turbo}"
        );
    }
}

#[test]
fn six_speed_upshifts_emit_shift_and_tunes_reach_200_cleanly() {
    let mut times_200 = [0.0_f32; 3];
    let mut top_speeds = [0.0_f32; 3];
    for tune in 0..3u8 {
        let mut r = Race::new();
        r.configure(5, 0);
        r.contest(0, 1, true);
        r.setup(tune);
        let mut shifts = 0u32;
        for tick in 1..=3000 {
            let x = r.bikes[0].x;
            r.axes(-x * 0.25, 1., 0.);
            r.advance(DT.into(), 0, 0);
            let v = r.bikes[0].speed;
            top_speeds[tune as usize] = top_speeds[tune as usize].max(v);
            if times_200[tune as usize] == 0. && v * 3.6 >= 200. {
                times_200[tune as usize] = tick as f32 * DT;
            }
            if r.bikes[0].events & SHIFT != 0 {
                shifts += 1;
            }
        }
        assert!(shifts >= 4, "tune {tune} shifts={shifts}");
        assert!(
            times_200[tune as usize] > 0. && times_200[tune as usize] < 10.,
            "tune {tune} 0-200={}",
            times_200[tune as usize]
        );
    }
    // Grip (tune 1) is snappy (< 10s, ~7-8.5s) while trading ~8-10 km/h top straight speed vs Street (0).
    assert!(times_200[1] < 9.0, "grip 0-200={}", times_200[1]);
    assert!(top_speeds[1] < top_speeds[0] && top_speeds[0] < top_speeds[2]);
    let grip_gap_kmh = (top_speeds[0] - top_speeds[1]) * 3.6;
    assert!(
        (6.0..=12.0).contains(&grip_gap_kmh),
        "grip top speed gap={grip_gap_kmh} km/h"
    );
}

#[test]
fn landing_boost_fires_on_orbital_fuji_and_brooklyn_jumps() {
    for id in [2u8, 3u8, 6u8] {
        let mut r = Race::new();
        r.configure(id, 0);
        r.contest(0, 1, true);
        let mut land_boosts = 0u32;
        for _ in 0..10000 {
            let x = r.bikes[0].x;
            let steer = if x > 1. {
                LEFT
            } else if x < -1. {
                RIGHT
            } else {
                0
            };
            r.advance(DT.into(), GAS | NITRO | steer, 0);
            if r.bikes[0].events & LAND_BOOST != 0 {
                land_boosts += 1;
                assert!(r.bikes[0].turbo >= 0.54);
            }
            if r.bikes[0].finish > 0. {
                break;
            }
        }
        assert!(
            land_boosts >= 1,
            "track {id} did not trigger LAND_BOOST on clean jump landing"
        );
    }

    // Direct check: excessive lean blocks LAND_BOOST.
    let mut r = Race::new();
    r.configure(2, 0);
    r.bikes[0].height = 0.02;
    r.bikes[0].air_peak = 0.6;
    r.bikes[0].lean = 0.65;
    r.bikes[0].turbo = 0.;
    r.advance(DT.into(), GAS, 0);
    assert_eq!(r.bikes[0].events & LAND_BOOST, 0);
}

#[test]
fn banking_suspension_and_curb_rumble_behave_deterministically() {
    // Deterministic road banking signs and clamping.
    assert!(bank_angle(0, 0.01) < 0.);
    assert!(bank_angle(0, -0.01) > 0.);
    assert_eq!(bank_angle(2, 0.05), -0.22);
    assert_eq!(bank_angle(2, -0.05), 0.22);
    assert!(bank_angle(2, 0.01).abs() > bank_angle(6, 0.01).abs());

    // Launch/turbo squat and hard-braking nose-dive.
    let mut r = Race::new();
    r.configure(5, 0);
    r.contest(0, 1, true);
    let mut max_pitch = 0.0_f32;
    for i in 0..180 {
        r.advance(DT.into(), GAS | NITRO, if i == 0 { START_BOOST } else { 0 });
        max_pitch = max_pitch.max(r.bikes[0].pitch);
    }
    assert!(max_pitch > 0.10, "launch squat pitch={max_pitch}");
    let mut min_pitch = 0.0_f32;
    for _ in 0..120 {
        r.advance(DT.into(), BRAKE, 0);
        min_pitch = min_pitch.min(r.bikes[0].pitch);
    }
    assert!(min_pitch < -0.10, "brake dive pitch={min_pitch}");

    // Curb rumble adds drag near road edge vs centerline.
    let mut center = Race::new();
    let mut curb = Race::new();
    center.configure(5, 0);
    curb.configure(5, 0);
    curb.bikes[0].x = curb.track.width - 0.5;
    for _ in 0..60 {
        center.advance(DT.into(), GAS, 0);
        curb.bikes[0].x = curb.track.width - 0.5;
        curb.advance(DT.into(), GAS, 0);
    }
    assert!(
        curb.bikes[0].speed < center.bikes[0].speed - 0.3,
        "curb speed {} should be slower than center {}",
        curb.bikes[0].speed,
        center.bikes[0].speed
    );
}

#[test]
fn flow_tiers_progress_decay_and_reset_on_wall_crash() {
    let mut r = Race::new();
    r.configure(5, 0);
    r.contest(0, 1, true);
    assert_eq!(r.flow(), 0.);
    assert_eq!(r.flow_tier(), 0);

    // Skill events build Flow across tiers 0 -> 1 -> 2 -> 3 (OVERDRIVE).
    r.update_flow(LAUNCH);
    assert!((r.flow() - 0.28).abs() < 1e-4);
    assert_eq!(r.flow_tier(), 0);

    r.update_flow(GATE);
    assert!((r.flow() - 0.50).abs() < 1e-4);
    assert_eq!(r.flow_tier(), 1);

    r.update_flow(APEX);
    assert!((r.flow() - 0.74).abs() < 1e-4);
    assert_eq!(r.flow_tier(), 2);

    r.update_flow(DRIFT_BOOST);
    assert_eq!(r.flow(), 1.0);
    assert_eq!(r.flow_tier(), 3);

    // Overdrive tier 3 unlocks +9% top speed limiter above 83 m/s.
    r.bikes[0].speed = 82.;
    r.bikes[0].turbo = 2.;
    r.bikes[0].flow_tier = 3;
    for _ in 0..120 {
        r.advance(DT.into(), GAS | NITRO, 0);
    }
    assert!(
        r.bikes[0].speed > 86.,
        "overdrive speed={}",
        r.bikes[0].speed
    );

    // Hold window (~3.8s) keeps Flow intact, then decays at -0.14/s.
    r.challenge.flow = 0.8;
    r.challenge.add_flow(0.0); // resets flow_hold to 3.8
    for _ in 0..420 {
        r.update_flow(0); // 3.5s < 3.8s
    }
    assert!((r.flow() - 0.8).abs() < 1e-4);
    for _ in 0..180 {
        r.update_flow(0); // +1.5s -> 1.2s of decay (~0.168)
    }
    assert!(r.flow() < 0.70 && r.flow() > 0.55, "decayed flow={}", r.flow());

    // WALL drops Flow by -0.30; CRASH resets Flow to 0.0.
    let before_wall = r.flow();
    r.update_flow(WALL);
    assert!((r.flow() - (before_wall - 0.30).max(0.)).abs() < 0.01);
    r.update_flow(CRASH);
    assert_eq!(r.flow(), 0.);
    assert_eq!(r.flow_tier(), 0);

    // Reset clears Flow cleanly.
    r.update_flow(KO_BOUNTY);
    assert!(r.flow() > 0.4);
    r.reset();
    assert_eq!(r.flow(), 0.);
    assert_eq!(r.flow_tier(), 0);
}

#[test]
fn high_speed_near_miss_rewards_nitro_flow_and_respects_cooldown() {
    let mut r = Race::new();
    r.configure(5, 0);
    r.contest(0, 1, false);
    // Position player streaking past rival 1 with |dx|=1.6, |dz|=0.5, |dv|=20 m/s.
    r.bikes[0].s = 100.;
    r.bikes[0].x = 0.;
    r.bikes[0].speed = 60.;
    r.bikes[0].nitro = 50.;
    r.bikes[1].s = 100.5;
    r.bikes[1].x = 1.6;
    r.bikes[1].speed = 40.;
    for b in &mut r.bikes[2..] {
        b.s = 400.;
    }
    r.advance(DT.into(), GAS, 0);
    assert_eq!(r.near_misses(), 1);
    assert_ne!(r.bikes[0].events & NEAR_MISS, 0);
    assert!(r.bikes[0].nitro >= 58.);
    assert!(r.flow() >= 0.20);

    // Cooldown (2.5s) prevents immediate re-trigger on the same rival.
    r.bikes[0].s = 120.;
    r.bikes[1].s = 120.5;
    r.bikes[0].x = 0.;
    r.bikes[1].x = 1.6;
    r.bikes[0].speed = 60.;
    r.bikes[1].speed = 40.;
    r.advance(DT.into(), GAS, 0);
    assert_eq!(r.near_misses(), 1);
}

#[test]
fn four_weapon_combat_clash_wall_slam_ko_bounty_and_nemesis() {
    // 1. Fist (0) Parry / Clash against an incoming rival swing.
    let mut r = Race::new();
    r.bikes[0].weapon = 0;
    r.bikes[0].stamina = 60.;
    r.bikes[0].nitro = 40.;
    r.bikes[0].s = 50.;
    r.bikes[0].x = 0.;
    r.bikes[0].attack(1.);
    r.bikes[0].attack_time = 0.10; // in Fist active window (0.08..0.22)
    r.bikes[1].weapon = 3;
    r.bikes[1].s = 50.;
    r.bikes[1].x = 1.5;
    r.bikes[1].attack(-1.);
    r.bikes[1].attack_time = 0.10; // winding up
    r.contacts();
    assert_eq!(r.clashes(), 1);
    assert_ne!(r.bikes[0].events & CLASH, 0);
    assert_eq!(r.bikes[1].attack_side, 0.);
    assert!(r.bikes[1].stun >= 0.65);
    assert!(r.bikes[1].vx >= 6.0);
    assert!(r.bikes[0].stamina > 59.);
    assert!(r.bikes[0].nitro >= 50.);
    assert!(r.freeze >= 0.045);

    // 2. Chain (2) Whip / Disrupt zeroes turbo, cuts nitro, and applies slide wobble.
    r.reset();
    r.bikes[0].weapon = 2;
    r.bikes[0].s = 50.;
    r.bikes[0].x = 0.;
    r.bikes[0].attack(1.);
    r.bikes[0].attack_time = 0.28;
    r.bikes[1].s = 50.;
    r.bikes[1].x = 2.5;
    r.bikes[1].turbo = 1.5;
    r.bikes[1].nitro = 80.;
    r.contacts();
    assert_eq!(r.bikes[1].turbo, 0.);
    assert!((r.bikes[1].nitro - 52.).abs() < 0.1);
    assert!(r.bikes[1].slide >= 0.9);
    assert!(r.freeze >= 0.04);

    // 3. Bat (3) Armor-Break shatters enemy shield and deals 40 dmg with 0.06s hitstop.
    r.reset();
    r.bikes[0].weapon = 3;
    r.bikes[0].s = 50.;
    r.bikes[0].x = 0.;
    r.bikes[0].attack(1.);
    r.bikes[0].attack_time = 0.22;
    r.bikes[1].s = 50.;
    r.bikes[1].x = 2.0;
    r.bikes[1].shield = 2.5;
    r.bikes[1].hp = 100.;
    r.contacts();
    assert_eq!(r.bikes[1].shield, 0.);
    assert_eq!(r.bikes[1].hp, 60.);
    assert!(r.freeze >= 0.06);

    // 4. Nemesis tracking + Kick (1) Wall-Slam KO + doubled KO Bounty.
    r.reset();
    r.configure(5, 1); // straight wide highway, Kick equipped
    r.contest(0, 1, false);
    assert_eq!(r.nemesis(), -1);
    // Rival 2 strikes player twice -> becomes Nemesis.
    r.record_rival_hit_on_player(2);
    assert_eq!(r.nemesis(), -1);
    r.record_rival_hit_on_player(2);
    assert_eq!(r.nemesis(), 2);

    // Position player next to Nemesis near the right guardrail and Kick them into the wall.
    r.bikes[0].s = 100.;
    r.bikes[0].x = r.track.width - 2.6;
    r.bikes[0].speed = 50.;
    r.bikes[0].hp = 40.;
    r.bikes[0].nitro = 20.;
    r.bikes[0].turbo = 0.;
    r.bikes[2].s = 100.;
    r.bikes[2].x = r.track.width - 0.8;
    r.bikes[2].speed = 50.;
    r.bikes[2].hp = 52.; // Survives Kick (26 dmg -> 26 hp), dies to wall-slam (+28 bonus)!
    r.bikes[0].weapon = 1;
    r.bikes[0].attack(1.);
    r.bikes[0].attack_time = 0.16;
    r.contacts();
    assert!(r.bikes[2].hp > 0. && r.bikes[2].hp < 30.);
    assert!(r.bikes[2].vx > 10.);
    assert_eq!(r.bikes[2].last_attacker, 0);
    assert!(r.bikes[2].shove_timer > 0.8);

    // Advance until rival 2 slams the guardrail and triggers Wall-Slam KO Bounty!
    let mut saw_ko_bounty = false;
    for _ in 0..30 {
        r.advance(DT.into(), GAS, 0);
        if r.bikes[0].events & KO_BOUNTY != 0 {
            saw_ko_bounty = true;
            break;
        }
    }
    assert!(saw_ko_bounty, "Kick wall-slam failed to trigger KO_BOUNTY");
    assert_eq!(r.knockdowns(), 1);
    // Nemesis KO awards doubled bounty: +70 N2O (20 -> 90+) and +50 HP (40 -> 90+).
    assert!(r.bikes[0].nitro >= 85., "nitro={}", r.bikes[0].nitro);
    assert!(r.bikes[0].hp >= 85., "hp={}", r.bikes[0].hp);
    assert!(r.bikes[0].turbo >= 0.95);
    assert_eq!(r.nemesis(), -1);
}

#[test]
fn seven_track_mechanical_signatures_behave_distinctly() {
    // Track 2 (Orbital) LAND_BOOST gives 0.75s turbo vs 0.55s on Track 6 (Brooklyn).
    let mut orb = Race::new();
    orb.configure(2, 0);
    orb.bikes[0].height = 0.01;
    orb.bikes[0].air_peak = 0.8;
    orb.bikes[0].speed = 50.;
    let mut orb_landed = false;
    for _ in 0..15 {
        orb.advance(DT.into(), GAS, 0);
        if orb.bikes[0].events & LAND_BOOST != 0 {
            orb_landed = true;
            break;
        }
    }
    assert!(orb_landed);
    assert!(orb.bikes[0].turbo >= 0.74);

    let mut bkn = Race::new();
    bkn.configure(6, 0);
    bkn.bikes[0].height = 0.01;
    bkn.bikes[0].air_peak = 0.8;
    bkn.bikes[0].speed = 50.;
    let mut bkn_landed = false;
    for _ in 0..15 {
        bkn.advance(DT.into(), GAS, 0);
        if bkn.bikes[0].events & LAND_BOOST != 0 {
            bkn_landed = true;
            break;
        }
    }
    assert!(bkn_landed);
    assert!((bkn.bikes[0].turbo - 0.55).abs() < 0.02);

    // Track 4 (Li River) scales consecutive Clean Apex rewards (+16 / +20 / +24 N2O).
    let mut li = Race::new();
    li.configure(4, 0);
    li.contest(0, 1, true);
    let expected = [16., 20., 24.];
    for (idx, gain) in expected.into_iter().enumerate() {
        let s = li.track.bends[idx].s;
        let target = li.turn_speed() / 3.6;
        li.bikes[0].s = s;
        li.bikes[0].speed = target.abs();
        li.bikes[0].x = target.signum() * 2.;
        li.bikes[0].lean = -target.signum() * 0.45;
        li.bikes[0].nitro = 0.;
        li.bikes[0].events = 0;
        li.skills();
        let gate_bonus = if li.bikes[0].events & GATE != 0 { 14. } else { 0. };
        assert_eq!(li.bikes[0].nitro - gate_bonus, gain);
    }

    // Track 5 (The Bund) drafts from up to 26m (24m works on Bund, ignored on Track 0).
    let mut bund = Race::new();
    bund.configure(5, 0);
    bund.bikes[0].s = 100.;
    bund.bikes[0].x = 0.;
    bund.bikes[0].speed = 50.;
    for b in &mut bund.bikes[1..] {
        b.s = 500.;
    }
    bund.bikes[1].s = 124.;
    bund.bikes[1].x = 0.;
    for _ in 0..30 {
        bund.skills();
    }
    assert!(bund.draft() > 0.5, "bund draft={}", bund.draft());

    let mut coast = Race::new();
    coast.configure(0, 0);
    coast.bikes[0].s = 100.;
    coast.bikes[0].x = 0.;
    coast.bikes[0].speed = 50.;
    for b in &mut coast.bikes[1..] {
        b.s = 500.;
    }
    coast.bikes[1].s = 124.;
    coast.bikes[1].x = 0.;
    for _ in 0..30 {
        coast.skills();
    }
    assert_eq!(coast.draft(), 0.);
}

#[test]
fn street_ai_pack_stays_within_180m_of_p2_to_p5() {
    let mut r = Race::new();
    r.configure(0, 0);
    r.contest(0, 2, false);
    let mut max_p2 = 0.0_f32;
    let mut max_p5 = 0.0_f32;
    for i in 0..10000 {
        if r.bikes[0].finish > 0. {
            break;
        }
        let b0 = r.bikes[0];
        let curve = r.track.at(b0.s + 6.)[6];
        let target = (curve * 175.).clamp(-2.5, 2.5);
        r.axes(
            (target - b0.x) * 0.5 - b0.vx * 0.06 + curve * b0.speed * b0.speed * 0.013,
            1.,
            0.,
        );
        let boost = if b0.nitro > 80. { NITRO } else { 0 };
        r.advance(1. / 60., boost, if i == 0 { START_BOOST } else { 0 });
        if i > 360 {
            let mut gaps: [f32; N - 1] = std::array::from_fn(|k| r.bikes[0].s - r.bikes[k + 1].s);
            gaps.sort_by(|a, b| a.total_cmp(b));
            max_p2 = max_p2.max(gaps[0]);
            max_p5 = max_p5.max(gaps[3]);
        }
    }
    assert!(r.bikes[0].finish > 0.);
    assert_eq!(r.position, 1);
    assert!(max_p2 < 180., "Street P2 gap too large: {max_p2}m");
    assert!(max_p5 < 180., "Street P5 gap too large: {max_p5}m");
}
