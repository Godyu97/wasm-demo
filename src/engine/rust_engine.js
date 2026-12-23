/* @ts-self-types="./rust_engine.d.ts" */

export class Race {
    __destroy_into_raw() {
        const ptr = this.__wbg_ptr;
        this.__wbg_ptr = 0;
        RaceFinalization.unregister(this);
        return ptr;
    }
    free() {
        const ptr = this.__destroy_into_raw();
        wasm.__wbg_race_free(ptr, 0);
    }
    /**
     * @param {number} seconds
     * @param {number} held
     * @param {number} pressed
     * @returns {number}
     */
    advance(seconds, held, pressed) {
        const ret = wasm.race_advance(this.__wbg_ptr, seconds, held, pressed);
        return ret;
    }
    /**
     * @param {number} steer
     * @param {number} throttle
     * @param {number} brake
     */
    axes(steer, throttle, brake) {
        wasm.race_axes(this.__wbg_ptr, steer, throttle, brake);
    }
    /**
     * @returns {boolean}
     */
    brake_now() {
        const ret = wasm.race_brake_now(this.__wbg_ptr);
        return ret !== 0;
    }
    /**
     * @returns {number}
     */
    chain() {
        const ret = wasm.race_chain(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    clashes() {
        const ret = wasm.race_clashes(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    clean_turns() {
        const ret = wasm.race_clean_turns(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @param {number} track_id
     * @param {number} weapon_id
     */
    configure(track_id, weapon_id) {
        wasm.race_configure(this.__wbg_ptr, track_id, weapon_id);
    }
    /**
     * @param {number} level
     * @param {number} laps
     * @param {boolean} solo
     */
    contest(level, laps, solo) {
        wasm.race_contest(this.__wbg_ptr, level, laps, solo);
    }
    /**
     * @returns {number}
     */
    current() {
        const ret = wasm.race_current(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    draft() {
        const ret = wasm.race_draft(this.__wbg_ptr);
        return ret;
    }
    /**
     * @returns {number}
     */
    draft_passes() {
        const ret = wasm.race_draft_passes(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    drift_boosts() {
        const ret = wasm.race_drift_boosts(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    drift_charge() {
        const ret = wasm.race_drift_charge(this.__wbg_ptr);
        return ret;
    }
    /**
     * @returns {number}
     */
    flow() {
        const ret = wasm.race_flow(this.__wbg_ptr);
        return ret;
    }
    /**
     * @returns {number}
     */
    flow_tier() {
        const ret = wasm.race_flow_tier(this.__wbg_ptr);
        return ret;
    }
    /**
     * @returns {number}
     */
    gate_count() {
        const ret = wasm.race_gate_count(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @param {number} index
     * @returns {number}
     */
    gate_distance(index) {
        const ret = wasm.race_gate_distance(this.__wbg_ptr, index);
        return ret;
    }
    /**
     * @param {number} index
     * @returns {number}
     */
    gate_offset(index) {
        const ret = wasm.race_gate_offset(this.__wbg_ptr, index);
        return ret;
    }
    /**
     * @returns {number}
     */
    gate_radius() {
        const ret = wasm.race_gate_radius(this.__wbg_ptr);
        return ret;
    }
    /**
     * @returns {number}
     */
    gates() {
        const ret = wasm.race_gates(this.__wbg_ptr);
        return ret >>> 0;
    }
    grid_weapon() {
        wasm.race_grid_weapon(this.__wbg_ptr);
    }
    /**
     * @returns {number}
     */
    knockdowns() {
        const ret = wasm.race_knockdowns(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @param {number} index
     * @returns {number}
     */
    lap_time(index) {
        const ret = wasm.race_lap_time(this.__wbg_ptr, index);
        return ret;
    }
    /**
     * @returns {number}
     */
    longest_chain() {
        const ret = wasm.race_longest_chain(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    near_misses() {
        const ret = wasm.race_near_misses(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    nemesis() {
        const ret = wasm.race_nemesis(this.__wbg_ptr);
        return ret;
    }
    constructor() {
        const ret = wasm.race_new();
        this.__wbg_ptr = ret;
        RaceFinalization.register(this, this.__wbg_ptr, this);
        return this;
    }
    reset() {
        wasm.race_reset(this.__wbg_ptr);
    }
    /**
     * @param {number} tune
     */
    setup(tune) {
        wasm.race_setup(this.__wbg_ptr, tune);
    }
    /**
     * @returns {number}
     */
    state_ptr() {
        const ret = wasm.race_state_ptr(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    state_size() {
        const ret = wasm.race_state_size(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    top_speed() {
        const ret = wasm.race_top_speed(this.__wbg_ptr);
        return ret;
    }
    /**
     * @returns {number}
     */
    track_count() {
        const ret = wasm.race_track_count(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    track_ptr() {
        const ret = wasm.race_track_ptr(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    turn_count() {
        const ret = wasm.race_turn_count(this.__wbg_ptr);
        return ret >>> 0;
    }
    /**
     * @returns {number}
     */
    turn_distance() {
        const ret = wasm.race_turn_distance(this.__wbg_ptr);
        return ret;
    }
    /**
     * @returns {number}
     */
    turn_speed() {
        const ret = wasm.race_turn_speed(this.__wbg_ptr);
        return ret;
    }
}
if (Symbol.dispose) Race.prototype[Symbol.dispose] = Race.prototype.free;
function __wbg_get_imports() {
    const import0 = {
        __proto__: null,
        __wbg___wbindgen_throw_4c88d8bf264fd984: function(arg0, arg1) {
            throw new Error(getStringFromWasm0(arg0, arg1));
        },
        __wbindgen_init_externref_table: function() {
            const table = wasm.__wbindgen_externrefs;
            table.set(0, undefined);
            table.set(1024, undefined);
            table.set(1025, null);
            table.set(1026, true);
            table.set(1027, false);
        },
    };
    return {
        __proto__: null,
        "./rust_engine_bg.js": import0,
    };
}

const RaceFinalization = (typeof FinalizationRegistry === 'undefined')
    ? { register: () => {}, unregister: () => {} }
    : new FinalizationRegistry(ptr => wasm.__wbg_race_free(ptr, 1));

function getStringFromWasm0(ptr, len) {
    ptr = ptr >>> 0;
    return decodeText(getUint8ArrayMemory0().subarray(ptr, ptr + len));
}

let cachedUint8ArrayMemory0 = null;
function getUint8ArrayMemory0() {
    if (cachedUint8ArrayMemory0 === null || cachedUint8ArrayMemory0.byteLength === 0) {
        cachedUint8ArrayMemory0 = new Uint8Array(wasm.memory.buffer);
    }
    return cachedUint8ArrayMemory0;
}

let cachedTextDecoder = new TextDecoder('utf-8', { ignoreBOM: true });
cachedTextDecoder.decode();
const MAX_SAFARI_DECODE_BYTES = 2146435072;
let numBytesDecoded = 0;
function decodeText(bytes) {
    numBytesDecoded += bytes.length;
    if (numBytesDecoded >= MAX_SAFARI_DECODE_BYTES) {
        cachedTextDecoder = new TextDecoder('utf-8', { ignoreBOM: true });
        cachedTextDecoder.decode();
        numBytesDecoded = bytes.length;
    }
    return cachedTextDecoder.decode(bytes);
}

let wasmModule, wasmInstance, wasm;
function __wbg_finalize_init(instance, module) {
    wasmInstance = instance;
    wasm = instance.exports;
    wasmModule = module;
    cachedUint8ArrayMemory0 = null;
    wasm.__wbindgen_start();
    return wasm;
}

async function __wbg_load(module, imports) {
    if (typeof Response === 'function' && module instanceof Response) {
        if (!module.ok) {
            throw new Error(`failed to fetch Wasm: ${module.status} ${module.statusText} fetching '${module.url}'`);
        }

        if (typeof WebAssembly.instantiateStreaming === 'function') {
            try {
                return await WebAssembly.instantiateStreaming(module, imports);
            } catch (e) {
                const validResponse = expectedResponseType(module.type);

                if (validResponse && module.headers.get('Content-Type') !== 'application/wasm') {
                    console.warn("`WebAssembly.instantiateStreaming` failed because your server does not serve Wasm with `application/wasm` MIME type. Falling back to `WebAssembly.instantiate` which is slower. Original error:\n", e);

                } else { throw e; }
            }
        }

        const bytes = await module.arrayBuffer();
        return await WebAssembly.instantiate(bytes, imports);
    } else {
        const instance = await WebAssembly.instantiate(module, imports);

        if (instance instanceof WebAssembly.Instance) {
            return { instance, module };
        } else {
            return instance;
        }
    }

    function expectedResponseType(type) {
        switch (type) {
            case 'basic': case 'cors': case 'default': return true;
        }
        return false;
    }
}

function initSync(module) {
    if (wasm !== undefined) return wasm;


    if (module !== undefined) {
        if (Object.getPrototypeOf(module) === Object.prototype) {
            ({module} = module)
        } else {
            console.warn('using deprecated parameters for `initSync()`; pass a single object instead')
        }
    }

    const imports = __wbg_get_imports();
    if (!(module instanceof WebAssembly.Module)) {
        module = new WebAssembly.Module(module);
    }
    const instance = new WebAssembly.Instance(module, imports);
    return __wbg_finalize_init(instance, module);
}

let __wbg_init_promise;
async function __wbg_init(module_or_path) {
    if (wasm !== undefined) return wasm;
    if (__wbg_init_promise === undefined) {
        __wbg_init_promise = __wbg_init_once(module_or_path);
        __wbg_init_promise.catch(() => { __wbg_init_promise = undefined; });
    }
    return __wbg_init_promise;
}

async function __wbg_init_once(module_or_path) {

    if (module_or_path !== undefined) {
        if (Object.getPrototypeOf(module_or_path) === Object.prototype) {
            ({module_or_path} = module_or_path)
        } else {
            console.warn('using deprecated parameters for the initialization function; pass a single object instead')
        }
    }

    if (module_or_path === undefined) {
        module_or_path = new URL('rust_engine_bg.wasm', import.meta.url);
    }
    const imports = __wbg_get_imports();

    if (typeof module_or_path === 'string' || (typeof Request === 'function' && module_or_path instanceof Request) || (typeof URL === 'function' && module_or_path instanceof URL)) {
        module_or_path = fetch(module_or_path);
    }

    const { instance, module } = await __wbg_load(await module_or_path, imports);

    return __wbg_finalize_init(instance, module);
}

export { initSync, __wbg_init as default };
