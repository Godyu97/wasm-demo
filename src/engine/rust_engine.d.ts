/* tslint:disable */
/* eslint-disable */

export class Race {
    free(): void;
    [Symbol.dispose](): void;
    advance(seconds: number, held: number, pressed: number): number;
    axes(steer: number, throttle: number, brake: number): void;
    brake_now(): boolean;
    chain(): number;
    clashes(): number;
    clean_turns(): number;
    configure(track_id: number, weapon_id: number): void;
    contest(level: number, laps: number, solo: boolean): void;
    current(): number;
    draft(): number;
    draft_passes(): number;
    drift_boosts(): number;
    drift_charge(): number;
    flow(): number;
    flow_tier(): number;
    gate_count(): number;
    gate_distance(index: number): number;
    gate_offset(index: number): number;
    gate_radius(): number;
    gates(): number;
    grid_weapon(): void;
    knockdowns(): number;
    lap_time(index: number): number;
    longest_chain(): number;
    near_misses(): number;
    nemesis(): number;
    constructor();
    reset(): void;
    setup(tune: number): void;
    state_ptr(): number;
    state_size(): number;
    top_speed(): number;
    track_count(): number;
    track_ptr(): number;
    turn_count(): number;
    turn_distance(): number;
    turn_speed(): number;
}

export type InitInput = RequestInfo | URL | Response | BufferSource | WebAssembly.Module;

export interface InitOutput {
    readonly memory: WebAssembly.Memory;
    readonly __wbg_race_free: (a: number, b: number) => void;
    readonly race_advance: (a: number, b: number, c: number, d: number) => number;
    readonly race_axes: (a: number, b: number, c: number, d: number) => void;
    readonly race_brake_now: (a: number) => number;
    readonly race_chain: (a: number) => number;
    readonly race_clashes: (a: number) => number;
    readonly race_clean_turns: (a: number) => number;
    readonly race_configure: (a: number, b: number, c: number) => void;
    readonly race_contest: (a: number, b: number, c: number, d: number) => void;
    readonly race_current: (a: number) => number;
    readonly race_draft: (a: number) => number;
    readonly race_draft_passes: (a: number) => number;
    readonly race_drift_boosts: (a: number) => number;
    readonly race_drift_charge: (a: number) => number;
    readonly race_flow: (a: number) => number;
    readonly race_flow_tier: (a: number) => number;
    readonly race_gate_count: (a: number) => number;
    readonly race_gate_distance: (a: number, b: number) => number;
    readonly race_gate_offset: (a: number, b: number) => number;
    readonly race_gate_radius: (a: number) => number;
    readonly race_gates: (a: number) => number;
    readonly race_grid_weapon: (a: number) => void;
    readonly race_knockdowns: (a: number) => number;
    readonly race_lap_time: (a: number, b: number) => number;
    readonly race_longest_chain: (a: number) => number;
    readonly race_near_misses: (a: number) => number;
    readonly race_nemesis: (a: number) => number;
    readonly race_new: () => number;
    readonly race_reset: (a: number) => void;
    readonly race_setup: (a: number, b: number) => void;
    readonly race_state_ptr: (a: number) => number;
    readonly race_state_size: (a: number) => number;
    readonly race_top_speed: (a: number) => number;
    readonly race_track_count: (a: number) => number;
    readonly race_track_ptr: (a: number) => number;
    readonly race_turn_count: (a: number) => number;
    readonly race_turn_distance: (a: number) => number;
    readonly race_turn_speed: (a: number) => number;
    readonly __wbindgen_externrefs: WebAssembly.Table;
    readonly __wbindgen_start: () => void;
}

export type SyncInitInput = BufferSource | WebAssembly.Module;

/**
 * Instantiates the given `module`, which can either be bytes or
 * a precompiled `WebAssembly.Module`.
 *
 * @param {{ module: SyncInitInput }} module - Passing `SyncInitInput` directly is deprecated.
 *
 * @returns {InitOutput}
 */
export function initSync(module: { module: SyncInitInput } | SyncInitInput): InitOutput;

/**
 * If `module_or_path` is {RequestInfo} or {URL}, makes a request and
 * for everything else, calls `WebAssembly.instantiate` directly.
 *
 * @param {{ module_or_path: InitInput | Promise<InitInput> }} module_or_path - Passing `InitInput` directly is deprecated.
 *
 * @returns {Promise<InitOutput>}
 */
export default function __wbg_init (module_or_path?: { module_or_path: InitInput | Promise<InitInput> } | InitInput | Promise<InitInput>): Promise<InitOutput>;
