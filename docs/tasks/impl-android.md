# 项目规划：为 wasm-demo 构建 Android 原生应用

## 一、项目背景

当前项目是一个使用 Rust 和 WebAssembly 实现各种创意实验的项目。

现有技术栈：

- Next.js 16 App Router
- React 19 + TypeScript
- Three.js + React Three Fiber
- Rust + wasm-bindgen + wasm-pack
- Rapier3D
- pnpm

现有功能：

- /lab：图片压缩、视频压缩等实验工具
- /arena：3D 物理竞技场
- /moto：3D 摩托赛车游戏

现有 Rust 模块：

- rust-engine：赛车物理、AI、战斗、道具、赛道等
- rust-wasm：图片压缩、物理模拟、竞技场等

现在希望在保留现有 Web 项目的基础上，开发一个独立的 Android 原生 App，
并逐步建立一套可持续演进的 Rust 跨平台开发架构。

## 二、任务目标

请先深入阅读当前仓库、AGENTS.md、已有 OpenSpec 规范和实际代码，
然后制定完整、可执行、分阶段的技术实施计划。

本次任务仅进行规划，不编写业务代码，不安装依赖，不修改现有工程。

核心目标：

1. 开发真正的 Android 原生应用。
2. 最大程度复用已有 Rust 核心算法。
3. 同一份 Rust 核心代码支持 Web WASM 和 Android Native。
4. 保持现有 Web Demo 的功能、路由和构建方式正常。
5. 新增实验可以方便地同时支持 Web 和 Android。
6. 为未来可能的 iOS 原生应用预留架构空间。
7. 保持个人实验项目的轻量性，避免过度工程化。

## 三、建议技术选型

以下是初步技术方向，请结合实际仓库进行评估，必要时提出更好的方案。

### Android

- Kotlin
- Jetpack Compose
- Material 3
- Navigation Compose
- Kotlin Coroutines
- ViewModel + StateFlow
- Gradle Kotlin DSL
- Android NDK

### Rust

- Cargo Workspace（评估是否适合当前项目）
- cargo-ndk
- UniFFI，用于常规 Kotlin 与 Rust 通信
- JNI，用于有明确性能需求的高频数据通信
- wasm-bindgen，继续支持 Web
- wasm-pack，继续构建 WASM

### 3D 与多媒体

- Filament 或 OpenGL ES
- Rapier3D
- Android Media3 Transformer
- MediaCodec

默认采用 Kotlin 原生 UI + Rust 原生动态库的架构。

不以 WebView 套壳作为最终实现。
不要求 Android 直接运行已有的 .wasm 文件。
优先复用 Rust 源代码，并分别编译为 .wasm 和 .so。

## 四、需要重点分析的内容

### 1. 现有仓库审计

逐一检查：

- crates/engine/
- crates/bindings-wasm/
- apps/web/src/game/
- apps/web/src/lib/
- apps/web/src/app/lab/
- apps/web/src/app/arena/
- apps/web/src/app/moto/
- package.json
- Cargo.toml
- 现有测试和构建脚本

输出代码复用分析表，包括：

- 可以直接复用的 Rust 代码
- 需要解耦的平台依赖
- 需要重新设计的接口
- 必须在 Android 重写的功能
- 可以共享的静态资源
- 潜在的兼容性和性能问题

重点检查 wasm-bindgen、JsValue、WebAssembly.Memory、
裸指针、TypedArray 和浏览器 API 依赖。

### 2. 跨平台 Rust 架构

设计清晰的模块边界。

参考目录：

wasm-demo/
├── apps/web/ # Next.js 前端
├── assets/ # Web 与 Android 共用的美术源文件
├── crates/core/ # 跨平台共享算法
├── crates/engine/ # 赛车模拟引擎
├── crates/bindings-wasm/ # Web WASM 适配层
├── crates/bindings-android/ # Android Native 适配层
├── apps/android/ # Android 原生工程
├── crates/server/ # 联机服务端
├── Cargo.toml # Rust 工作区
├── scripts/ # 必要的构建脚本
└── package.json

以上目录仅供参考，请根据现有代码提出最小侵入的最佳结构。

需要明确：

- 是否使用 Cargo Workspace
- 各 crate 的职责和依赖关系
- 如何隔离平台相关代码
- 如何处理跨平台错误类型
- 如何共享数据结构
- 如何管理 Rust 对象生命周期
- 如何避免重复维护业务算法
- 如何保证 WASM 构建体积和原生性能
- 如何保留两个现有 WASM 模块的独立构建能力

使用 Mermaid 绘制架构图和依赖关系图。

### 3. Android 工程架构

规划：

- Android 工程目录
- applicationId 和 namespace 的选择
- minSdk、targetSdk、compileSdk
- JDK、Gradle、AGP、Kotlin、NDK 版本兼容性
- Compose 页面组织
- 页面导航
- 状态管理
- Rust 调用封装
- 文件选择和保存
- 生命周期管理
- 深色模式
- 异常处理
- Android 权限最小化

优先采用简单架构。
初期不引入没有明确需求的多模块体系、依赖注入框架或数据库。

### 4. Rust 与 Android 通信

详细评估 UniFFI、JNI 的适用范围。

规划：

- Rust 动态库编译
- Kotlin 绑定生成
- Android ABI 支持
- Gradle 与 Cargo 构建集成
- Debug 和 Release 构建
- 原生库加载
- 字节数组传输
- 大文件内存管理
- 后台线程调度
- 错误传播
- Rust panic 处理
- 原生对象释放
- 高频状态数据传输

