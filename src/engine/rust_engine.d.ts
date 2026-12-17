/* tslint:disable */
/* eslint-disable */

export class Race {
    free(): void;
    [Symbol.dispose](): void;
    advance(seconds: number, held: number, pressed: number): number;
    configure(track_id: number, weapon_id: number): void;
    current(): number;
    grid_weapon(): void;
    knockdowns(): number;
    lap_time(index: number): number;
    constructor();
    reset(): void;
    state_ptr(): number;
    state_size(): number;
    top_speed(): number;
    track_count(): number;
    track_ptr(): number;
}

export type InitInput = RequestInfo | URL | Response | BufferSource | WebAssembly.Module;

export interface InitOutput {
    readonly memory: WebAssembly.Memory;
    readonly __wbg_race_free: (a: number, b: number) => void;
    readonly race_advance: (a: number, b: number, c: number, d: number) => number;
    readonly race_configure: (a: number, b: number, c: number) => void;
    readonly race_current: (a: number) => number;
    readonly race_grid_weapon: (a: number) => void;
    readonly race_knockdowns: (a: number) => number;
    readonly race_lap_time: (a: number, b: number) => number;
    readonly race_new: () => number;
    readonly race_reset: (a: number) => void;
    readonly race_state_ptr: (a: number) => number;
    readonly race_state_size: (a: number) => number;
    readonly race_top_speed: (a: number) => number;
    readonly race_track_count: (a: number) => number;
    readonly race_track_ptr: (a: number) => number;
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
