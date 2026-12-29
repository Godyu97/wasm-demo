use crate::{
    ACTION, BRAKE, DT, GAS, JAB_LEFT, JAB_RIGHT, LAPS, LEFT, N, NITRO, RIGHT, START_BOOST, SWITCH,
    ai,
    challenge::{Challenge, GATES},
    combat::*,
    items::{BOXES, Pickup, Slick, pick_item, spawn_boxes},
    physics::{Bike, Input},
    track::Track,
};

pub const MAX_LAPS: usize = LAPS;
pub const TRACK_COUNT: usize = GATES.len();
pub const FINISH_GRACE_SECS: f32 = 15.0;
pub const HARD_CAP_SECS: f32 = 600.0;

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub enum SlotMode {
    #[default]
    Empty,
    Human,
    Ai,
}

#[derive(Clone, Copy, Debug, Default, PartialEq, Eq)]
pub struct SlotConfig {
    pub mode: SlotMode,
    /// Vehicle tune: 0 = Street, 1 = Grip, 2 = Sprint.
    pub tune: u8,
    /// Starting melee weapon: 0 = Fist, 1 = Kick, 2 = Chain, 3 = Bat.
    pub weapon: u8,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct RoomRaceConfig {
    /// Track index `0..=6`.
    pub track_id: u8,
    /// Number of laps `1..=3`.
    pub lap_count: usize,
    /// `true` = Standard Combat Racing (melee + pickups + oil + EMP).
    /// `false` = Pure Racing (no melee, no weapon switching, no pickups/oil/EMP;
    /// boost gates, slipstream draft, apexes, drift boost, near misses, and non-damaging
    /// fairing bumps remain enabled).
    pub combat_enabled: bool,
    /// AI difficulty `0..=2` (Street, Pro, Elite).
    pub ai_level: u8,
    /// Per-slot configuration for all 8 slots.
    pub slots: [SlotConfig; N],
    /// Front-to-back starting grid order (permutation of slot indices `0..N`).
    /// Active slots are packed onto the frontmost 2x4 staggered grid positions in this order.
    pub grid_order: [usize; N],
}

impl Default for RoomRaceConfig {
    fn default() -> Self {
        Self {
            track_id: 0,
            lap_count: 2,
            combat_enabled: true,
            ai_level: 1,
            slots: [SlotConfig::default(); N],
            grid_order: [0, 1, 2, 3, 4, 5, 6, 7],
        }
    }
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct SlotInput {
    /// Bitmask of currently held control bits (`input_bits::*`).
    pub held: u32,
    /// Bitmask of rising-edge pressed control bits; latched until consumed by the next physics tick.
    pub pressed: u32,
    /// Analog axes `[steer (-1..=1), gas (0..=1), brake (0..=1)]`.
    pub axes: [f32; 3],
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct PickupSnapshot {
    pub s: f32,
    pub x: f32,
    pub kind: u8,
    pub wait: f32,
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct SlickSnapshot {
    pub s: f32,
    pub x: f32,
    pub life: f32,
}

#[derive(Clone, Copy, Debug, Default, PartialEq)]
pub struct RiderSnapshot {
    pub slot: usize,
    pub mode: SlotMode,
    pub active: bool,
    pub pos: [f32; 3],
    pub quat: [f32; 4],
    pub lean: f32,
    pub pitch: f32,
    pub yaw: f32,
    pub height: f32,
    pub speed: f32,
    pub s: f32,
    pub x: f32,
    pub vx: f32,
    pub slip: f32,
    pub steer: f32,
    pub gear: u8,
    pub drifting: bool,
    pub hp: f32,
    pub stamina: f32,
    pub nitro: f32,
    pub boosting: bool,
    pub weapon: u8,
    pub attack_side: f32,
    pub attack_phase: f32,
    pub item: u8,
    pub cooldown: f32,
    pub crash: f32,
    pub stun: f32,
    /// Accumulated event bitmask (`event_bits::*`) since the last `take_snapshot` / `clear_pending_events`.
    pub events: u32,
    pub hit: f32,
    pub shield: f32,
    pub slide: f32,
    pub lap: u8,
    pub finish: f32,
    /// Live standing rank (`1..=active_count`, or `0` for `Empty` slots).
    pub rank: u8,
    pub flow: f32,
    pub flow_tier: u8,
    pub draft: f32,
    pub drift_charge: f32,
    pub chain: u32,
    pub gates: u32,
    pub drift_boosts: u32,
    pub near_misses: u32,
    pub draft_passes: u32,
    pub kos: u32,
    pub clashes: u32,
    /// Slot index (`0..7`) of this rider's nemesis (struck this rider >=2 times), or `-1` if none.
    pub nemesis: i8,
    /// Signed upcoming corner cue speed in km/h (+ right, - left, 0 none).
    pub turn_speed_kmh: f32,
    /// Distance in metres to the upcoming corner apex (0 if none).
    pub turn_distance: f32,
    pub brake_now: bool,
}

#[derive(Clone, Debug, PartialEq)]
pub struct MultiplayerSnapshot {
    pub tick: u32,
    pub race_time: f32,
    pub track_id: u8,
    pub track_length: f32,
    pub track_width: f32,
    pub lap_count: u8,
    pub combat_enabled: bool,
    pub grace_remaining: Option<f32>,
    pub grace_leader_slot: Option<usize>,
    pub finished: bool,
    pub riders: [RiderSnapshot; N],
    pub boxes: [PickupSnapshot; BOXES],
    pub oil: [SlickSnapshot; N],
}

#[derive(Clone, Copy, Debug, PartialEq)]
pub struct RiderSummary {
    pub slot: usize,
    pub mode: SlotMode,
    pub rank: u8,
    pub finished: bool,
    pub finish_time: f32,
    pub gap_to_winner: f32,
    pub distance: f32,
    pub laps_completed: u8,
    pub lap_times: [f32; MAX_LAPS],
    pub best_lap: f32,
    pub top_speed_mps: f32,
    pub top_speed_kmh: f32,
    pub kos: u32,
    pub clashes: u32,
    pub gates: u32,
    pub longest_chain: u32,
    pub clean_turns: u32,
    pub total_turns: u32,
    pub draft_passes: u32,
    pub drift_boosts: u32,
    pub near_misses: u32,
}

#[derive(Clone, Debug, PartialEq)]
pub struct RaceResults {
    pub race_time: f32,
    pub track_id: u8,
    pub lap_count: usize,
    pub standings: Vec<RiderSummary>,
    pub fastest_lap: Option<(usize, f32)>,
    pub most_kos: Option<(usize, u32)>,
}

pub struct MultiplayerRace {
    track: Track,
    lap_count: usize,
    combat_enabled: bool,
    ai_level: u8,
    had_humans: bool,
    slot_modes: [SlotMode; N],
    inputs: [SlotInput; N],
    challenges: [Challenge; N],
    laps: [[f32; MAX_LAPS]; N],
    peak: [f32; N],
    kos: [u32; N],
    clashes: [u32; N],
    hits_by: [[u8; N]; N],
    nemesis: [Option<usize>; N],
    bikes: [Bike; N],
    boxes: [Pickup; BOXES],
    oil: [Slick; N],
    ticks: u32,
    touching: [u8; N],
    pending_events: [u32; N],
    grace_remaining: Option<f32>,
    grace_leader: Option<(usize, f32)>,
    finished: bool,
}

impl MultiplayerRace {
    pub fn new(config: RoomRaceConfig) -> Self {
        let track_id = config.track_id.min(TRACK_COUNT as u8 - 1);
        let track = Track::new(track_id);
        let lap_count = config.lap_count.clamp(1, MAX_LAPS);
        let ai_level = config.ai_level.min(2);
        let slot_modes: [SlotMode; N] = std::array::from_fn(|i| config.slots[i].mode);
        let had_humans = slot_modes.contains(&SlotMode::Human);

        // Pack active slots onto the 2x4 staggered starting grid in `grid_order`.
        let mut placed = [false; N];
        let mut grid_pos = 0usize;
        let mut bikes = [Bike::empty(); N];
        for &slot in &config.grid_order {
            if slot < N && !placed[slot] {
                placed[slot] = true;
                if slot_modes[slot] != SlotMode::Empty {
                    let cfg = config.slots[slot];
                    bikes[slot] = Bike::grid_slot(grid_pos, slot, cfg.tune, cfg.weapon);
                    grid_pos += 1;
                }
            }
        }
        // Place any active slots omitted from a malformed `grid_order`.
        for slot in 0..N {
            if !placed[slot] && slot_modes[slot] != SlotMode::Empty {
                let cfg = config.slots[slot];
                bikes[slot] = Bike::grid_slot(grid_pos, slot, cfg.tune, cfg.weapon);
                grid_pos += 1;
            }
        }

        let boxes = if config.combat_enabled {
            spawn_boxes(&track)
        } else {
            [Pickup::default(); BOXES]
        };

        Self {
            track,
            lap_count,
            combat_enabled: config.combat_enabled,
            ai_level,
            had_humans,
            slot_modes,
            inputs: [SlotInput::default(); N],
            challenges: std::array::from_fn(|_| Challenge::default()),
            laps: [[0.; MAX_LAPS]; N],
            peak: [0.; N],
            kos: [0; N],
            clashes: [0; N],
            hits_by: [[0; N]; N],
            nemesis: [None; N],
            bikes,
            boxes,
            oil: [Slick::default(); N],
            ticks: 0,
            touching: [0; N],
            pending_events: [0; N],
            grace_remaining: None,
            grace_leader: None,
            finished: false,
        }
    }

    pub fn track_id(&self) -> u8 {
        self.track.id
    }

    pub fn track_length(&self) -> f32 {
        self.track.length
    }

    pub fn track_width(&self) -> f32 {
        self.track.width
    }

    pub fn lap_count(&self) -> usize {
        self.lap_count
    }

    pub fn combat_enabled(&self) -> bool {
        self.combat_enabled
    }

    pub fn ticks(&self) -> u32 {
        self.ticks
    }

    pub fn race_time(&self) -> f32 {
        self.ticks as f32 * DT
    }

    pub fn grace_remaining(&self) -> Option<f32> {
        self.grace_remaining
    }

    /// Returns `(slot, finish_time)` of the first active Human who triggered the 15s grace timer.
    pub fn grace_leader(&self) -> Option<(usize, f32)> {
        self.grace_leader
    }

    pub fn is_finished(&self) -> bool {
        self.finished
    }

    pub fn slot_mode(&self, slot: usize) -> SlotMode {
        self.slot_modes.get(slot).copied().unwrap_or(SlotMode::Empty)
    }

    pub fn active_human_count(&self) -> usize {
        self.slot_modes
            .iter()
            .filter(|&&m| m == SlotMode::Human)
            .count()
    }

    /// Switches an active slot between `Human` and `Ai` mid-race (e.g. AI takeover on
    /// disconnect and seamless reclaim on reconnect). Disallows activating/deactivating
    /// `Empty` slots mid-race.
    pub fn set_slot_mode(&mut self, slot: usize, mode: SlotMode) -> bool {
        if slot >= N {
            return false;
        }
        let current = self.slot_modes[slot];
        if current == SlotMode::Empty || mode == SlotMode::Empty {
            return false;
        }
        self.slot_modes[slot] = mode;
        if mode == SlotMode::Human {
            self.had_humans = true;
        }
        self.inputs[slot] = SlotInput::default();
        true
    }

    /// Updates input for a Human slot. Rising-edge `pressed` bits are latched (OR'd) until
    /// consumed by the next `step_tick()`.
    pub fn set_input(&mut self, slot: usize, input: SlotInput) {
        if slot >= N {
            return;
        }
        let valid = |v: f32, min: f32| if v.is_finite() { v.clamp(min, 1.) } else { 0. };
        self.inputs[slot].held = input.held;
        self.inputs[slot].pressed |= input.pressed;
        self.inputs[slot].axes = [
            valid(input.axes[0], -1.),
            valid(input.axes[1], 0.),
            valid(input.axes[2], 0.),
        ];
    }

    /// Resets held keys and analog axes for a slot (e.g. on input timeout).
    pub fn clear_input(&mut self, slot: usize) {
        if slot < N {
            self.inputs[slot] = SlotInput::default();
        }
    }

    /// Immediately ends the race (e.g. if all humans permanently disconnect) so `results()`
    /// can be read cleanly.
    pub fn force_finish(&mut self) {
        self.finished = true;
        if self.grace_remaining.is_some() {
            self.grace_remaining = Some(0.0);
        }
    }

    /// Advances the authoritative simulation by exactly one fixed 120Hz step (`DT`).
    /// Never freezes the shared world clock on combat hits/KOs/clashes.
    pub fn step_tick(&mut self) {
        if self.finished {
            return;
        }
        for b in &mut self.bikes {
            b.events = 0;
        }
        self.ticks += 1;
        let time = self.ticks as f32 * DT;
        let old = self.bikes;
        let active: [bool; N] = std::array::from_fn(|i| self.slot_modes[i] != SlotMode::Empty);

        // Synchronized standing-start LAUNCH boost for every Human slot on tick 1.
        if self.ticks == 1 {
            for i in 0..N {
                if self.slot_modes[i] == SlotMode::Human {
                    let keys = self.inputs[i].held | self.inputs[i].pressed;
                    if keys & START_BOOST != 0
                        && keys & BRAKE == 0
                        && self.inputs[i].axes[2] == 0.
                    {
                        self.bikes[i].turbo = 0.85;
                        self.bikes[i].events |= LAUNCH;
                    }
                }
            }
        }

        let mut wall_slam_kos: [Option<usize>; N] = [None; N];
        for i in 0..N {
            if !active[i] {
                self.inputs[i].pressed = 0;
                continue;
            }
            if old[i].finish > 0. {
                self.inputs[i].pressed = 0;
                self.bikes[i].coast_after_finish(&self.track, time);
                continue;
            }

            let input = match self.slot_modes[i] {
                SlotMode::Empty => unreachable!(),
                SlotMode::Ai => {
                    self.inputs[i].pressed = 0;
                    let decision = ai::pilot_multiplayer(
                        i,
                        &old,
                        &active,
                        &self.track,
                        &self.oil,
                        time,
                        self.ai_level,
                        self.combat_enabled,
                    );
                    if self.combat_enabled && decision.use_item {
                        self.deploy(i);
                    }
                    if self.combat_enabled && decision.attack != 0. {
                        let b = &mut self.bikes[i];
                        b.attack(decision.attack);
                        b.ai_wait = (2.1 - ai::personality(i).aggression * 0.95).clamp(0.95, 2.2);
                    }
                    decision.drive
                }
                SlotMode::Human => {
                    let keys = self.inputs[i].held | self.inputs[i].pressed;
                    self.inputs[i].pressed = 0;
                    let axes = self.inputs[i].axes;
                    if self.combat_enabled && keys & ACTION != 0 {
                        self.deploy(i);
                    }
                    let b = &mut self.bikes[i];
                    if self.combat_enabled && keys & SWITCH != 0 && b.attack_side == 0. {
                        b.weapon = (b.weapon + 1) % MOVES.len();
                    }
                    if self.combat_enabled && keys & (JAB_LEFT | JAB_RIGHT) != 0 {
                        b.attack(if keys & JAB_LEFT != 0 { -1. } else { 1. });
                    }
                    let held = |bit| if keys & bit != 0 { 1. } else { 0. };
                    let brake = axes[2].max(held(BRAKE));
                    Input {
                        steer: if keys & (LEFT | RIGHT) != 0 {
                            held(RIGHT) - held(LEFT)
                        } else {
                            axes[0]
                        },
                        gas: axes[1].max(held(GAS)) * (1. - brake),
                        brake,
                        boost: keys & NITRO != 0,
                    }
                }
            };

            let b = &mut self.bikes[i];
            b.fight();
            b.integrate(&self.track, input, time);

            if old[i].crash == 0. && b.crash > 0. && b.last_attacker >= 0 {
                let killer = b.last_attacker as usize;
                if killer < N && killer != i && active[killer] {
                    wall_slam_kos[i] = Some(killer);
                }
            }

            self.peak[i] = self.peak[i].max(b.speed);
            let lap = (old[i].s / self.track.length) as usize;
            if lap < self.lap_count && b.s >= self.track.length * (lap + 1) as f32 {
                self.laps[i][lap] = time - self.laps[i][..lap].iter().sum::<f32>();
            }
            if b.s >= self.track.length * self.lap_count as f32 && b.finish == 0. {
                b.finish = time;
            }
        }

        for (victim, maybe_killer) in wall_slam_kos.into_iter().enumerate() {
            if let Some(killer) = maybe_killer {
                self.award_ko(killer, victim);
            }
        }

        if self.combat_enabled {
            self.step_emp(&active);
        }

        for i in 0..N {
            if active[i] && self.bikes[i].finish == 0. {
                self.challenges[i].step_skills(
                    i,
                    &mut self.bikes,
                    &active,
                    &self.track,
                    self.lap_count,
                );
            }
        }

        self.contacts(&active);

        for i in 0..N {
            if active[i] && self.bikes[i].finish == 0. {
                self.challenges[i].step_near_miss(
                    i,
                    &mut self.bikes,
                    &active,
                    &self.touching,
                    &self.track,
                );
            }
        }

        if self.combat_enabled {
            self.pickups(&active);
        }

        for i in 0..N {
            if active[i] {
                let tick_events = self.bikes[i].events;
                if self.bikes[i].finish == 0. {
                    self.challenges[i].step_flow(&mut self.bikes[i], tick_events);
                }
                self.pending_events[i] |= tick_events;
            }
        }

        self.update_completion(time, &active);
    }

    pub fn step_ticks(&mut self, count: u32) {
        for _ in 0..count {
            if self.finished {
                break;
            }
            self.step_tick();
        }
    }

    /// Clears the accumulated per-slot event masks.
    pub fn clear_pending_events(&mut self) {
        self.pending_events = [0; N];
    }

    /// Returns a snapshot of the full race state without clearing `pending_events`.
    pub fn snapshot(&self) -> MultiplayerSnapshot {
        let ranks = self.live_ranks();
        let riders = std::array::from_fn(|i| self.rider_snapshot(i, ranks[i]));
        let boxes = std::array::from_fn(|i| {
            let p = self.boxes[i];
            PickupSnapshot {
                s: p.s,
                x: p.x,
                kind: p.kind,
                wait: p.wait,
            }
        });
        let oil = std::array::from_fn(|i| {
            let o = self.oil[i];
            SlickSnapshot {
                s: o.s,
                x: o.x,
                life: o.life,
            }
        });
        MultiplayerSnapshot {
            tick: self.ticks,
            race_time: self.race_time(),
            track_id: self.track.id,
            track_length: self.track.length,
            track_width: self.track.width,
            lap_count: self.lap_count as u8,
            combat_enabled: self.combat_enabled,
            grace_remaining: self.grace_remaining,
            grace_leader_slot: self.grace_leader.map(|(slot, _)| slot),
            finished: self.finished,
            riders,
            boxes,
            oil,
        }
    }

    /// Returns a snapshot and clears accumulated `pending_events` (ideal for 30Hz broadcast
    /// over a 120Hz simulation loop so no per-tick events are dropped).
    pub fn take_snapshot(&mut self) -> MultiplayerSnapshot {
        let snap = self.snapshot();
        self.clear_pending_events();
        snap
    }

    pub fn rider_at(&self, slot: usize) -> Option<RiderSnapshot> {
        if slot >= N {
            return None;
        }
        let ranks = self.live_ranks();
        Some(self.rider_snapshot(slot, ranks[slot]))
    }

    /// Computes final ordered standings (finishers by finish time, DNF by distance `s`),
    /// Fastest Lap, Most KOs, and full per-rider statistics.
    pub fn results(&self) -> RaceResults {
        let order = self.sorted_active_slots();
        let winner_time = order
            .first()
            .and_then(|&slot| {
                let f = self.bikes[slot].finish;
                (f > 0.).then_some(f)
            })
            .unwrap_or(0.);
        let total_turns = (self.track.bends.len() * self.lap_count) as u32;

        let mut fastest_lap: Option<(usize, f32)> = None;
        let mut most_kos: Option<(usize, u32)> = None;
        let mut standings = Vec::with_capacity(order.len());

        for (idx, &slot) in order.iter().enumerate() {
            let b = &self.bikes[slot];
            let c = &self.challenges[slot];
            let lap_times = self.laps[slot];
            let finished = b.finish > 0.;
            let gap_to_winner = if finished && winner_time > 0. {
                (b.finish - winner_time).max(0.)
            } else {
                0.
            };
            let laps_completed = lap_times[..self.lap_count]
                .iter()
                .filter(|&&t| t > 0.)
                .count() as u8;
            let best_lap = lap_times[..self.lap_count]
                .iter()
                .copied()
                .filter(|&t| t > 0.)
                .fold(f32::INFINITY, f32::min);
            let best_lap = if best_lap.is_finite() { best_lap } else { 0. };

            if best_lap > 0.
                && fastest_lap.is_none_or(|(best_slot, best_t)| {
                    best_lap < best_t || (best_lap == best_t && slot < best_slot)
                })
            {
                fastest_lap = Some((slot, best_lap));
            }

            let kos = self.kos[slot];
            if kos > 0 && most_kos.is_none_or(|(_, max_k)| kos > max_k) {
                most_kos = Some((slot, kos));
            }

            standings.push(RiderSummary {
                slot,
                mode: self.slot_modes[slot],
                rank: (idx + 1) as u8,
                finished,
                finish_time: b.finish,
                gap_to_winner,
                distance: b.s,
                laps_completed,
                lap_times,
                best_lap,
                top_speed_mps: self.peak[slot],
                top_speed_kmh: self.peak[slot] * 3.6,
                kos,
                clashes: self.clashes[slot],
                gates: c.gates,
                longest_chain: c.longest,
                clean_turns: c.clean,
                total_turns,
                draft_passes: c.passes,
                drift_boosts: c.drift_boosts,
                near_misses: c.near_misses,
            });
        }

        RaceResults {
            race_time: self.race_time(),
            track_id: self.track.id,
            lap_count: self.lap_count,
            standings,
            fastest_lap,
            most_kos,
        }
    }

    fn rider_snapshot(&self, slot: usize, rank: u8) -> RiderSnapshot {
        let mode = self.slot_modes[slot];
        let active = mode != SlotMode::Empty;
        if !active {
            return RiderSnapshot {
                slot,
                mode,
                active: false,
                nemesis: -1,
                ..Default::default()
            };
        }
        let b = &self.bikes[slot];
        let c = &self.challenges[slot];
        let [x, y, z, tx, tz, pitch, _] = self.track.at(b.s);
        let (sy, cy) = (((-tx).atan2(-tz) + b.yaw) * 0.5).sin_cos();
        let (sx, cx) = ((pitch + b.pitch) * 0.5).sin_cos();
        let next_bend = c.next_bend(&self.track, self.lap_count, b.s);
        let turn_speed_kmh = next_bend.map_or(0., |(bend, _)| {
            bend.speed(b.tune) * bend.curve.signum() * 3.6
        });
        let turn_distance = next_bend.map_or(0., |(_, gap)| gap);
        let brake_now = c.brake_now(&self.track, self.lap_count, b);
        let lap = ((1. + (b.s / self.track.length).floor()) as i32)
            .clamp(1, self.lap_count as i32) as u8;

        RiderSnapshot {
            slot,
            mode,
            active: true,
            pos: [x - tz * b.x, y + b.height, z + tx * b.x],
            quat: [cy * sx, sy * cx, -sy * sx, cy * cx],
            lean: b.lean,
            pitch: b.pitch,
            yaw: b.yaw,
            height: b.height,
            speed: b.speed,
            s: b.s,
            x: b.x,
            vx: b.vx,
            slip: b.slip,
            steer: b.steer,
            gear: b.gear,
            drifting: b.drifting,
            hp: b.hp,
            stamina: b.stamina,
            nitro: b.nitro,
            boosting: b.boosting,
            weapon: b.weapon as u8,
            attack_side: b.attack_side,
            attack_phase: b.phase(),
            item: b.item,
            cooldown: b.cooldown,
            crash: b.crash,
            stun: b.stun,
            events: self.pending_events[slot],
            hit: b.hit,
            shield: b.shield,
            slide: b.slide,
            lap,
            finish: b.finish,
            rank,
            flow: c.flow,
            flow_tier: c.flow_tier(),
            draft: c.charge,
            drift_charge: c.drift_charge,
            chain: c.chain,
            gates: c.gates,
            drift_boosts: c.drift_boosts,
            near_misses: c.near_misses,
            draft_passes: c.passes,
            kos: self.kos[slot],
            clashes: self.clashes[slot],
            nemesis: self.nemesis[slot].map_or(-1, |idx| idx as i8),
            turn_speed_kmh,
            turn_distance,
            brake_now,
        }
    }

    fn sorted_active_slots(&self) -> Vec<usize> {
        let mut order: Vec<usize> = (0..N)
            .filter(|&i| self.slot_modes[i] != SlotMode::Empty)
            .collect();
        order.sort_by(|&a, &b| {
            let fa = self.bikes[a].finish;
            let fb = self.bikes[b].finish;
            match (fa > 0., fb > 0.) {
                (true, false) => std::cmp::Ordering::Less,
                (false, true) => std::cmp::Ordering::Greater,
                (true, true) => fa
                    .total_cmp(&fb)
                    .then_with(|| self.bikes[b].s.total_cmp(&self.bikes[a].s))
                    .then_with(|| a.cmp(&b)),
                (false, false) => self.bikes[b]
                    .s
                    .total_cmp(&self.bikes[a].s)
                    .then_with(|| a.cmp(&b)),
            }
        });
        order
    }

    fn live_ranks(&self) -> [u8; N] {
        let mut ranks = [0u8; N];
        for (idx, slot) in self.sorted_active_slots().into_iter().enumerate() {
            ranks[slot] = (idx + 1) as u8;
        }
        ranks
    }

    fn record_hit(&mut self, attacker: usize, victim: usize) {
        if attacker < N && victim < N && attacker != victim {
            self.hits_by[victim][attacker] = self.hits_by[victim][attacker].saturating_add(1);
            if self.hits_by[victim][attacker] >= 2 {
                let cur_hits = self.nemesis[victim].map_or(0, |n| self.hits_by[victim][n]);
                if self.nemesis[victim].is_none() || self.hits_by[victim][attacker] >= cur_hits {
                    self.nemesis[victim] = Some(attacker);
                }
            }
        }
    }

    fn award_ko(&mut self, killer: usize, victim: usize) {
        if killer >= N || victim >= N || killer == victim {
            return;
        }
        self.kos[killer] += 1;
        if self.slot_modes[killer] == SlotMode::Human {
            let is_nemesis = self.nemesis[killer] == Some(victim);
            let mult = if is_nemesis { 2. } else { 1. };
            let p = &mut self.bikes[killer];
            p.nitro = (p.nitro + 35. * mult).min(100.);
            p.hp = (p.hp + 25. * mult).min(100.);
            p.turbo = p.turbo.max(1.0);
            p.events |= KO_BOUNTY;
            if is_nemesis {
                self.nemesis[killer] = None;
                self.hits_by[killer][victim] = 0;
            }
        }
    }

    fn deploy(&mut self, i: usize) {
        let b = &mut self.bikes[i];
        if b.item == 0 || b.cooldown > 0. || b.stun > 0. || b.crash > 0. {
            return;
        }
        let kind = b.item;
        b.item = 0;
        b.cooldown = 2.4;
        match kind {
            1 => {
                b.turbo = 2.1;
                b.nitro = (b.nitro + 35.).min(100.);
            }
            2 => {
                self.oil[i] = Slick {
                    s: b.s - 3.,
                    x: b.x,
                    life: 8.,
                };
                b.events |= OIL;
            }
            3 => {
                b.emp_timer = 0.35;
                b.events |= SHOCK;
            }
            4 => {
                b.hp = (b.hp + 55.).min(100.);
                b.shield = 1.4;
                b.events |= REPAIR;
            }
            _ => {}
        }
    }

    fn step_emp(&mut self, active: &[bool; N]) {
        for i in 0..N {
            if !active[i] || self.bikes[i].emp_timer <= 0. {
                continue;
            }
            if self.bikes[i].crash > 0. || self.bikes[i].finish > 0. {
                self.bikes[i].emp_timer = 0.;
                continue;
            }
            self.bikes[i].emp_timer = (self.bikes[i].emp_timer - DT).max(0.);
            if self.bikes[i].emp_timer == 0. {
                self.detonate_emp(i, active);
            }
        }
    }

    fn detonate_emp(&mut self, i: usize, active: &[bool; N]) {
        self.bikes[i].events |= SHOCK;
        let (s, x) = (self.bikes[i].s, self.bikes[i].x);
        let mut ko_victims = [false; N];
        let mut hit_victims = [false; N];
        for (j, r) in self.bikes.iter_mut().enumerate() {
            if i == j || !active[j] || r.finish > 0. || r.crash > 0. || r.shield > 0. {
                continue;
            }
            if self.track.delta(s, r.s).hypot(r.x - x) < 17. {
                let side = if r.x >= x { 1. } else { -1. };
                r.damage(16., side * 4.);
                r.stun = 0.76;
                r.turbo = 0.;
                r.speed *= 0.8;
                hit_victims[j] = true;
                if r.crash > 0. {
                    ko_victims[j] = true;
                }
            }
        }
        for j in 0..N {
            if hit_victims[j] {
                self.record_hit(i, j);
            }
            if ko_victims[j] {
                self.award_ko(i, j);
            }
        }
    }

    fn pickups(&mut self, active: &[bool; N]) {
        let ranks = self.live_ranks();
        let active_count = active.iter().filter(|&&a| a).count();
        let ticks = self.ticks as usize;

        for (box_idx, p) in self.boxes.iter_mut().enumerate() {
            if p.wait > 0. {
                p.wait = (p.wait - DT).max(0.);
                continue;
            }
            for (rider_idx, b) in self.bikes.iter_mut().enumerate() {
                if active[rider_idx]
                    && b.finish == 0.
                    && b.height < 1.5
                    && b.item == 0
                    && b.crash == 0.
                    && (b.x - p.x).abs() < 1.35
                    && self.track.delta(b.s, p.s).abs() < 1.3
                {
                    let pos = ranks[rider_idx] as usize;
                    let scaled_pos = if active_count <= 1 {
                        4
                    } else {
                        1 + (pos.saturating_sub(1)) * 7 / (active_count - 1)
                    };
                    b.item = pick_item(scaled_pos, p.kind, box_idx + rider_idx * 7 + ticks);
                    b.events |= COLLECT;
                    p.wait = 5.;
                    break;
                }
            }
        }

        for i in 0..N {
            let o = &mut self.oil[i];
            if o.life <= 0. {
                continue;
            }
            o.life = (o.life - DT).max(0.);
            for (j, b) in self.bikes.iter_mut().enumerate() {
                if active[j]
                    && b.finish == 0.
                    && b.height < 0.1
                    && j != i
                    && b.crash == 0.
                    && b.shield == 0.
                    && (b.x - o.x).abs() < 1.65
                    && self.track.delta(b.s, o.s).abs() < 1.45
                {
                    b.slide = 1.6;
                    b.speed *= 0.77;
                    b.events |= OIL;
                    o.life = 0.;
                    break;
                }
            }
        }
    }

    fn contacts(&mut self, active: &[bool; N]) {
        let mut touching = [0u8; N];
        let mut combat_resolved = [[false; N]; N];

        // Pass 1: Symmetric Fist Parry / Clash resolution (slot-order independent).
        if self.combat_enabled {
            // 1a. Mutual Human Fist-vs-Fist clash
            for i in 0..N {
                if !active[i]
                    || self.slot_modes[i] != SlotMode::Human
                    || self.bikes[i].weapon != 0
                    || self.bikes[i].crash > 0.
                    || self.bikes[i].finish > 0.
                {
                    continue;
                }
                for j in (i + 1)..N {
                    if !active[j]
                        || self.slot_modes[j] != SlotMode::Human
                        || self.bikes[j].weapon != 0
                        || self.bikes[j].crash > 0.
                        || self.bikes[j].finish > 0.
                    {
                        continue;
                    }
                    let a = self.bikes[i];
                    let b = self.bikes[j];
                    let dz = self.track.delta(a.s, b.s);
                    if (a.height - b.height).abs() > 1. || dz.abs() > 2.7 {
                        continue;
                    }
                    let dx = b.x - a.x;
                    if a.touches(dx, dz) && b.touches(-dx, -dz) {
                        let push_dir = if dx != 0. { dx.signum() } else { a.attack_side };
                        for (idx, sign) in [(i, -1.), (j, 1.)] {
                            let rider = &mut self.bikes[idx];
                            rider.attack_side = 0.;
                            rider.attack_time = 0.;
                            rider.connected = true;
                            rider.stamina = (rider.stamina + 12.).min(100.);
                            rider.nitro = (rider.nitro + 10.).min(100.);
                            rider.vx += sign * push_dir * 4.5;
                            rider.events |= CLASH;
                            self.clashes[idx] += 1;
                        }
                        combat_resolved[i][j] = true;
                        combat_resolved[j][i] = true;
                    }
                }
            }

            // 1b. One-sided Human Fist Parry against an incoming attacking opponent
            for i in 0..N {
                if !active[i]
                    || self.slot_modes[i] != SlotMode::Human
                    || self.bikes[i].weapon != 0
                    || self.bikes[i].crash > 0.
                    || self.bikes[i].finish > 0.
                {
                    continue;
                }
                for j in 0..N {
                    if i == j
                        || !active[j]
                        || combat_resolved[i][j]
                        || self.bikes[j].crash > 0.
                        || self.bikes[j].finish > 0.
                    {
                        continue;
                    }
                    let a = self.bikes[i];
                    let b = self.bikes[j];
                    let dz = self.track.delta(a.s, b.s);
                    if (a.height - b.height).abs() > 1. || dz.abs() > 2.7 {
                        continue;
                    }
                    let dx = b.x - a.x;
                    let bm = &MOVES[b.weapon];
                    let rival_attacking = b.attack_side != 0. && b.attack_time < bm.wind + bm.active;
                    if a.touches(dx, dz) && rival_attacking {
                        let push_dir = if dx != 0. { dx.signum() } else { a.attack_side };
                        {
                            let target = &mut self.bikes[j];
                            target.attack_side = 0.;
                            target.attack_time = 0.;
                            target.connected = false;
                            target.stun = target.stun.max(0.65);
                            target.vx += push_dir * 6.5;
                            target.events |= CLASH;
                        }
                        {
                            let parrier = &mut self.bikes[i];
                            parrier.stamina = (parrier.stamina + 12.).min(100.);
                            parrier.nitro = (parrier.nitro + 10.).min(100.);
                            parrier.connected = true;
                            parrier.events |= CLASH;
                        }
                        self.clashes[i] += 1;
                        combat_resolved[i][j] = true;
                        combat_resolved[j][i] = true;
                    }
                }
            }
        }

        // Pass 2: Symmetric melee strikes & non-damaging fairing bump separation.
        for i in 0..N {
            if !active[i] || self.bikes[i].crash > 0. || self.bikes[i].finish > 0. {
                continue;
            }
            for j in 0..N {
                if i == j || !active[j] || self.bikes[j].crash > 0. || self.bikes[j].finish > 0. {
                    continue;
                }
                let a = self.bikes[i];
                let b = self.bikes[j];
                let dz = self.track.delta(a.s, b.s);
                if (a.height - b.height).abs() > 1. || dz.abs() > 2.7 {
                    continue;
                }
                let dx = b.x - a.x;
                let ongoing = self.touching[i] & (1 << j) != 0;
                if ongoing && dz.abs() < 2.05 && dx.abs() < 1.18 {
                    touching[i] |= 1 << j;
                }

                if self.combat_enabled && !combat_resolved[i][j] && a.touches(dx, dz) {
                    combat_resolved[i][j] = true;
                    if b.shield <= 0. || a.weapon == 3 {
                        let victim = &mut self.bikes[j];
                        if a.weapon == 3 && victim.shield > 0. {
                            victim.shield = 0.;
                        }
                        let m = &MOVES[a.weapon];
                        let dmg_mult = if self.slot_modes[i] == SlotMode::Human {
                            1.0
                        } else {
                            0.68
                        };
                        victim.damage(m.damage * dmg_mult, a.attack_side * m.impulse);
                        victim.last_attacker = i as i8;
                        victim.shove_timer = 0.9;
                        if a.weapon == 2 {
                            victim.turbo = 0.;
                            victim.nitro *= 0.65;
                            victim.slide = victim.slide.max(0.9);
                        }
                        let victim_ko = victim.crash > 0.;
                        self.bikes[i].connected = true;
                        self.bikes[i].events |= STRIKE;
                        self.record_hit(i, j);
                        if victim_ko {
                            self.award_ko(i, j);
                        }
                    }
                } else if i < j
                    && !combat_resolved[i][j]
                    && !combat_resolved[j][i]
                    && dz.abs() < 1.95
                    && dx.abs() < 1.08
                {
                    let side = if dx >= 0. { 1. } else { -1. };
                    touching[i] |= 1 << j;
                    touching[j] |= 1 << i;
                    let bump = !ongoing
                        && ((a.vx - b.vx) * side > 1. || (a.speed - b.speed) * dz.signum() > 3.);
                    let separate = side * (1.08 - dx.abs()) * 0.5;
                    let impulse = side * (0.7 + ((a.vx - b.vx) * side).max(0.) * 0.57);
                    {
                        let bj = &mut self.bikes[j];
                        if bump {
                            bj.events |= if side > 0. { BUMP_LEFT } else { BUMP_RIGHT };
                        }
                        bj.x += separate;
                        bj.vx += impulse;
                        if dz > 0. && a.speed > bj.speed + 2. {
                            bj.speed += 1.;
                        }
                        if dz < 0. && bj.speed > a.speed + 2. {
                            bj.speed *= 0.96;
                        }
                    }
                    let bj_speed = self.bikes[j].speed;
                    {
                        let bi = &mut self.bikes[i];
                        bi.x -= separate;
                        bi.vx -= impulse;
                        if bump {
                            bi.events |= if side > 0. { BUMP_RIGHT } else { BUMP_LEFT };
                        }
                        if dz > 0. && a.speed > bj_speed + 1. {
                            bi.speed *= 0.96;
                        }
                    }
                }
            }
        }
        self.touching = touching;
    }

    fn update_completion(&mut self, time: f32, active: &[bool; N]) {
        let any_human = self.slot_modes.contains(&SlotMode::Human);
        let first_human_finisher = (0..N)
            .filter(|&i| self.slot_modes[i] == SlotMode::Human && self.bikes[i].finish > 0.)
            .min_by(|&a, &b| {
                self.bikes[a]
                    .finish
                    .total_cmp(&self.bikes[b].finish)
                    .then_with(|| a.cmp(&b))
            });
        let all_humans_finished = any_human
            && (0..N)
                .all(|i| self.slot_modes[i] != SlotMode::Human || self.bikes[i].finish > 0.);

        if self.grace_remaining.is_none()
            && let Some(leader) = first_human_finisher
        {
            self.grace_leader = Some((leader, self.bikes[leader].finish));
            self.grace_remaining = Some(FINISH_GRACE_SECS);
        } else if let Some(rem) = &mut self.grace_remaining {
            *rem = (*rem - DT).max(0.);
            if *rem <= 0. {
                self.finished = true;
            }
        }

        if all_humans_finished {
            self.finished = true;
            if self.grace_remaining.is_some() {
                self.grace_remaining = Some(0.);
            }
        } else if !any_human && !self.had_humans {
            // Pure AI race: finish once every active AI completes all laps.
            let any_active = active.iter().any(|&a| a);
            if !any_active
                || (0..N).all(|i| !active[i] || self.bikes[i].finish > 0.)
            {
                self.finished = true;
            }
        }

        if time >= HARD_CAP_SECS {
            self.finished = true;
        }
    }
}

#[cfg(test)]
impl MultiplayerRace {
    pub(crate) fn bike_mut(&mut self, slot: usize) -> &mut Bike {
        &mut self.bikes[slot]
    }

    pub(crate) fn box_mut(&mut self, index: usize) -> &mut Pickup {
        &mut self.boxes[index]
    }

    pub(crate) fn set_ticks(&mut self, ticks: u32) {
        self.ticks = ticks;
    }
}
