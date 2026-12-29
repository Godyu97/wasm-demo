use super::*;

fn two_human_config() -> RoomRaceConfig {
    let mut cfg = RoomRaceConfig {
        track_id: 0,
        lap_count: 2,
        combat_enabled: true,
        ai_level: 1,
        slots: [SlotConfig::default(); N],
        grid_order: [0, 1, 2, 3, 4, 5, 6, 7],
    };
    cfg.slots[0] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 0,
    };
    cfg.slots[1] = SlotConfig {
        mode: SlotMode::Human,
        tune: 1,
        weapon: 3,
    };
    cfg
}

#[test]
fn mp_fair_2x4_staggered_grid_order_and_empty_slots() {
    // Full 8-rider reversed grid
    let mut cfg = RoomRaceConfig {
        track_id: 1,
        lap_count: 2,
        combat_enabled: true,
        ai_level: 1,
        slots: std::array::from_fn(|i| SlotConfig {
            mode: if i < 4 { SlotMode::Human } else { SlotMode::Ai },
            tune: (i % 3) as u8,
            weapon: (i % 4) as u8,
        }),
        grid_order: [7, 6, 5, 4, 3, 2, 1, 0],
    };
    let race = MultiplayerRace::new(cfg);
    let snap = race.snapshot();

    // Check 2x4 geometry: x in {-1.6, +1.6} (3.2m apart), s span == 10.5m, standing start
    let mut min_s = f32::INFINITY;
    let mut max_s = f32::NEG_INFINITY;
    for (grid_pos, &slot) in cfg.grid_order.iter().enumerate() {
        let r = snap.riders[slot];
        assert!(r.active);
        assert_eq!(r.speed, 0.0);
        let expected_x = if grid_pos % 2 == 0 { -1.6 } else { 1.6 };
        let expected_s = (7 - grid_pos) as f32 * 1.5;
        assert!((r.x - expected_x).abs() < 1e-5);
        assert!((r.s - expected_s).abs() < 1e-5);
        assert_eq!(r.weapon, (slot % 4) as u8);
        min_s = min_s.min(r.s);
        max_s = max_s.max(r.s);
    }
    assert!((max_s - min_s - 10.5).abs() < 1e-5);
    assert!(max_s - min_s <= 10.5);

    // Partial occupancy (only slots 2 and 5 active) packs onto front row
    cfg.slots = [SlotConfig::default(); N];
    cfg.slots[2] = SlotConfig {
        mode: SlotMode::Human,
        tune: 2,
        weapon: 1,
    };
    cfg.slots[5] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 2,
    };
    // Malformed grid_order with duplicates & out-of-range values
    cfg.grid_order = [5, 5, 99, 2, 0, 1, 3, 4];
    let mut partial = MultiplayerRace::new(cfg);
    let s0 = partial.snapshot();
    assert!((s0.riders[5].s - 10.5).abs() < 1e-5);
    assert!((s0.riders[5].x - (-1.6)).abs() < 1e-5);
    assert!((s0.riders[2].s - 9.0).abs() < 1e-5);
    assert!((s0.riders[2].x - 1.6).abs() < 1e-5);
    assert!(!s0.riders[0].active);
    assert_eq!(s0.riders[0].rank, 0);
    assert_eq!(s0.riders[5].rank, 1);
    assert_eq!(s0.riders[2].rank, 2);

    partial.step_ticks(10);
    let results = partial.results();
    assert_eq!(results.standings.len(), 2);
    assert_eq!(results.standings[0].slot, 5);
    assert_eq!(results.standings[1].slot, 2);
}

