/* tslint:disable */
/* eslint-disable */
export const memory: WebAssembly.Memory;
export const __wbg_arena_free: (a: number, b: number) => void;
export const __wbg_physicsworld_free: (a: number, b: number) => void;
export const arena_new: () => number;
export const arena_population: (a: number, b: number) => void;
export const arena_tick: (a: number, b: number, c: number, d: number, e: number, f: number) => [number, number];
export const compress_image: (a: number, b: number, c: number, d: number) => [number, number, number, number];
export const physicsworld_add_box: (a: number, b: number, c: number, d: number, e: number, f: number, g: number) => number;
export const physicsworld_add_sphere: (a: number, b: number, c: number, d: number, e: number) => number;
export const physicsworld_apply_explosion: (a: number, b: number, c: number, d: number, e: number) => void;
export const physicsworld_get_transforms: (a: number) => [number, number];
export const physicsworld_new: () => number;
export const physicsworld_reset: (a: number) => void;
export const physicsworld_set_gravity: (a: number, b: number) => void;
export const physicsworld_step: (a: number, b: number) => void;
export const __wbindgen_externrefs: WebAssembly.Table;
export const __wbindgen_free: (a: number, b: number, c: number) => void;
export const __wbindgen_malloc: (a: number, b: number) => number;
export const __externref_table_dealloc: (a: number) => void;
export const __wbindgen_start: () => void;
