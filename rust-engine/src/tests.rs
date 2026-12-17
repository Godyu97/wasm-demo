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
    for id in 0..3 {
        let mut r = Race::new();
        r.configure(id, 3);
        assert_eq!(r.track_count(), 1536);
        assert!((r.track.length - [2567.66, 3200., 3800.][id as usize]).abs() < 0.1);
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
