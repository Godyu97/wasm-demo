# Rust Arcade · Android 原生实验合集

在 Android Studio 打开 `apps/android/` 目录，选择 `app` 运行。应用标识为 `dev.wasmdemo.lab`，最低 Android 8.0（API 26），支持 arm64-v8a 手机和 x86_64 模拟器。原生构建无需 Node.js。媒体处理和单机实验可离线使用，联机赛车连接 `crates/server/` 提供的 WebSocket 服务。

| 入口 | 当前可用操作 | 边界 |
| --- | --- | --- |
| 图片压缩 | 选择 JPEG、PNG 或 WebP，调质量和最大宽度，对比预览与大小，保存或分享 JPEG | 沿用 3200 万像素限制。Android 还限制输入为 64 MiB。JPEG 不保留透明度与 EXIF 元数据 |
| 视频压缩 | 调整最大高度、目标码率、音轨，查看进度、取消、保存或分享 H.264 MP4 | 本地编解码能力决定支持范围。API 26 显示尺寸与大小，API 27 起支持缩略图 |
| 物理实验 | 观察 35 个箱子与球的碰撞，切换失重、引爆、暂停或重开 | 固定场景，未移植网页的自由相机和批量生成面板 |
| 魔法战场 | 左摇杆移动，右侧连击、冲刺、新星、日蚀，展示血量、冷却、击杀、连击 | 固定俯视角，80 个敌人，使用简化的原生模型 |
| 摩托竞速 | 七条赛道支持快速赛和计时挑战，可与七名 AI 对战或回放最佳幽灵。车库支持改色、灯光、武器与调校 | 霓虹杯保留原来三站，每站两圈。网页与原生端分别保存进度 |

摩托竞速的选图卡可左右滑动。富士山、桂林漓江、上海外滩和布鲁克林大桥是参考真实地点设计的虚构闭环。按住方向区移动可改变转向幅度，靠近中点可微调。另一只手可在踏板间滑动。设置中可切换自动油门、左右手布局、灵敏度及引导线。入弯提示根据车速和车辆调校计算，红色表示需要减速。接近建议速度并沿内线压弯可补充 12 点氮气。

设置可切换系统、浅色、深色外观，控制游戏音效与重力感应转向。首页按屏宽分栏，实验页合并介绍和操作。工具页状态由 ViewModel 保持。游戏切后台暂停，返回后点继续。摩托竞速在横竖屏切换导致 Activity 重建时保留当前比赛，点「继续比赛」接着跑。返回车库、退出实验或进程被回收会结束当局。

## 开发环境与命令