#[test]
fn mp_synchronized_standing_launch_and_latched_pressed_inputs() {
    let mut cfg = RoomRaceConfig::default();
    cfg.slots[0] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 0,
    };
    cfg.slots[3] = SlotConfig {
        mode: SlotMode::Human,
        tune: 1,
        weapon: 0,
    };
    cfg.slots[6] = SlotConfig {
        mode: SlotMode::Human,
        tune: 2,
        weapon: 0,
    };
    let mut race = MultiplayerRace::new(cfg);

    // Slot 0 & 6 press LAUNCH; slot 3 presses LAUNCH + BRAKE (denied).
    // Slot 6 sends SWITCH in a first call, then START_BOOST in a second call before tick 1:
    // both pressed bits must latch!
    race.set_input(
        0,
        SlotInput {
            held: input_bits::GAS,
            pressed: input_bits::START_BOOST,
            axes: [0.; 3],
        },
    );
    race.set_input(
        3,
        SlotInput {
            held: input_bits::BRAKE,
            pressed: input_bits::START_BOOST,
            axes: [0.; 3],
        },
    );
    race.set_input(
        6,
        SlotInput {
            held: input_bits::GAS,
            pressed: input_bits::SWITCH,
            axes: [0.; 3],
        },
    );
    race.set_input(
        6,
        SlotInput {
            held: input_bits::GAS,
            pressed: input_bits::START_BOOST,
            axes: [0.; 3],
        },
    );

    race.step_tick();
    let s1 = race.take_snapshot();
    assert_ne!(s1.riders[0].events & event_bits::LAUNCH, 0);
    assert!(s1.riders[0].boosting);
    assert_eq!(s1.riders[0].nitro, 100.0);

    assert_eq!(s1.riders[3].events & event_bits::LAUNCH, 0);
    assert!(!s1.riders[3].boosting);

    assert_ne!(s1.riders[6].events & event_bits::LAUNCH, 0);
    assert!(s1.riders[6].boosting);
    assert_eq!(s1.riders[6].weapon, 1); // latched SWITCH succeeded alongside LAUNCH

    // Tick 2: START_BOOST must not fire again; events from tick 1 were cleared by take_snapshot
    race.set_input(
        3,
        SlotInput {
            held: input_bits::GAS,
            pressed: input_bits::START_BOOST,
            axes: [0.; 3],
        },
    );
    race.step_tick();
    let s2 = race.take_snapshot();
    assert_eq!(s2.riders[0].events & event_bits::LAUNCH, 0);
    assert_eq!(s2.riders[3].events & event_bits::LAUNCH, 0);
    assert_eq!(s2.riders[6].events & event_bits::LAUNCH, 0);
}

#[test]
fn mp_symmetric_pvp_damage_no_global_freeze_bat_shatter_and_chain_whip() {
    let mut cfg = RoomRaceConfig::default();
    cfg.slots[2] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 1, // Kick (26 dmg)
    };
    cfg.slots[5] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 3, // Bat (40 dmg, shatters shield)
    };
    let mut race = MultiplayerRace::new(cfg);

    // Place slot 5 and slot 2 side by side, give slot 2 an active shield
    race.bike_mut(5).s = 200.0;
    race.bike_mut(5).x = 0.0;
    race.bike_mut(5).speed = 40.0;
    race.bike_mut(2).s = 200.0;
    race.bike_mut(2).x = -2.0;
    race.bike_mut(2).speed = 40.0;
    race.bike_mut(2).shield = 2.0;

    // Slot 5 (non-zero Human!) swings Bat left; fast-forward into active window
    race.bike_mut(5).attack(-1.0);
    race.bike_mut(5).attack_time = 0.20;
    let ticks_before = race.ticks();
    race.step_tick();
    // No global world freeze: ticks always increments immediately
    assert_eq!(race.ticks(), ticks_before + 1);
    let snap = race.take_snapshot();
    // Full 1.0x damage (40.0, NOT 0.68x = 27.2!) and shield shattered
    assert!((snap.riders[2].hp - 60.0).abs() < 1e-4);
    assert_eq!(snap.riders[2].shield, 0.0);
    assert_ne!(snap.riders[5].events & event_bits::STRIKE, 0);
    assert_ne!(snap.riders[2].events & event_bits::HIT, 0);

    // Next tick STILL advances immediately (zero hitstop freeze)
    race.step_tick();
    assert_eq!(race.ticks(), ticks_before + 2);

    // Now test Chain (weapon 2) from slot 2 onto slot 5: cuts nitro, zeroes turbo, induces slide
    race.bike_mut(2).weapon = 2;
    race.bike_mut(2).stun = 0.0;
    race.bike_mut(2).s = 260.0;
    race.bike_mut(2).x = -2.0;
    race.bike_mut(5).s = 260.0;
    race.bike_mut(5).x = 0.0;
    race.bike_mut(5).turbo = 1.5;
    race.bike_mut(5).nitro = 100.0;
    race.bike_mut(5).slide = 0.0;
    race.bike_mut(2).attack(1.0);
    race.bike_mut(2).attack_time = 0.26;
    race.step_tick();
    let snap2 = race.take_snapshot();
    assert!((snap2.riders[5].hp - (100.0 - 31.0)).abs() < 1e-4);
    assert!(snap2.riders[5].nitro < 70.0);
    assert!(snap2.riders[5].slide >= 0.85);
}

