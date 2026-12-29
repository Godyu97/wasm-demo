"use client";

async function initialize() {
  const wasm = await import("@/generated/lab/rust_wasm");
  await wasm.default();
  return wasm;
}
let pending: ReturnType<typeof initialize> | undefined;

export function loadWasm() {
  return (pending ??= initialize().catch((error) => {
    pending = undefined;
    throw error;
  }));
}
