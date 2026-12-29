# Wasm Lab

Next.js App Router、TypeScript 和 Tailwind CSS 构建的浏览器端实验室。图片处理和物理计算使用 Rust WebAssembly 模块，视频压缩使用浏览器的媒体接口。文件均在本机处理。

## 快速运行

推荐 Node.js 24 和 pnpm 12.14.0。使用支持 WebAssembly 的现代浏览器，3D 页面还需要 WebGL 2。仓库已提交 `apps/web/src/generated/lab/`，只运行前端时可以直接执行以下命令。

```bash
pnpm install --frozen-lockfile
pnpm run dev
```

开发和生产服务均监听 `127.0.0.1`，默认端口为 3456。本机访问 [localhost:3456/lab](http://localhost:3456/lab)。端口占用时，可用 `pnpm dev --port 3460` 或 `pnpm start --port 3460` 指定其他端口。

## 重建 Wasm

使用 rustup 管理的稳定版 Rust 和 Cargo。本项目验证环境为 Rust 1.100.1、wasm-pack 0.15.1。首次配置时安装编译目标和 wasm-pack。

```bash
rustup target add wasm32-unknown-unknown
cargo install wasm-pack --locked
pnpm run build:lab
```

图片、物理和战斗算法位于 `crates/core/src/`，与 [Android 应用](android.md) 共享。`crates/bindings-wasm/src/` 负责浏览器绑定。修改任一目录后重新执行 `pnpm run build:lab`。脚本从 `crates/bindings-wasm/` 使用 `wasm-lab` 编译配置，输出到 `apps/web/src/generated/lab/`。请将 Rust 源码和更新后的前端绑定、类型声明及二进制文件一同提交。

## 功能

- **图片压缩**　拖放或选择 PNG、JPEG、WebP，调整质量（10–100）和最大宽度（原尺寸、1920 或 1280 像素）。使用 Triangle 滤波等比缩小，避免放大小图。压缩后可以比较预览、文件大小和体积变化，下载 JPEG。耗时仅统计 Wasm 函数调用，排除初始化和读取文件的时间。
- **图片限制**　Rust 解码前检查 3200 万像素上限。JPEG 输出会丢弃透明通道，部分输入转换后体积可能增加。压缩在浏览器主线程同步执行，处理大图时界面可能短暂停顿。
- **视频压缩**　在同一位置选择或拖入 MP4、M4V、MOV、WebM 或 MKV，页面会自动切换设置。默认画质 60%，分辨率上限 1080p，可选 720p 或原尺寸。横竖屏均按比例缩小，小视频不会放大。默认保留主音轨，可取消勾选「保留声音」导出静音视频。支持取消、对比播放和下载。
- **视频限制**　支持的输入编码取决于浏览器。仅处理主视频和可选的主音轨，不保留附加音轨或字幕。画质滑块控制目标码率，百分比不代表压缩后的文件大小。码率很低或很短的视频可能变大。视频耗时从点击开始到生成可下载文件，包含模块加载时间。
- **3D 物理**　拖动视角，滚轮缩放。点击添加立方体或球体，批量掉落每次添加 20 个刚体。尝试在叠塔中心触发爆炸，或将重力拉到零再生成球体。重置清空动态刚体并保留当前重力。左上角显示动态刚体数量和实时 FPS。

## 视频处理路径

普通 HTTP 可直接压缩。页面按浏览器实际开放的接口选择处理方式，无需配置证书。

- 浏览器提供 [WebCodecs](https://developer.mozilla.org/en-US/docs/Web/API/WebCodecs_API) 时，在独立 Worker 中按源视频配置探测硬件解码，按目标尺寸和码率分别探测 H.264、VP8、VP9 硬件编码。两端独立选择，支持硬解配软件编码，也支持软件解码配硬件编码。优先使用硬件，同等条件下优先选择能直接复制音轨的格式。无需缩放或调整方向时，直接把解码帧交给编码器。
- 页面分别显示解码和编码的[加速偏好](https://www.w3.org/TR/webcodecs/#hardware-acceleration)，实际执行方式由浏览器决定。如果初始化或处理中途失败，会保留可用一端的设置，更换失败端的配置并从头重试。硬件不可用时优先尝试软件，浏览器不支持指定软件时由浏览器自动选择。
- 局域网 HTTP 等环境通常不提供 [VideoEncoder](https://developer.mozilla.org/en-US/docs/Web/API/VideoEncoder)。接口不可用或 WebCodecs 方案均失败时，自动通过 [MediaRecorder](https://developer.mozilla.org/en-US/docs/Web/API/MediaRecorder) 在本地按播放速度编码。原尺寸优先直接读取视频流，需要缩放时通过画布逐帧绘制。切到后台时自动暂停，恢复前台后继续。设备繁忙时可能掉帧，输出时长可能有少量偏差。

两条路径均按需加载 [Mediabunny](https://mediabunny.dev/guide/converting-media-files)，按块读取源文件并写入输出。根据音轨和编码器选择 MP4 或 WebM，尽可能直接复制 AAC、Opus 或 Vorbis 音轨。浏览器无法保留音轨时会提示用户。处理视频不需要服务器安装 FFmpeg。

## 实现与验证

`apps/web/src/lib/wasm.ts` 缓存初始化 Promise，客户端在挂载或交互时加载，失败可重试。`apps/web/src/components/PhysicsDemo.tsx` 通过 Three.js 渲染，以 1/60 秒固定步长推进 Rapier3D，每帧按创建顺序读取一次位姿数组。每个刚体占用七个浮点数，依次为位置和四元数（x, y, z, qx, qy, qz, qw）。切换到媒体压缩页会停止动画并释放 3D 资源。

```bash
cargo test -p lab-core
pnpm run build:lab
pnpm test:lab
pnpm --filter @wasm-demo/web exec tsc --noEmit
pnpm run lint
pnpm run build
pnpm start
```

Rust 测试覆盖三种输入格式、等比缩放、JPEG 输出、地面碰撞、位姿顺序、冲量与重置。生产服务默认监听 3456 端口，启动前请停止占用同一端口的开发服务。

视频单元测试覆盖软硬件编解码组合、探测异常、运行时回退、横竖屏尺寸、码率和分块写入时的文件头更新。浏览器验证时，分别通过 localhost 和局域网 HTTP 地址打开 `/lab`，使用带声音的 MP4、竖屏 MOV、WebM 测试压缩、取消后重试、静音、下载和拖动播放进度条。

## 魔法战场

从 [实验室](http://localhost:3456/lab) 点击「魔法战场」或打开 [本地游戏页面](http://localhost:3456/arena)。这是原创第三人称无尽战斗演示，三个区域按地图格循环生成。场景加载完毕后移动或施法即可开始，无需剧情或任务。敌人能穿过建筑，角色在地面移动，闪现可越过障碍。

| 操作 | 效果 |
| --- | --- |
| WASD、触屏摇杆 | 相对镜头移动 |
| 拖动场景、左右方向键 | 旋转视角 |
| 按住左键或 J | 连续攻击最近的敌群 |
| 空格或左 Shift | 向移动方向闪现，短暂无敌 |
| E | 近身范围攻击 |
| Q | 大范围清场 |
| Esc | 暂停或继续，可在暂停界面重新开始 |

触屏可按住右下角技能按钮。击杀恢复生命，连续 3 秒没有击杀会中断连击。音效默认关闭，通过左上角按钮开启。

### 测试 Wasm 负载

在生产构建中进入战斗，右上角依次切换 50、200、600、1200 四档魔物上限，保持相同视角和操作进行比较。实时数量暂时低于上限是因为被击败的魔物需要等待重生。开战前没有追踪和伤害计算，不适合作为战斗基准。

- FPS 是约半秒内的浏览器平均帧率，受分辨率、GPU 和浏览器影响。
- WASM 显示同一时间窗内每次 Arena.tick 调用的平均毫秒数，含 Rust 更新、空间网格避让、伤害判定和位姿数组传输。它不含 Three.js 绘制时间。浏览器计时精度有限，低负载时读数会波动。
- Rust 更新全部魔物，Three.js 只将镜头可见的魔物加入实例化绘制。切页时释放 Arena、GPU 资源和音频上下文。