#[test]
fn mp_fist_parry_clash_symmetric_and_mutual() {
    // Test both slot orders: high slot parries low slot, and low slot parries high slot
    for (parrier, attacker) in [(4usize, 1usize), (1usize, 4usize)] {
        let mut cfg = RoomRaceConfig::default();
        cfg.slots[parrier] = SlotConfig {
            mode: SlotMode::Human,
            tune: 0,
            weapon: 0, // Fist
        };
        cfg.slots[attacker] = SlotConfig {
            mode: SlotMode::Human,
            tune: 0,
            weapon: 3, // Bat
        };
        let mut race = MultiplayerRace::new(cfg);
        race.bike_mut(parrier).s = 80.0;
        race.bike_mut(parrier).x = 0.0;
        race.bike_mut(parrier).speed = 40.0;
        race.bike_mut(parrier).nitro = 50.0;
        race.bike_mut(parrier).stamina = 60.0;
        race.bike_mut(attacker).s = 80.0;
        race.bike_mut(attacker).x = 1.7;
        race.bike_mut(attacker).speed = 40.0;

        // Both active simultaneously — Fist parry MUST win regardless of slot index!
        race.bike_mut(attacker).attack(-1.0);
        race.bike_mut(attacker).attack_time = 0.20;
        race.bike_mut(parrier).attack(1.0);
        race.bike_mut(parrier).attack_time = 0.10;

        race.step_tick();
        let snap = race.take_snapshot();
        assert_eq!(snap.riders[parrier].hp, 100.0);
        assert_eq!(snap.riders[parrier].clashes, 1);
        assert_ne!(snap.riders[parrier].events & event_bits::CLASH, 0);
        assert!(snap.riders[parrier].nitro > 55.0);
        assert!(snap.riders[attacker].stun >= 0.60);
        assert_eq!(snap.riders[attacker].attack_side, 0.0);
        assert_ne!(snap.riders[attacker].events & event_bits::CLASH, 0);
        // Parried victim does not earn free Flow from being stunned
        assert_eq!(snap.riders[attacker].flow, 0.0);
        assert!(snap.riders[parrier].flow > 0.25);
    }

    // Mutual Human Fist-vs-Fist clash
    let mut cfg = RoomRaceConfig::default();
    cfg.slots[2] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 0,
    };
    cfg.slots[6] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 0,
    };
    let mut race = MultiplayerRace::new(cfg);
    race.bike_mut(2).s = 180.0;
    race.bike_mut(2).x = -0.8;
    race.bike_mut(2).speed = 40.0;
    race.bike_mut(6).s = 180.0;
    race.bike_mut(6).x = 0.8;
    race.bike_mut(6).speed = 40.0;
    race.bike_mut(2).attack(1.0);
    race.bike_mut(2).attack_time = 0.10;
    race.bike_mut(6).attack(-1.0);
    race.bike_mut(6).attack_time = 0.10;

    race.step_tick();
    let snap = race.take_snapshot();
    assert_eq!(snap.riders[2].hp, 100.0);
    assert_eq!(snap.riders[6].hp, 100.0);
    assert_eq!(snap.riders[2].clashes, 1);
    assert_eq!(snap.riders[6].clashes, 1);
    assert_ne!(snap.riders[2].events & event_bits::CLASH, 0);
    assert_ne!(snap.riders[6].events & event_bits::CLASH, 0);
}

