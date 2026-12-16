# Wasm Lab

Next.js App Router、TypeScript 和 Tailwind CSS 构建的浏览器端实验室。图片处理和物理计算使用 Rust WebAssembly 模块，视频压缩使用浏览器的媒体接口。文件均在本机处理。

## 功能

- **图片压缩**　拖放或选择 PNG、JPEG、WebP，调整质量（10–100）和最大宽度（原尺寸、1920 或 1280 像素）。使用 Triangle 滤波等比缩小，避免放大小图。压缩后可以比较预览、文件大小和体积变化，下载 JPEG。耗时仅统计 Wasm 函数调用，排除初始化和读取文件的时间。
- **图片限制**　Rust 解码前检查 3200 万像素上限。JPEG 输出会丢弃透明通道，部分输入转换后体积可能增加。压缩在浏览器主线程同步执行，处理大图时界面可能短暂停顿。
- **视频压缩**　在同一位置选择或拖入 MP4、M4V、MOV、WebM 或 MKV，页面会自动切换设置。默认画质 60%，分辨率上限 1080p，可选 720p 或原尺寸。横竖屏均按比例缩小，小视频不会放大。默认保留主音轨，可取消勾选「保留声音」导出静音视频。支持取消、对比播放和下载。
- **视频限制**　支持的输入编码取决于浏览器。仅处理主视频和可选的主音轨，不保留附加音轨或字幕。画质滑块控制目标码率，百分比不代表压缩后的文件大小。码率很低或很短的视频可能变大。视频耗时从点击开始到生成可下载文件，包含模块加载时间。

## 视频处理路径

普通 HTTP 可直接压缩。页面按浏览器实际开放的接口选择处理方式，无需配置证书。

- 浏览器提供 [WebCodecs](https://developer.mozilla.org/en-US/docs/Web/API/WebCodecs_API) 时，在独立 Worker 中按源视频配置探测硬件解码，按目标尺寸和码率分别探测 H.264、VP8、VP9 硬件编码。两端独立选择，支持硬解配软件编码，也支持软件解码配硬件编码。优先使用硬件，同等条件下优先选择能直接复制音轨的格式。无需缩放或调整方向时，直接把解码帧交给编码器。
- 页面分别显示解码和编码的[加速偏好](https://www.w3.org/TR/webcodecs/#hardware-acceleration)，实际执行方式由浏览器决定。如果初始化或处理中途失败，会保留可用一端的设置，更换失败端的配置并从头重试。硬件不可用时优先尝试软件，浏览器不支持指定软件时由浏览器自动选择。
- 局域网 HTTP 等环境通常不提供 [VideoEncoder](https://developer.mozilla.org/en-US/docs/Web/API/VideoEncoder)。接口不可用或 WebCodecs 方案均失败时，自动通过 [MediaRecorder](https://developer.mozilla.org/en-US/docs/Web/API/MediaRecorder) 在本地按播放速度编码。原尺寸优先直接读取视频流，需要缩放时通过画布逐帧绘制。切到后台时自动暂停，恢复前台后继续。设备繁忙时可能掉帧，输出时长可能有少量偏差。

两条路径均按需加载 [Mediabunny](https://mediabunny.dev/guide/converting-media-files)，按块读取源文件并写入输出。根据音轨和编码器选择 MP4 或 WebM，尽可能直接复制 AAC、Opus 或 Vorbis 音轨。浏览器无法保留音轨时会提示用户。处理视频不需要服务器安装 FFmpeg。

## 实现与验证

```bash
pnpm exec node --test tests/video.test.mjs
```

视频单元测试覆盖软硬件编解码组合、探测异常、运行时回退、横竖屏尺寸、码率和分块写入时的文件头更新。浏览器验证时，分别通过 localhost 和局域网 HTTP 地址打开 `/lab`，使用带声音的 MP4、竖屏 MOV、WebM 测试压缩、取消后重试、静音、下载和拖动播放进度条。
