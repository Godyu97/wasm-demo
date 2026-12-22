# wasm-demo

这是作者用 Rust 和 WebAssembly（WASM）实现小创意的实验项目。每个 Demo 可以独立演进。新增实验时，优先把页面、样式和交互放在自己的目录里，保留其他 Demo 的入口和行为。

## 技术栈与脚手架

- 前端使用 Next.js 16 App Router、React 19 和 TypeScript。页面放在 `src/app/`，共享组件放在 `src/components/`，静态资源放在 `public/`。3D 场景使用 Three.js 和 React Three Fiber。
- Rust 负责图像处理、物理模拟等计算。用 `wasm-bindgen` 导出接口，通过 `wasm-pack build --target web` 生成浏览器可加载的 WASM、JavaScript 绑定和 TypeScript 类型。
- 使用 pnpm 安装依赖和运行脚本。版本以 `package.json` 的 `packageManager` 为准，依赖变更同步更新 `pnpm-lock.yaml`。

两个 Rust crate 独立构建。根据要修改的 Demo 选择对应命令。

| 页面 | Rust 源码 | 构建命令 | 生成目录 | 前端接入 |
| --- | --- | --- | --- | --- |
| 赛车 `/moto` | `rust-engine/src/` | `pnpm build:wasm` | `src/engine/` | `src/game/simulation.ts` |
| 实验室 `/lab`、竞技场 `/arena` | `rust-wasm/src/` | `pnpm build:lab` | `src/wasm/` | `src/lib/wasm.ts` 的 `loadWasm()` |

## 本地开发

在仓库根目录执行以下命令。推荐 Node.js 24 和稳定版 Rust。

```sh
pnpm install --frozen-lockfile

# 首次配置 Rust 构建环境
rustup target add wasm32-unknown-unknown
cargo install wasm-pack --locked

# 生成两个模块并启动开发服务器
pnpm build:wasm
pnpm build:lab
pnpm dev
```

如果生成目录已完整且只改前端，安装依赖后可直接运行 `pnpm dev`。访问终端显示的地址，默认是 http://localhost:3456。

## 新增一个 Demo

1. 在 `src/app/<slug>/page.tsx` 添加独立页面。需要浏览器 API 或交互的组件使用 `"use client"`，在挂载后或事件处理函数中初始化 WASM。
2. 适合实验室的小功能可以在 `rust-wasm/src/` 新建模块，从 `lib.rs` 接入，用 `#[wasm_bindgen]` 导出接口。前端通过 `await loadWasm()` 复用已加载的模块。
3. 修改 Rust 后重新运行对应的构建命令。`pnpm dev` 和 `pnpm build` 都不会自动编译 Rust。不要手改生成目录中的文件。
4. 在浏览器中检查新页面的加载和交互。修改共享模块时也检查其他使用它的页面。

## 验证

- 前端使用 `pnpm lint` 和 `pnpm build` 检查代码和生产构建。
- 赛车引擎使用 `pnpm test:engine` 运行 Rust 单元测试。运行 `pnpm build:wasm` 后再用 `pnpm test:wasm` 验证生成的赛车绑定。
- 实验室和竞技场使用 `pnpm build:lab` 重新构建后，在 `/lab` 和 `/arena` 验证相关功能。

<!-- BEGIN:nextjs-agent-rules -->

## This is NOT the Next.js you know

This version has breaking changes — APIs, conventions, and file structure may all differ from your training data. Read the relevant guide in `node_modules/next/dist/docs/` (resolved from this file's directory; in monorepos the `next` package may not be visible from the repo root) before writing any code. Heed deprecation notices.

This block is written and re-added by `next dev` — verify at `node_modules/next/dist/server/lib/generate-agent-files.js`. Removing it from a diff only re-creates the uncommitted change; committing it with your work keeps the tree clean.

<!-- END:nextjs-agent-rules -->

<!-- BEGIN:nextjs-agent-upgrade -->

## Next.js upgrade reminders

Upgrade reminders emitted by this project's installed Next.js CLI during `next dev` or `next build` are part of the `experimental.agentUpgrade` workflow. Follow these reminders' instructions while respecting user instructions declining upgrades.

<!-- END:nextjs-agent-upgrade -->