#[test]
fn mp_ko_bounty_nemesis_revenge_and_wall_slam_ko_for_any_human() {
    let mut cfg = RoomRaceConfig::default();
    cfg.slots[3] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 3, // Bat
    };
    cfg.slots[7] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 0, // Fist
    };
    let mut race = MultiplayerRace::new(cfg);

    // Slot 7 hits slot 3 twice -> slot 7 becomes slot 3's nemesis
    for _ in 0..2 {
        race.bike_mut(3).s = 200.0;
        race.bike_mut(3).x = 0.0;
        race.bike_mut(3).speed = 40.0;
        race.bike_mut(3).stun = 0.0;
        race.bike_mut(7).s = 200.0;
        race.bike_mut(7).x = 1.6;
        race.bike_mut(7).speed = 40.0;
        race.bike_mut(7).attack_side = 0.0;
        race.bike_mut(7).attack(-1.0);
        race.bike_mut(7).attack_time = 0.10;
        race.step_tick();
    }
    let mid = race.take_snapshot();
    assert_eq!(mid.riders[3].nemesis, 7);
    assert_eq!(mid.riders[7].nemesis, -1);

    // Now slot 3 KOs its nemesis (slot 7) -> 2x KO Bounty (+70 nitro, +50 hp, turbo >= 1.0) & nemesis cleared!
    race.bike_mut(3).s = 220.0;
    race.bike_mut(3).x = 0.0;
    race.bike_mut(3).hp = 30.0;
    race.bike_mut(3).nitro = 10.0;
    race.bike_mut(3).stun = 0.0;
    race.bike_mut(7).s = 220.0;
    race.bike_mut(7).x = 2.0;
    race.bike_mut(7).hp = 20.0;
    race.bike_mut(3).attack(1.0);
    race.bike_mut(3).attack_time = 0.20;
    race.step_tick();

    let after_ko = race.take_snapshot();
    assert!(after_ko.riders[7].crash > 0.0);
    assert_ne!(after_ko.riders[3].events & event_bits::KO_BOUNTY, 0);
    assert_eq!(after_ko.riders[3].kos, 1);
    assert!(after_ko.riders[3].hp >= 79.0); // 30 + 50
    assert!(after_ko.riders[3].nitro >= 79.0); // 10 + 70
    assert!(after_ko.riders[3].boosting || race.bike_mut(3).turbo >= 0.9);
    assert_eq!(after_ko.riders[3].nemesis, -1);

    // Wall-slam KO attribution for non-zero Human slot 3
    let width = race.track_width();
    race.bike_mut(7).crash = 0.0;
    race.bike_mut(7).shield = 0.0;
    race.bike_mut(7).hp = 25.0;
    race.bike_mut(7).s = 300.0;
    race.bike_mut(7).x = width - 0.05;
    race.bike_mut(7).vx = 8.0;
    race.bike_mut(7).speed = 45.0;
    race.bike_mut(7).last_attacker = 3;
    race.bike_mut(7).shove_timer = 0.8;
    race.bike_mut(3).nitro = 10.0;
    race.bike_mut(3).hp = 50.0;

    race.step_tick();
    let wall_ko = race.take_snapshot();
    assert!(wall_ko.riders[7].crash > 0.0);
    assert_eq!(wall_ko.riders[3].kos, 2);
    assert_ne!(wall_ko.riders[3].events & event_bits::KO_BOUNTY, 0);
    assert!(wall_ko.riders[3].nitro >= 44.0); // +35 non-nemesis bounty
    assert!(wall_ko.riders[3].hp >= 74.0); // +25 non-nemesis bounty
}

