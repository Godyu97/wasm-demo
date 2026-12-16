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
