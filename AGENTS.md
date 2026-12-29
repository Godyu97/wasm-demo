# wasm-demo

这是作者用 Rust 和 WebAssembly（WASM）实现小创意的实验项目。每个 Demo 可以独立演进。新增实验时，优先把页面、样式和交互放在自己的目录里，保留其他 Demo 的入口和行为。

## 工作区

所有命令和路径默认相对于仓库根目录。使用根 `package.json` 的 `packageManager` 指定的 pnpm 版本。推荐 Node.js 24、稳定版 Rust 和 wasm-pack 0.15.1。

- `apps/web/` 是 pnpm 工作区中的 `@wasm-demo/web`。Next.js 16 App Router、React 19、TypeScript 和 Three.js 的依赖及配置都在这里。修改依赖时同步根目录 `pnpm-lock.yaml`。
- `apps/android/` 是 Kotlin 和 Compose 工程。Gradle 通过 cargo-ndk 和 UniFFI 构建原生库与绑定。环境配置见 [Android 指南](docs/android.md)。
- `crates/` 下的五个 crate 共用根目录 `Cargo.toml`、`Cargo.lock` 和 `target/`。共享算法在 `core/`，赛车模拟在 `engine/`，联机服务在 `server/`，适配层在 `bindings-wasm/` 和 `bindings-android/`。
- `assets/svg/` 存放共享插图，`assets/moto/` 存放赛车纹理。改动源文件后执行 `pnpm sync:assets` 和 `pnpm sync:assets:check`，连同生成的 Android 矢量图一起提交。Web 专用资源放在 `apps/web/public/`。
- `scripts/` 存放构建辅助脚本，`tests/` 存放 Node 测试和跨端样本。Rust 测试也随各 crate 维护。

## Web 与 WASM

编写代码前阅读 [Web 项目指引](apps/web/AGENTS.md) 和 `apps/web/node_modules/next/dist/docs/` 中的相关 Next.js 指南。注意当前版本的破坏性变化、弃用提示和 CLI 升级提醒。

| 页面 | Rust 源码 | 根目录命令 | 生成目录 | 前端接入 |
| --- | --- | --- | --- | --- |
| 赛车 `/moto` | `crates/engine/src/` | `pnpm build:wasm` | `apps/web/src/generated/engine/` | `apps/web/src/game/simulation.ts` |
| 实验室 `/lab`、竞技场 `/arena` | `crates/core/src/`、`crates/bindings-wasm/src/` | `pnpm build:lab` | `apps/web/src/generated/lab/` | `apps/web/src/lib/wasm.ts` 的 `loadWasm()` |

`wasm-pack` 的 `--out-dir` 相对于对应 crate 解析。修改 Rust 后重新构建受影响的模块，提交生成的 WASM、JavaScript 绑定和 TypeScript 类型。不要手改生成目录。`pnpm dev` 和 `pnpm build` 会同步 Web 资源，WASM 需要单独构建。

## 本地开发

```sh
pnpm install --frozen-lockfile

# 首次配置 Rust 构建环境
rustup target add wasm32-unknown-unknown
cargo install wasm-pack --locked

pnpm build:wasm
pnpm build:lab
pnpm dev
```

仓库已包含两个 WASM 模块。只改前端时安装依赖后可直接运行 `pnpm dev`，默认地址为 http://127.0.0.1:3456。联机服务用 `pnpm dev:server` 启动，证书生成命令为 `pnpm gen:tls:moto`。

## 新增一个 Demo

1. 在 `apps/web/src/app/<slug>/page.tsx` 添加独立页面，共享组件放在 `apps/web/src/components/`。需要浏览器 API 或交互的组件使用 `"use client"`，在挂载后或事件处理函数中初始化 WASM。
2. 跨端算法放在 `crates/core/src/`，在 `crates/bindings-wasm/src/` 接入并通过 `#[wasm_bindgen]` 导出接口。实验室页面通过 `await loadWasm()` 复用已加载的模块。
3. 在浏览器中检查页面加载和交互。修改共享模块时也检查其他使用它的页面。

## 验证

- Web 使用 `pnpm lint` 和 `pnpm build`。需要单独检查类型时运行 `pnpm --filter @wasm-demo/web exec tsc --noEmit`。
- Rust 使用 `cargo test --workspace --locked` 或 `pnpm test:rust`。只测赛车或服务端时运行 `pnpm test:engine` 或 `pnpm test:server`。
- 重建相关 WASM 后，`pnpm test:moto` 运行 `tests/*.test.mjs` 全集。`pnpm test:wasm` 和 `pnpm test:lab` 分别验证赛车绑定和实验室功能。
- Android 使用 `pnpm android:debug` 和 `pnpm test:android`。也可直接执行 `apps/android/gradlew -p apps/android assembleDebug`。