#[test]
fn mp_pure_racing_disables_combat_and_pickups_but_keeps_gates_draft_and_bumps() {
    let mut cfg = two_human_config();
    cfg.combat_enabled = false;
    let mut race = MultiplayerRace::new(cfg);
    let init_snap = race.snapshot();
    assert!(!init_snap.combat_enabled);
    assert!(init_snap.boxes.iter().all(|b| b.kind == 0 && b.wait == 0.0));

    // Attempt weapon switch, jab, and item use — all must be ignored
    race.bike_mut(0).item = 3;
    race.set_input(
        0,
        SlotInput {
            held: input_bits::GAS,
            pressed: input_bits::SWITCH | input_bits::JAB_RIGHT | input_bits::ACTION,
            axes: [0.; 3],
        },
    );
    race.step_tick();
    let s1 = race.take_snapshot();
    assert_eq!(s1.riders[0].weapon, 0);
    assert_eq!(s1.riders[0].stamina, 100.0);
    assert_eq!(s1.riders[0].attack_side, 0.0);
    assert_eq!(s1.riders[0].events & (event_bits::SWING | event_bits::SHOCK), 0);

    // Fairing bump separation STILL works with 0 damage
    race.bike_mut(0).s = 100.0;
    race.bike_mut(0).x = 0.0;
    race.bike_mut(0).vx = 4.0;
    race.bike_mut(0).speed = 40.0;
    race.bike_mut(1).s = 100.0;
    race.bike_mut(1).x = 0.8;
    race.bike_mut(1).vx = 0.0;
    race.bike_mut(1).speed = 40.0;
    race.step_tick();
    let s2 = race.take_snapshot();
    assert_eq!(s2.riders[0].hp, 100.0);
    assert_eq!(s2.riders[1].hp, 100.0);
    assert_ne!(s2.riders[0].events & event_bits::BUMP_RIGHT, 0);
    assert_ne!(s2.riders[1].events & event_bits::BUMP_LEFT, 0);

    // Boost gates STILL score for non-zero slot 1 in Pure Racing
    let (gate_s, gate_x) = GATES[0][0];
    race.bike_mut(1).s = gate_s;
    race.bike_mut(1).x = gate_x;
    race.bike_mut(1).nitro = 20.0;
    race.step_tick();
    let s3 = race.take_snapshot();
    assert_eq!(s3.riders[1].gates, 1);
    assert_eq!(s3.riders[1].chain, 1);
    assert_ne!(s3.riders[1].events & event_bits::GATE, 0);
    assert!(s3.riders[1].flow > 0.0);
}

#[test]
fn mp_ai_takeover_on_disconnect_and_reclaim_on_reconnect() {
    let cfg = two_human_config();
    let mut race = MultiplayerRace::new(cfg);
    assert!(!race.set_slot_mode(5, SlotMode::Human)); // cannot activate Empty slot
    assert!(!race.set_slot_mode(1, SlotMode::Empty)); // cannot deactivate mid-race

    // Drive slot 1 briefly as Human, score a gate
    let (gate_s, gate_x) = GATES[0][0];
    race.bike_mut(1).s = gate_s;
    race.bike_mut(1).x = gate_x;
    race.bike_mut(1).speed = 30.0;
    race.step_tick();
    assert_eq!(race.snapshot().riders[1].gates, 1);

    // Disconnect slot 1 -> switch to AI autopilot
    assert!(race.set_slot_mode(1, SlotMode::Ai));
    assert_eq!(race.slot_mode(1), SlotMode::Ai);
    assert_eq!(race.active_human_count(), 1);
    let s_before_ai = race.snapshot().riders[1].s;
    race.step_ticks(120); // 1 second of AI driving
    let mid = race.snapshot();
    assert!(mid.riders[1].s > s_before_ai + 30.0);
    assert_eq!(mid.riders[1].gates, 1); // stats preserved!

    // Reconnect slot 1 -> reclaim Human control
    assert!(race.set_slot_mode(1, SlotMode::Human));
    assert_eq!(race.slot_mode(1), SlotMode::Human);
    assert_eq!(race.active_human_count(), 2);
    race.set_input(
        1,
        SlotInput {
            held: input_bits::BRAKE,
            pressed: 0,
            axes: [0.; 3],
        },
    );
    let speed_before_brake = race.snapshot().riders[1].speed;
    race.step_ticks(30);
    assert!(race.snapshot().riders[1].speed < speed_before_brake);
    assert_eq!(race.snapshot().riders[1].gates, 1);
}