本机实测使用 Linux、JDK 25、Gradle Wrapper 9.9.4、AGP 9.0.1、Kotlin Compose 插件 2.3.20、Compose BOM 2026.03.01、compileSdk 和 targetSdk 36、NDK 30.0.16248370、稳定版 Rust 1.100.1、cargo-ndk 4.1.2 和 UniFFI 0.30。Java 字节码目标为 17。版本依据见 [AGP 9.0.1 兼容性表](https://developer.android.com/build/releases/agp-9-0-0-release-notes)、[Gradle JVM 兼容性表](https://docs.gradle.org/current/userguide/compatibility.html) 和 [AGP 内置 Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin)。其他组合需另行验证。

首次下载依赖需要联网。通过 Android Studio SDK Manager 或下列命令准备环境，SDK 路径由 Android Studio 的 local.properties 或 ANDROID_HOME 提供。仓库不保存 SDK 绝对路径、签名密钥和 Android 构建目录。

```sh
sdkmanager "platform-tools" "platforms;android-36" "build-tools;36.0.0" "ndk;30.0.16248370"
rustup target add aarch64-linux-android x86_64-linux-android
cargo install cargo-ndk --version 4.1.2 --locked
adb devices -l

cd apps/android
./gradlew assembleDebug
./gradlew testDebugUnitTest lintDebug
./gradlew connectedDebugAndroidTest
./gradlew assembleRelease
./gradlew installDebug
adb shell am start -n dev.wasmdemo.lab/.MainActivity
```

多台设备连接时，用 `adb -s <序列号> install -r app/build/outputs/apk/debug/app-debug.apk` 和同一序列号启动。Release 产物 `app/build/outputs/apk/release/app-release-unsigned.apk` 未签名。正式分发前需确认包名、应用签名与分发渠道。

在仓库根目录也可用 pnpm 12.14.0 调用同一套构建。

| 命令 | 用途 |
| --- | --- |
| `pnpm build:android:rust` | 生成 Debug Rust 库和 Kotlin 绑定 |
| `pnpm sync:assets`、`pnpm sync:assets:check` | 同步或校验 Web 和 Android 的插图与赛车纹理 |
| `pnpm android:debug`（兼容 `pnpm build:android`）、`pnpm dev:android` | 构建 Debug，或在单设备环境安装并启动 |
| `pnpm test:android`、`pnpm test:android:device` | Kotlin 单测与 lint，连接设备的仪器测试 |
| `pnpm test:rust` | 运行整个 Cargo 工作区的单元测试和集成测试 |
| `pnpm build:lab && pnpm test:lab` | 重建实验室模块，验证图像、物理、战斗绑定与浏览器视频逻辑 |
| `pnpm build:wasm && pnpm test:wasm && pnpm test:engine` | 重建赛车模块，验证内存布局、回放和模拟 |
| `pnpm lint && pnpm build`、`pnpm dev` | Web 静态检查、生产构建和开发服务 |

## 仓库审计与依赖

赛车纹理源文件位于 `assets/moto/`。Gradle 的 `syncMotoTextures` 在构建前把 WebP 复制到 `apps/android/app/src/main/assets/`，保留原有文件名。修改 `assets/svg/art_*.svg` 后执行 `pnpm sync:assets`，将 `apps/android/app/src/main/res/drawable/` 中更新的 VectorDrawable XML 一起提交。

```mermaid
flowchart LR
  subgraph Web
    Lab["/lab · /arena"] --> Load["apps/web/src/lib/wasm.ts"] --> Wasm["crates/bindings-wasm · wasm-bindgen"]
    Moto["/moto"] --> Sim["apps/web/src/game/simulation.ts"] --> Engine["crates/engine · rust-engine"]
  end
  Wasm --> Core["crates/core · lab-core"]
  subgraph Android
    UI["Compose / Navigation"] --> Model["MediaModel"] --> Video["Media3 / MediaCodec"]
    UI --> GL["GLSurfaceView / OpenGL ES"]
    GL --> FFI["crates/bindings-android · UniFFI"]
    Model --> FFI
  end
  Server["crates/server · WebSocket"] --> Engine
  FFI --> Core
  FFI --> Engine
  Core --> Image["image"]
  Core --> Rapier["rapier3d"]
```

五个 crate 共享根目录的 `Cargo.toml`、`Cargo.lock` 和 `target/`。Gradle 在 `crates/bindings-android/` 运行 cargo-ndk，按变体选择 `android-debug`（优化级别 2）或 `android-release`（thin LTO）。两个 wasm-pack 脚本分别使用 `wasm-engine`（优化级别 3）和 `wasm-lab`（优化级别 z），均启用 LTO。Web 构建无需 Android SDK。未来 iOS 可从相同纯 Rust 接口生成 Swift 绑定，另行处理文件授权和渲染。

| 现有实现 | 复用方式 | 平台替换与风险 |
| --- | --- | --- |
| `crates/bindings-wasm/src/image_compress.rs` | 算法与测试移到 `crates/core/src/image_compress.rs`，保留格式探测、Triangle 缩放、质量钳制、JPEG 编码 | Web 将 ImageError 映射为 JsValue，Android 映射为 LabException。大图受解码和缩放临时内存影响 |
| `crates/bindings-wasm/src/physics.rs`、`arena.rs` | 共享 PhysicsWorld 与 Arena，Web 通过薄包装保留同名构造和方法 | Rapier 仅用于物理实验。Arena 自有敌群分区与碰撞规则，原生还读取周围障碍轮廓 |
| `crates/engine/src/` | 直接链接 rlib，保留物理、AI、赛道、战斗、道具、挑战与固定步长 | wasm-bindgen 仅 wasm32 生效，原生从安全切片取样。Web 的裸指针、WebAssembly.Memory 与 Float32Array 留在 Web |
| `apps/web/src/app/lab/`、`apps/web/src/lib/` | 复用压缩契约与样本 | 浏览器 File、Blob、WebCodecs、Worker、MediaRecorder 分别由系统选择器、私有缓存、Media3 和协程替代 |
| `apps/web/src/app/arena/`、`apps/web/src/app/moto/`、`apps/web/src/game/` | 共享数据布局与操作语义 | Android 通过 OpenGL ES 和 Compose 实现场景、输入、音频、存档和 HUD，摩托竞速复用 `assets/moto/` 的 WebP 纹理 |

## 数据流与生命周期

```mermaid
sequenceDiagram
  participant U as 选择器与 Compose
  participant M as MediaModel
  participant R as Rust
  participant S as 系统文件与分享
  U->>M: 选中的 content URI
  M->>M: IO 分块缓存、查尺寸、采样预览
  M->>R: Default 线程调用 compressFile(输入路径, 输出路径, 质量, 最大宽度)
  R->>R: 校验像素、解码、可选缩放、编码
  R-->>M: JPEG 缓存文件或类型化错误
  M-->>U: StateFlow 预览、字节数与变化率
  U->>S: CreateDocument 或带临时读授权的 FileProvider URI
```

- 使用[系统照片选择器](https://developer.android.com/training/data-storage/shared/photo-picker)，无需相册全读或外部存储写入权限。输入按 64 KiB 分块复制。缩略图长边最多约 768 像素。编码前估算内存余量，Rust 再检查像素数。外部 URI 不作为文件系统路径。文件保存在缓存，仅 exports 子目录可分享。取消或失败清理未完成输出，退出移除当前输入，下次处理清理超过一天的缓存。系统仍可能回收缓存，重要结果应主动保存。
- `compress_image(&[u8], u8, u32) -> Result<Vec<u8>, ImageError>` 是共享契约。最大宽度 0 保持原尺寸。Android 通过私有文件路径传递大文件，避免 JNA 重复制整图。预期错误返回 Result，UniFFI 将意外 unwind 转成异常。系统杀进程或原生分配失败不能靠异常捕获完全恢复。
- 视频使用 [Media3 Transformer](https://developer.android.com/media/media3/transformer/getting-started) 的异步导出和进度查询，系统 FrameworkMuxer 写 MP4。自动码率取源总体码率约 60%，保留音频时再扣除 64 kbps，目标限制在 96 至 3000 kbps，可手动调整。文件可能变大，界面按实际字节显示。导出在实验页存活期间运行，退出取消任务。
- Gradle 的 `buildRustDebug/Release` 调 cargo-ndk，`generateDebug/ReleaseBindings` 从相应 arm64 库生成两种 ABI 共用的 Kotlin 代码。源码和产物均由构建任务跟踪，产物位于 `apps/android/app/build/generated/`。JNA 按 ABI 加载 librust_android.so。宿主机绑定工具通过 cli feature 编译。
- 物理和竞技场由渲染器持有 Sandbox、Battle。摩托竞速由导航页面的 `RaceSession` 保留 `MotoRound` 和 Rust `Circuit`，同一时间只允许一个渲染线程推进比赛。重开、返回车库或离开该页面时关闭原生实例。渲染器只在有效的 EGL 上下文中创建、使用和释放 GL 资源，配置变更时先排队释放旧场景。
- 每帧通过 UniFFI 返回小端 Float32 字节数组，Kotlin 复用解码数组。物理每体 7 项，战斗为 12 项头、每敌 4 项及障碍三元组，赛车为 8 项头、8 × 32 项车手状态、拾取物与油迹。赛道与门只在初始化时读取。赛车沿用 Rust 双缓冲，按渲染时间推进 120 Hz 固定步，插值位置，按键边沿独立锁存。暂停清空输入与帧计时基准，保留比赛时间。

## 摩托竞速回归检查

- `pnpm test:android` 覆盖小窗口标签边界、引导线跨圈范围和渲染线程的交接。设备测试中的 `MotoRenderTest` 还覆盖摔车复活、回放、结算和七条赛道各档画质下的远车绘制。
- 快速比赛倒计时按住刹车，起步后保持 10 秒，让多名对手进入远车范围。再在比赛、暂停和回放中旋转屏幕，检查继续后时间和进度是否保留。检查日志中是否出现 `bufferId==0`、GL 错误或 `RivalTagsOverlay` 异常。
- 在仓库根目录运行 `pnpm profile:moto:android <adb序列号> 60`。先进入比赛并完成预热。命令只读取当前游戏 SurfaceView 的 SurfaceFlinger 呈现时间戳，部分系统不提供这组数据。采集期间保持比赛前台运行、刷新率和方向不变。对比时使用同一设备、赛道、输入、画质和实际渲染尺寸，记录 P95、P99 及超过 1.5 个刷新周期的间隔数。HUD 的「模拟」耗时仅计入模拟与状态处理，不含绘制和等待呈现。

## 分阶段实施与 OpenSpec 拆分

下表中的 change 名用于后续独立维护和验收。当前仓库没有待应用的 OpenSpec 变更。工时是同类工作重新实施的粗估，0 至 4 是图片 MVP，5 至 9 可分别演进，10 包含尚未执行的正式发布工作。

| 阶段与 change | 前置、范围与新增依赖 | 验证命令与独立验收 | 风险和回退 | 估算 |
| --- | --- | --- | --- | --- |
| 0 环境审计 | 检查 AGENTS、package.json、Rust 清单、路由、SDK、ABI | `adb devices -l`、`rustup target list --installed`，确认两个目标 | 无设备时先运行宿主机测试 | 0.5 天 |
| 1 extract-shared-rust-core | 0，抽离 lab-core，调整 rust-wasm、rust-engine，保留 image 和 Rapier | `pnpm test:rust` 和两个 WASM 构建及测试，原入口与布局不变 | 对比锁文件和样本，异常时恢复原适配层 | 1–2 天 |
| 2 init-android-native-app | 0，apps/android/app，Compose、Material 3、Navigation、Lifecycle | `./gradlew assembleDebug`，首页可打开与返回 | 固定 Wrapper 与 SDK 组合 | 1 天 |
| 3 integrate-rust-android | 1、2，rust-android、Gradle、NDK、UniFFI、JNA | `pnpm build:android:rust`，两种 ABI 可加载调用 | 校验动态库、生成器与绑定版本，按变体重建 | 1–2 天 |
| 4 add-android-image-compressor | 3，MediaModel、MediaScreen、FileProvider，系统文件契约 | `pnpm test:android:device`，三种输入字节一致，错误可恢复，能保存与分享 | 采样、限流、拒绝内存不足输入 | 2–3 天 |
| 5 add-android-experiment-home | 2，MainActivity、Art、偏好设置 | `pnpm dev:android`，浅深色切换、返回、旋转、宽屏分栏 | 小屏滚动，隐藏未完成入口 | 1 天 |
| 6 add-android-video-compressor | 4、5，Video.kt、Media3 | 设备测试验证 MP4、保留与移除音轨，手动取消重试 | 硬编兼容性差时降低分辨率，保留原文件 | 2–4 天 |
| 7 add-android-3d-renderer | 3、5，Graphics、Scenes、GameRenderer、OpenGL ES | 设备测试和手动引爆，验证球体下落、失重和暂停 | 降低物体数与绘制次数 | 2–4 天 |
| 8 port-arena-to-android | 7，Battle、GameScreen 与共享战斗模块 | 设备测试和手动摇杆、技能、冷却、重开 | 大敌群先限制数量，复查状态布局 | 2–4 天 |
| 9 port-moto-to-android | 7，Circuit、rust-engine、安全快照、触控与传感器 | `pnpm test:rust` 和设备测试，验证三条赛道数据、单圈竞速、输入与暂停 | 先简化场景，保留固定步长，倾斜可关闭 | 4–8 天 |
| 10 验收与发布 | 4–9，tests/media、androidTest、签名与性能基线 | `./gradlew clean assembleDebug assembleRelease testDebugUnitTest lintDebug`，再跑设备测试 | 未验证的商店分发保持关闭，发布前实测低端机与长时功耗 | 2–5 天 |

## 验收记录与后续

- Web 端完成两个 wasm-pack 构建、lint、Next 生产构建、赛车绑定 5 项、实验室与视频 13 项。Chrome 检查了图片压缩、生成球体与爆炸、Arena 场景和 Moto 起跑倒计时。共享 Rust、原生适配和引擎分别通过 7、1、14 项单测。
- Android 干净构建通过，3 项 JVM 测试通过。Android lint 无错误，仍有版本、备份配置及 ABI 静态分析警告。APK 中已检查 arm64-v8a 和 x86_64。Debug 签名校验和 Release ZIP 对齐检查通过。
- 三星 SM-A5360 与 Pixel 8 API 36 模拟器分别通过 5 项仪器测试。测试用 `tests/media/` 的合成素材，质量 80、宽度 48 的三种输入逐字节摘要与 WASM 一致。另测损坏文件、4000 × 3000 图片采样和缩至 640 × 480、视频有声与静音、三套原生模拟。超过 3200 万像素用构造的 JPEG 尺寸头在 Rust 测试中验证。
- 真机将 44,941 字节 WebM 缩到 144p，保留音轨输出 28,946 字节，静音输出 27,656 字节。真机 300 次 Moto 模拟调用与快照解码约 203 ms，未包括绘制。真机点按油门观察到加速，模拟器验证后台暂停、继续、切换深色、保存到 Downloads 和打开系统分享面板，未向第三方发送文件。单次结果不代表持续帧率、功耗或所有设备的压缩率。
- 发布前还需在 API 26、平板、低内存及不同编码器设备上做长视频、取消重试、极限图片、旋转和热稳定性测试。确认正式包名、渠道和签名后再发布。若要求 Web 游戏全功能对齐，可单独规划赛事进度、资源管线与更完整的渲染。
- 新实验先在共享 crate 增加可测算法，分别添加 Web 与原生适配，最后在 Experiment、Art 和导航分支加入可运行页面。仅依赖系统媒体能力的功能可以留在平台侧。
