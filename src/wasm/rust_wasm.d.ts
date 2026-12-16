/* tslint:disable */
/* eslint-disable */

export class Arena {
    free(): void;
    [Symbol.dispose](): void;
    constructor();
    population(n: number): void;
    tick(dt: number, dx: number, dz: number, actions: number, heading: number): Float32Array;
}

export class PhysicsWorld {
    free(): void;
    [Symbol.dispose](): void;
    add_box(x: number, y: number, z: number, hx: number, hy: number, hz: number): number;
    add_sphere(x: number, y: number, z: number, radius: number): number;
    apply_explosion(x: number, y: number, z: number, force: number): void;
    get_transforms(): Float32Array;
    constructor();
    reset(): void;
    set_gravity(y: number): void;
    step(dt: number): void;
}

export function compress_image(input: Uint8Array | number[], quality: number, max_width: number): Uint8Array;

export type InitInput = RequestInfo | URL | Response | BufferSource | WebAssembly.Module;

export interface InitOutput {
    readonly memory: WebAssembly.Memory;
    readonly __wbg_arena_free: (a: number, b: number) => void;
    readonly __wbg_physicsworld_free: (a: number, b: number) => void;
    readonly arena_new: () => number;
    readonly arena_population: (a: number, b: number) => void;
    readonly arena_tick: (a: number, b: number, c: number, d: number, e: number, f: number) => [number, number];
    readonly compress_image: (a: number, b: number, c: number, d: number) => [number, number, number, number];
    readonly physicsworld_add_box: (a: number, b: number, c: number, d: number, e: number, f: number, g: number) => number;
    readonly physicsworld_add_sphere: (a: number, b: number, c: number, d: number, e: number) => number;
    readonly physicsworld_apply_explosion: (a: number, b: number, c: number, d: number, e: number) => void;
    readonly physicsworld_get_transforms: (a: number) => [number, number];
    readonly physicsworld_new: () => number;
    readonly physicsworld_reset: (a: number) => void;
    readonly physicsworld_set_gravity: (a: number, b: number) => void;
    readonly physicsworld_step: (a: number, b: number) => void;
    readonly __wbindgen_externrefs: WebAssembly.Table;
    readonly __wbindgen_free: (a: number, b: number, c: number) => void;
    readonly __wbindgen_malloc: (a: number, b: number) => number;
    readonly __externref_table_dealloc: (a: number) => void;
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