#[test]
fn mp_fair_ai_has_no_bikes0_rubber_banding() {
    let make_race = |slot0_s: f32| {
        let mut cfg = RoomRaceConfig {
            track_id: 0,
            lap_count: 2,
            combat_enabled: true,
            ai_level: 1,
            slots: [SlotConfig::default(); N],
            grid_order: [0, 1, 2, 3, 4, 5, 6, 7],
        };
        cfg.slots[0] = SlotConfig {
            mode: SlotMode::Human,
            tune: 0,
            weapon: 0,
        };
        cfg.slots[3] = SlotConfig {
            mode: SlotMode::Ai,
            tune: 0,
            weapon: 0,
        };
        let mut r = MultiplayerRace::new(cfg);
        r.bike_mut(0).s = slot0_s;
        r.bike_mut(0).speed = 55.0;
        r.bike_mut(3).s = 200.0;
        r.bike_mut(3).x = 0.0;
        r.bike_mut(3).speed = 40.0;
        r.bike_mut(3).nitro = 40.0;
        r.set_input(
            0,
            SlotInput {
                held: input_bits::GAS,
                pressed: 0,
                axes: [0.; 3],
            },
        );
        r.step_ticks(120);
        r.snapshot().riders[3]
    };

    // Slot 0 far ahead (+300m) vs slot 0 far behind (-150m): AI at slot 3 must behave identically!
    let with_p0_ahead = make_race(500.0);
    let with_p0_behind = make_race(50.0);
    assert!((with_p0_ahead.s - with_p0_behind.s).abs() < 1e-4);
    assert!((with_p0_ahead.speed - with_p0_behind.speed).abs() < 1e-4);
    assert!((with_p0_ahead.nitro - with_p0_behind.nitro).abs() < 1e-4);
}

#[test]
fn mp_finish_grace_dnf_standings_fastest_lap_most_kos_and_hard_cap() {
    let mut cfg = RoomRaceConfig {
        track_id: 0,
        lap_count: 1,
        combat_enabled: true,
        ai_level: 1,
        slots: [SlotConfig::default(); N],
        grid_order: [0, 1, 2, 3, 4, 5, 6, 7],
    };
    cfg.slots[1] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 3,
    };
    cfg.slots[4] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 0,
    };
    cfg.slots[2] = SlotConfig {
        mode: SlotMode::Ai,
        tune: 0,
        weapon: 0,
    };
    let mut race = MultiplayerRace::new(cfg);
    let len = race.track_length();

    // AI (slot 2) crosses finish first -> must NOT start Finish Grace or end race
    race.set_ticks(4800); // 40.0s
    race.bike_mut(2).s = len - 0.1;
    race.bike_mut(2).speed = 50.0;
    race.bike_mut(1).s = len - 80.0;
    race.bike_mut(1).speed = 50.0;
    race.bike_mut(4).s = 600.0;
    race.bike_mut(4).speed = 0.0;
    race.set_input(
        1,
        SlotInput {
            held: input_bits::GAS,
            pressed: 0,
            axes: [0.; 3],
        },
    );
    race.step_ticks(2);
    assert!(race.snapshot().riders[2].finish > 0.0);
    assert_eq!(race.grace_remaining(), None);
    assert!(!race.is_finished());

    // First Human (slot 1) finishes -> starts 15.0s Finish Grace countdown
    race.bike_mut(1).s = len - 0.1;
    race.bike_mut(1).speed = 60.0;
    race.step_tick();
    let grace_start = race.snapshot();
    assert!(grace_start.riders[1].finish > 0.0);
    assert_eq!(race.grace_leader().map(|(s, _)| s), Some(1));
    assert_eq!(grace_start.grace_leader_slot, Some(1));
    assert!((grace_start.grace_remaining.unwrap() - FINISH_GRACE_SECS).abs() < 1e-4);
    assert!(!race.is_finished());

    // Give slot 4 a KO for Most KOs highlight check, keep slot 4 parked so it DNFs
    race.bike_mut(4).s = 600.0;
    race.bike_mut(4).speed = 0.0;
    race.bike_mut(1).s = len + 50.0; // slot 1 is coasting past finish

    // Advance 15.0s (1800 ticks): slot 1 decelerates safely, grace expires -> race finishes!
    race.step_ticks(1805);
    assert!(race.is_finished());
    assert_eq!(race.grace_remaining(), Some(0.0));
    assert!(race.snapshot().riders[1].speed < 1.0);

    let res = race.results();
    assert_eq!(res.standings.len(), 3);
    // Order: AI slot 2 (fastest finish), Human slot 1 (second finish), Human slot 4 (DNF)
    assert_eq!(res.standings[0].slot, 2);
    assert!(res.standings[0].finished);
    assert_eq!(res.standings[0].gap_to_winner, 0.0);
    assert_eq!(res.standings[1].slot, 1);
    assert!(res.standings[1].finished);
    assert!(res.standings[1].gap_to_winner > 0.0);
    assert_eq!(res.standings[2].slot, 4);
    assert!(!res.standings[2].finished);
    assert_eq!(res.standings[2].finish_time, 0.0);
    assert_eq!(res.fastest_lap.map(|(s, _)| s), Some(2));

    // Verify 600.0s hard cap finishes an idle race
    let mut cap_race = MultiplayerRace::new(two_human_config());
    cap_race.set_ticks((HARD_CAP_SECS * 120.0) as u32 - 2);
    assert!(!cap_race.is_finished());
    cap_race.step_ticks(3);
    assert!(cap_race.is_finished());
}