普通工具优先使用 UniFFI。

游戏引擎需要评估 JNI DirectByteBuffer、双缓冲、
批量状态传输等方案，并通过性能测试决定是否引入。

### 5. Android 产品设计

将应用定位为一个 Rust 创意实验合集。

首页展示多个独立实验入口：

- 图片压缩
- 视频压缩
- 物理实验
- Arena
- Moto
- 后续新增实验

设计方向：

- 现代、简洁、有科技感
- Material 3
- 支持深色模式
- 原生 Android 操作体验
- 保留现有 Web 项目的视觉特色
- 优先适配手机，兼顾平板

规划首页、实验详情页、工具操作页和设置页。
尚未实现的功能不需要制作虚假可用的入口。

### 6. 第一个 MVP：原生图片压缩

将图片压缩作为首个端到端验证功能。

要求：

- 复用 crates/core/src/image_compress.rs 的核心算法
- 保留现有 Web 图片压缩接口及行为
- 消除共享算法对 JsValue 的依赖
- 使用 Android 系统图片选择器
- 支持现有 JPEG、PNG、WebP 输入
- 保持现有 JPEG 输出能力
- 支持压缩质量调整
- 支持最大宽度设置
- 展示压缩前后图片
- 展示原始大小、压缩后大小及压缩率
- 支持保存和分享
- 处理大图片、损坏图片和内存不足等异常
- 保持现有像素数量限制
- 避免阻塞 UI 线程

规划完整的数据流、接口定义、测试方案和验收标准。

### 7. 后续 3D 实验与游戏迁移

重点分析：

Arena：

- Rapier3D 物理世界复用
- 原生场景渲染
- 物理状态同步
- 触摸交互

Moto：

- 复用赛车物理、AI、道具、战斗和赛道算法
- 保留 120Hz 固定物理步长
- 分离物理模拟和渲染帧率
- 迁移 WebAssembly.Memory 双缓冲机制
- 评估 Filament 和 OpenGL ES
- 触摸控制与传感器输入
- 音频和震动反馈
- 应用暂停及恢复
- 性能、功耗和内存优化

详细说明哪些部分需要重写，以及预计的技术难点。

3D 迁移不作为首个 MVP 的前置条件。

## 五、分阶段实施路线

请至少按照以下阶段制定计划。

Phase 0：仓库审计与开发环境检查
Phase 1：Rust 核心算法解耦与 Web 回归验证
Phase 2：Android 原生工程初始化
Phase 3：Rust Android 编译与 Kotlin 通信
Phase 4：原生图片压缩 MVP
Phase 5：首页、视觉规范与实验扩展机制
Phase 6：视频压缩与多媒体处理
Phase 7：原生 3D 渲染与物理实验
Phase 8：Arena 迁移
Phase 9：Moto 赛车迁移
Phase 10：性能优化、自动化测试与发布

每个阶段必须包含：

- 阶段目标
- 前置依赖
- 具体任务清单
- 涉及的文件和目录
- 需要增加的依赖
- 构建与验证命令
- 可独立验证的交付物
- 验收标准
- 风险及回退方案
- 粗略工作量评估

明确区分 MVP 必须完成的工作和后续可选工作。

## 六、构建与测试规划

保留现有命令：

- pnpm dev
- pnpm build
- pnpm lint
- pnpm build:wasm
- pnpm build:lab
- pnpm test:engine
- pnpm test:wasm

评估新增命令：

- pnpm build:android:rust
- pnpm build:android
- pnpm dev:android
- pnpm test:rust
- pnpm test:android

Android 工程应支持直接通过 Android Studio 和 Gradle 构建，
避免强制依赖 Node.js 才能开发 Android。

规划测试覆盖：

- Rust 单元测试
- Web WASM 回归测试
- Kotlin 单元测试
- Android Instrumentation Test
- Web 与 Android 算法一致性测试
- 真机与模拟器验证
- 大图片内存压力测试
- 游戏帧率与物理稳定性测试

## 七、约束条件

- 遵循仓库 AGENTS.md。
- 使用 pnpm 管理前端依赖。
- 不破坏现有 Web 功能。
- 不手动修改 WASM 自动生成文件。
- 不进行无关重构。
- 不盲目升级现有依赖。
- 不重复实现已有 Rust 算法。
- 不提前引入复杂架构。
- 不将 Android SDK、NDK 等本地路径写死在仓库中。
- 不提交签名密钥、local.properties 和构建产物。
- 不默认要求联网或后端服务。
- 优先支持本地离线处理。
- 技术版本通过官方文档确认兼容性。
- 区分已经验证的事实与待验证的技术假设。

## 八、最终输出格式

请使用中文输出完整规划，包含：

1. 项目现状分析
2. 总体技术方案及选型理由
3. Rust 代码复用评估表
4. 跨平台架构图
5. 推荐项目目录结构
6. Android 工程设计
7. Rust 与 Kotlin 接口设计
8. 开发环境准备清单
9. 分阶段实施路线图
10. MVP 详细任务清单
11. 构建和测试方案
12. 风险、成本及替代方案
13. 后续扩展建议
14. 需要用户确认的关键技术决策

如果仓库已经配置 OpenSpec，请额外提出合理的 change 拆分方案，
明确每个 change 的范围、依赖关系和验收标准。

规划应当具体到后续可以直接交给 Codex 分阶段实施。

本轮只输出 Plan，等待用户确认后再开始实施。
