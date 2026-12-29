# 项目上下文

使用此目录的 OpenSpec 技能时，从仓库根目录运行命令。目录分工和验证步骤见 [AGENTS.md](../../AGENTS.md)，Web 约定见 [apps/web/AGENTS.md](../../apps/web/AGENTS.md)。

- `crates/engine/` 经 `pnpm build:wasm` 生成 `apps/web/src/generated/engine/`。
- `crates/core/` 与 `crates/bindings-wasm/` 经 `pnpm build:lab` 生成 `apps/web/src/generated/lab/`。
- `apps/android/` 通过 `pnpm android:debug` 构建 `crates/bindings-android/` 和原生应用。
- 共享美术源文件位于 `assets/`，用 `pnpm sync:assets` 更新两端。