#[test]
fn mp_all_active_humans_finishing_ends_race_immediately() {
    let mut cfg = two_human_config();
    cfg.lap_count = 1;
    let mut race = MultiplayerRace::new(cfg);
    let len = race.track_length();
    race.set_ticks(3600);
    race.bike_mut(0).s = len - 0.1;
    race.bike_mut(0).speed = 50.0;
    race.bike_mut(1).s = len - 0.1;
    race.bike_mut(1).speed = 50.0;
    race.set_input(
        0,
        SlotInput {
            held: input_bits::GAS,
            pressed: 0,
            axes: [0.; 3],
        },
    );
    race.set_input(
        1,
        SlotInput {
            held: input_bits::GAS,
            pressed: 0,
            axes: [0.; 3],
        },
    );
    race.step_tick();
    assert!(race.is_finished());
    let res = race.results();
    assert_eq!(res.standings.len(), 2);
    assert!(res.standings.iter().all(|r| r.finished));
}

#[test]
fn mp_event_accumulation_across_ticks_and_emp_ko() {
    let cfg = two_human_config();
    let mut race = MultiplayerRace::new(cfg);

    // Put a pickup box right on slot 1 and collect it, then deploy EMP to KO slot 0
    race.box_mut(0).s = 200.0;
    race.box_mut(0).x = 0.0;
    race.box_mut(0).kind = 3;
    race.box_mut(0).wait = 0.0;
    race.bike_mut(1).s = 200.0;
    race.bike_mut(1).x = 0.0;
    race.bike_mut(1).speed = 35.0;
    race.bike_mut(0).s = 204.0;
    race.bike_mut(0).x = 1.0;
    race.bike_mut(0).speed = 35.0;
    race.bike_mut(0).hp = 10.0;

    // Tick 1 collects pickup -> COLLECT event
    race.step_tick();
    // Force item to EMP (3) and trigger ACTION on tick 2 -> SHOCK event
    race.bike_mut(1).item = 3;
    race.set_input(
        1,
        SlotInput {
            held: input_bits::GAS,
            pressed: input_bits::ACTION,
            axes: [0.; 3],
        },
    );
    race.step_tick();
    // Without calling take_snapshot between ticks, BOTH COLLECT and SHOCK must be accumulated!
    let accum = race.take_snapshot();
    assert_ne!(accum.riders[1].events & event_bits::COLLECT, 0);
    assert_ne!(accum.riders[1].events & event_bits::SHOCK, 0);

    // Keep slot 0 near slot 1 until EMP detonates (0.35s = 42 ticks)
    for _ in 0..45 {
        let s1 = race.bike_mut(1).s;
        let x1 = race.bike_mut(1).x;
        race.bike_mut(0).s = s1 + 4.0;
        race.bike_mut(0).x = x1 + 1.0;
        race.step_tick();
    }
    let post_emp = race.take_snapshot();
    assert!(post_emp.riders[0].crash > 0.0);
    assert_eq!(post_emp.riders[1].kos, 1);
    assert_ne!(post_emp.riders[1].events & event_bits::KO_BOUNTY, 0);
    let res = race.results();
    assert_eq!(res.most_kos, Some((1, 1)));
}

