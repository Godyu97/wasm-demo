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
    assert_eq!(a.bikes[1].hp, 63.);
    assert!(a.bikes[1].vx < 0.);
    a.contacts();
    assert_eq!(a.bikes[1].hp, 63.);
    a.advance(0.039, GAS, 0);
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
        assert_eq!(landed, id == 2);
        assert!(r.laps.iter().all(|t| *t > 0.));
        assert!((r.laps.iter().sum::<f32>() - r.bikes[0].finish).abs() < 0.001);
        assert!(r.top_speed() > 36.);
        r.reset();
        assert_eq!(r.bikes[0].weapon, 3);
        r.bikes[0].item = 3;
        r.bikes[1].hp = 10.;
        r.deploy(0);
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
            assert!(r.bikes[0].nitro >= 12.);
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
