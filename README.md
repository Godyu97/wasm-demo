# Wasm Lab

Next.js App Router、TypeScript 和 Tailwind CSS 构建的浏览器端实验室。三个演示共用一个 Rust WebAssembly 模块。图片处理和物理计算均在本机完成。

## 快速运行

推荐 Node.js 24 和 pnpm 12.14.0。使用支持 WebAssembly 的现代浏览器，3D 页面还需要 WebGL 2。仓库已提交 `src/wasm/`，只运行前端时可以直接执行以下命令。

```bash
pnpm install --frozen-lockfile
pnpm run dev
```

开发和生产服务均监听 `0.0.0.0`，默认端口为 3000。本机访问 [localhost:3000](http://localhost:3000)。同一局域网内可通过主机 IP 访问。端口占用时，可用 `pnpm dev --port 3456` 或 `pnpm start --port 3456` 指定其他端口。

## 重建 Wasm

使用 rustup 管理的稳定版 Rust 和 Cargo。本项目验证环境为 Rust 1.100.1、wasm-pack 0.15.1。首次配置时安装编译目标和 wasm-pack。

```bash
rustup target add wasm32-unknown-unknown
cargo install wasm-pack --locked
pnpm run build:wasm
```

修改 `rust-wasm/src/` 后重新执行 `pnpm run build:wasm`。脚本使用 `wasm-pack build rust-wasm --target web --out-dir ../src/wasm`，自动移除生成目录内的 `.gitignore`。请将 Rust 源码和更新后的前端绑定、类型声明及二进制文件一同提交。

## 功能

- **图片压缩**　拖放或选择 PNG、JPEG、WebP，调整质量（10–100）和最大宽度（原尺寸、1920 或 1280 像素）。使用 Triangle 滤波等比缩小，避免放大小图。压缩后可以比较预览、文件大小和体积变化，下载 JPEG。耗时仅统计 Wasm 函数调用，排除初始化和读取文件的时间。
- **图片限制**　Rust 解码前检查 3200 万像素上限。JPEG 输出会丢弃透明通道，部分输入转换后体积可能增加。压缩在浏览器主线程同步执行，处理大图时界面可能短暂停顿。
- **3D 物理**　拖动视角，滚轮缩放。点击添加立方体或球体，批量掉落每次添加 20 个刚体。尝试在叠塔中心触发爆炸，或将重力拉到零再生成球体。重置清空动态刚体并保留当前重力。左上角显示动态刚体数量和实时 FPS。

## 实现与验证

`src/lib/wasm.ts` 缓存初始化 Promise，客户端在挂载或交互时加载，失败可重试。`src/components/PhysicsDemo.tsx` 通过 Three.js 渲染，以 1/60 秒固定步长推进 Rapier3D，每帧按创建顺序读取一次位姿数组。每个刚体占用七个浮点数，依次为位置和四元数（x, y, z, qx, qy, qz, qw）。切换到图片页会停止动画并释放 3D 资源。

```bash
(cd rust-wasm && cargo check && cargo test)
pnpm run build:wasm
pnpm exec tsc --noEmit
pnpm run lint
pnpm run build
pnpm start
```

Rust 测试覆盖三种输入格式、等比缩放、JPEG 输出、地面碰撞、位姿顺序、冲量与重置。生产服务默认监听 3000 端口，启动前请停止占用同一端口的开发服务。

## 魔法战场

从首页点击「魔法战场」或打开 [本地游戏页面](http://localhost:3000/arena)。这是原创第三人称无尽战斗演示，三个区域按地图格循环生成。场景加载完毕后移动或施法即可开始，无需剧情或任务。敌人能穿过建筑，角色在地面移动，闪现可越过障碍。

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