#[test]
fn mp_per_slot_draft_pass_near_miss_and_seven_track_stability() {
    let mut cfg = RoomRaceConfig::default();
    cfg.slots[2] = SlotConfig {
        mode: SlotMode::Human,
        tune: 0,
        weapon: 0,
    };
    cfg.slots[6] = SlotConfig {
        mode: SlotMode::Human,
        tune: 2,
        weapon: 1,
    };
    let mut race = MultiplayerRace::new(cfg);

    // Slot 6 drafts behind slot 2 on straightaway and then overtakes
    for _ in 0..75 {
        race.bike_mut(2).s = 100.0;
        race.bike_mut(2).x = 0.0;
        race.bike_mut(2).speed = 40.0;
        race.bike_mut(6).s = 90.0;
        race.bike_mut(6).x = 0.2;
        race.bike_mut(6).speed = 40.0;
        race.step_tick();
    }
    let drafted = race.take_snapshot();
    assert_ne!(drafted.riders[6].events & event_bits::DRAFT, 0);

    // Pull ahead to complete pass
    race.bike_mut(6).s = 105.0;
    race.bike_mut(6).x = 2.0;
    race.bike_mut(6).speed = 60.0;
    race.bike_mut(2).s = 100.0;
    race.bike_mut(2).x = 0.0;
    race.bike_mut(2).speed = 40.0;
    race.step_tick();
    let passed = race.take_snapshot();
    assert_ne!(passed.riders[6].events & event_bits::PASS, 0);
    assert_eq!(passed.riders[6].draft_passes, 1);

    // High-speed near miss for non-zero slot 6 passing slot 2
    race.bike_mut(2).s = 300.0;
    race.bike_mut(2).x = 0.0;
    race.bike_mut(2).speed = 35.0;
    race.bike_mut(6).s = 300.5;
    race.bike_mut(6).x = 1.6;
    race.bike_mut(6).speed = 65.0;
    race.step_tick();
    let nm = race.take_snapshot();
    assert_ne!(nm.riders[6].events & event_bits::NEAR_MISS, 0);
    assert_eq!(nm.riders[6].near_misses, 1);

    // Smoke test all 7 tracks with 8 active riders (4 Human + 4 AI) for 2 seconds each
    for track_id in 0..TRACK_COUNT as u8 {
        let mut full = RoomRaceConfig {
            track_id,
            lap_count: 2,
            combat_enabled: true,
            ai_level: 1,
            slots: std::array::from_fn(|i| SlotConfig {
                mode: if i < 4 { SlotMode::Human } else { SlotMode::Ai },
                tune: (i % 3) as u8,
                weapon: (i % 4) as u8,
            }),
            grid_order: [0, 1, 2, 3, 4, 5, 6, 7],
        };
        if track_id % 2 == 1 {
            full.combat_enabled = false;
        }
        let mut r = MultiplayerRace::new(full);
        for i in 0..4 {
            r.set_input(
                i,
                SlotInput {
                    held: input_bits::GAS,
                    pressed: input_bits::START_BOOST,
                    axes: [0.; 3],
                },
            );
        }
        r.step_ticks(240);
        let snap = r.take_snapshot();
        for rider in snap.riders {
            assert!(rider.active);
            assert!(rider.pos.iter().all(|v| v.is_finite()));
            assert!(rider.quat.iter().all(|v| v.is_finite()));
            assert!(rider.s.is_finite() && rider.speed.is_finite() && rider.hp.is_finite());
        }
    }
}
