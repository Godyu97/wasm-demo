# MotoRush 美术方案与资源清单

## 希望玩家先看见什么

在车库，第一眼看清车的姿态，转动车身后再发现轮胎字样和制动盘孔。在比赛中，目光能从自己的车尾沿着车道线落到前车和下一个弯道。以这两种观看距离来决定细节的大小、亮度和位置。

- **轮廓有速度感。** 参考 [Ducati Panigale V2 的工业设计](https://assets.ctfassets.net/clq26mi142tw/AKIlifJPuuT1ezIfL28f5/351171b954bd0a621f6e29b928da7c20/Brochure_Panigale_V2_MY25_ENG.pdf#page=6)，观察前罩、油箱、座垫和短尾之间的高低关系。为 VOLT R7 构造独立曲面，前灯压低，尾部收窄上扬。整流罩的斜线沿车身走向延伸，07 号贯穿车库、车侧和骑手后背。
- **能看出材料的区别。** 车漆有一层清漆的亮边，胎面粗糙，刹车盘露出金属，碳纤维在斜光下显示编织纹。地面的干湿、磨损和细小起伏共同打散倒影。材质与贴图处理参考 Three.js 的[材质](https://threejs.org/manual/pages/materials.html)和[颜色管理](https://threejs.org/manual/pages/color-management.html)。
- **速度越快，视觉重点越集中。** 参考 [Riot Games 对实时着色与游戏可读性的分析](https://www.riotgames.com/en/news/valorant-shaders-and-gameplay-clarity)，把最高的局部对比留给人物轮廓、尾灯、路标和道具。默认车漆黄 `#fcee0a` 与导向灯青 `#00f0ff` 延续现有界面配色。骑手的头盔和外套跟随玩家所选车漆，远处的灯光用雾衰减。

## 场景分工

| 场景 | 视觉重点 | 实现与检查方式 |
| --- | --- | --- |
| 07 号车库 | 深蓝港湾、雨幕、暖金前叉 | 雨滴在窗外独立运动，混凝土法线扰动地面倒影。拖动看车两侧，检查 07 和 VOLT 都正向可读。 |
| 太平洋海岸 | 珊瑚色晚霞、棕榈剪影、近处岩壁 | 让天空、海面和路面高光指向同一轮夕阳。远处的港区形成低天际线，避开弯道指示牌。 |
| 新九龙 | 暗蓝钢架、零散暖窗、玫红反光 | 四列立面随楼宇位置切换，按楼高重复楼层。进出隧道时检查窗格不会随可见建筑数量变化而跳动。 |
| 轨道尖塔 | 月面冷光、蓝紫星尘、实体飞行环 | 月面按球面坐标采样，尖塔与环体形成纵深。起跳时检查坡顶清晰，雨滴接近镜头时淡出。 |

## 从素材到游戏

[assets/moto](../assets/moto) 中共 13 张 WebP，合计 3,002,638 字节（约 2.86 MiB），这是压缩文件体积。运行时由本站提供，游戏无需连接素材站或生成服务。

| 文件 | 宽 × 高 | 来源与署名 | 用途 |
| --- | --- | --- | --- |
| [harbour.webp](../assets/moto/harbour.webp) | 1774 × 887 | 内置 ImageGen 原创生成 | 窗外港湾，雨、窗框与倒影单独渲染 |
| [facades.webp](../assets/moto/facades.webp) | 1254 × 1254 | 内置 ImageGen 原创生成 | 四种建筑立面的图集 |
| [asphalt.webp](../assets/moto/asphalt.webp) · [asphalt-normal.webp](../assets/moto/asphalt-normal.webp) | 1024² · 768² | [Asphalt 01](https://polyhaven.com/a/asphalt_01) · Charlotte Baglioni、Dario Barresi | 沥青颜色和骨料起伏 |
| [cliff.webp](../assets/moto/cliff.webp) · [cliff-normal.webp](../assets/moto/cliff-normal.webp) | 1024² · 768² | [Cliff Side](https://polyhaven.com/a/cliff_side) · Dario Barresi、James Ray Cock、Jenelle van Heerden | 沿海岩壁颜色和法线 |
| [concrete.webp](../assets/moto/concrete.webp) · [concrete-normal.webp](../assets/moto/concrete-normal.webp) | 1024² · 768² | [Garage Floor](https://polyhaven.com/a/garage_floor) · Jenelle van Heerden | 车库地面磨损和倒影偏移 |
| [leather-normal.webp](../assets/moto/leather-normal.webp) | 512² | [Leather Red 02](https://polyhaven.com/a/leather_red_02) · Rob Tuytel | 骑行服皮革，只取法线，颜色随涂装变化 |
| [sunset.webp](../assets/moto/sunset.webp) | 3072 × 1536 | [Kloppenheim 06 (Pure Sky)](https://polyhaven.com/a/kloppenheim_06_puresky) · Greg Zaal、Jarod Guest | 全景云层，着色器重映射为暮色 |
| [moon.webp](../assets/moto/moon.webp) | 1024 × 512 | [CGI Moon Kit](https://science.nasa.gov/svs/cgi-moon-kit/) · Ernie Wright，NASA’s Scientific Visualization Studio | 轨道月球表面颜色 |
| [worlds.webp](../assets/moto/worlds.webp) | 1672 × 941 | 内置 ImageGen 原创生成 | 富士山、漓江、上海和纽约四条赛道全景 |
| [classics.webp](../assets/moto/classics.webp) | 1254 × 1254 | 内置 ImageGen 原创生成 | 三条经典赛道的选图卡 |

Poly Haven 的五组资源采用 [CC0](https://polyhaven.com/en/license)。地表与皮革取自 1K JPG 的 Diffuse 或 OpenGL 法线通道，天空取自已做色调映射的 8K JPG。月面取自 [LROC 2K 颜色图](https://assets.science.nasa.gov/content/dam/science/cds/svs/a000000/a004700/a004720/lroc_color_2k.jpg)，数据来源为 LRO / LROC WAC Mosaic，NASA/GSFC/Arizona State University。该图单独遵循 [NASA 媒体使用指引](https://www.nasa.gov/nasa-brand-center/images-and-media/)，本项目与 NASA 无背书关系。

### 制作与替换

1. 先按镜头用途选图。车库远景使用 2:1 图像，建筑图集为四个等宽的竖条，月面和天空使用 2:1 经纬展开图。替换天空时在 [horizon.ts](../apps/web/src/game/render/horizon.ts) 校对太阳横向位置与海面反光。将原图缩放、转码为表中尺寸，保留原始宽高比以及法线方向。
2. [art.ts](../apps/web/src/game/render/art.ts) 将颜色图标记为 sRGB，法线、粗糙度这类数据图保持线性数据。新增文件需补充加载列表和失败时的色块。[Viewport.tsx](../apps/web/src/game/Viewport.tsx) 先准备车库三张图，再预加载当前赛道。单个画布复用已解码图像，场景切换时释放各自的 GPU 资源。
3. [bodywork.ts](../apps/web/src/game/render/bodywork.ts) 和 [motorcycle.ts](../apps/web/src/game/render/motorcycle.ts) 负责三维车体。[livery.ts](../apps/web/src/game/render/livery.ts) 通过 Canvas 绘制随配色变化的车贴、编织纹、胎纹和制动盘。调整车贴时分别检查左右两侧的 UV 和文字方向。
4. [asphalt.ts](../apps/web/src/game/render/asphalt.ts) 在独立的 512² 贴图中用红、绿、蓝通道分别保存磨损、粗糙度、车道漆。细颗粒纹理可以重复铺设，车道线和转向标的位置独立于照片。高画质额外计算车辆附近的灯光和阴影。
5. [garage.ts](../apps/web/src/game/render/garage.ts) 处理展车和地面反射。[architecture.ts](../apps/web/src/game/render/architecture.ts) 与 [coast.ts](../apps/web/src/game/render/coast.ts) 负责塔楼、灯环和路边造景。换图后依次测试车库换色与旋转、三赛道起跑和返回菜单。在浏览器拦截 `/moto/*.webp` 可检查加载失败时的基础色、平坦法线与车道线。

## 骑行镜头与特效

- **速度感。** [追车镜头](../apps/web/src/game/render/chase.ts) 随速度降低机位、拉宽视场。将前方 27 米的道路投影到屏幕上，作为[速度线和边缘模糊](../apps/web/src/game/render/effects.ts)的汇聚点。骑手周围保留清晰区域，路肩的三联标线提供固定距离参照。
- **压弯。** 采样前方两处赛道曲率，提前转向弯内。镜头横移、倾斜和回正分开做阻尼，常规倾斜限制在约 12°。腾空时镜头跟随部分高度，落地回弹取决于本次离地峰值。
- **氮气。** 点火时短暂拉远，随后保持宽视场。白色焰芯、青蓝外焰、尾迹和路面反光从左右排气口展开，骑手同时压低身体。松开氮气后，视场与尾迹逐渐复原。
- **碰撞。** [粒子系统](../apps/web/src/game/render/impact.ts) 区分擦车、出击、受击、撞墙和摔车。剐蹭信号来自 Rust 接触判定，同一对车持续挤压只触发一次。撞墙时使用护栏方向发射火花，摔车时镜头拉远，碎片受重力影响并在地面弹跳。

镜头、粒子和尾迹共享模拟时间。暂停时画面停住，重新开赛会清除上一次比赛的状态。启用系统的「减少动态效果」可降低倾斜、震动、速度线和边缘模糊的强度。画质等级控制速度线和粒子数量。

## 性能抽测

生产构建，Chrome 无头模式，Intel RPL-S 核显，ANGLE Vulkan。视口为 1440 × 900，设备像素比 1，High 为画质上限，开启游戏内动态分辨率。每条赛道从起步按住 W、K、L，预热约 4.5 秒后用 `requestAnimationFrame` 连续采样 10 秒。

| 赛道 | 平均 FPS | 帧间隔 P95 | 每帧绘制次数 | 结束时内部画布宽度 |
| --- | ---: | ---: | ---: | ---: |
| 太平洋海岸 | 58.8 | 18.8 ms | 89–97 | 1152 px |
| 新九龙 | 58.7 | 19.1 ms | 57–87 | 1296 px |
| 轨道尖塔 | 59.9 | 18.1 ms | 54–60 | 1440 px |

海岸和新九龙在抽测结束时降低了内部分辨率，HUD 保持原始分辨率。数据只覆盖起步路段，不能代表全程、固定原生分辨率或手机实机表现。README 的旧测试使用不同分辨率和时长，两组数据不可直接比较。

## 生成提示词

两张原图均通过内置 ImageGen 生成，随后转成 WebP 入库。以下为最终使用的提示词，重复生成会得到不同细节。

<details>
<summary>车库窗外 · harbour.webp</summary>

```text
Use case: stylized-concept
Asset type: wide 2:1 game environment matte painting for a 3D motorcycle garage window.
Create a panoramic, hyper-detailed night view across the harbour of an original near-future Kowloon from the 18th floor. Full bleed exterior view only. Distant clustered skyscrapers and midrise towers of varying heights, sparse tiny glowing white and amber apartment lights, exceptional blue atmospheric depth, cyan aero beacons and a few saturated raspberry vertical neon accents on moody deep blue-black steel. A gap in the skyline near center reveals mist and the luminous blue horizon. Darker silhouettes at the edges. Very distant dark hills, fine aerials and rooftop spires. Thin glints of reflected lights in dark water at bottom edge. Skyline fills almost all the image with a little deep ink blue twilight sky at the top. Premium cinematic, realistic large-scale architectural photography, long lens, rich shadows, subtle rain haze, elegant subdued contrast. Keep sky and buildings free of readable text or branding. No foreground, no windows in front of camera, no garage structure, no vehicles, no people, no motorbikes, no UI, no border, no watermark.
```

</details>

<details>
<summary>高楼立面 · facades.webp</summary>

```text
Use case: stylized-concept
Asset type: square 1:1 game texture atlas, completely flat orthographic straight-on illuminated skyscraper facades at night.
Exactly four tall narrow contiguous wall texture samples side by side, equal width each (25 percent of image). Each sample completely occupies its quarter from top to bottom, with no space or gaps. Four different cyberpunk glass and steel curtain wall constructions in a fictional high-end Hong Kong at night. Dark navy and graphite metal, intricate cladding, recessed floors, louvered vents, thin handrails and realistic lit office interiors on some floors, with many dark windows. 24 stories and about 5 windows per story per sample. Sample one dark modern with slim cyan white vertical edge lights, sample two industrial with small vivid red-pink horizontal light bars, sample three luxury steel glazed office tower with warm white lighting at irregular floors, sample four exotic with bright cyan architectural service channels and violet glints. Rich blacks. Realistic cinematic emissive game texture, fine details, crisp exact grid, each strip extends to the edges. No angles or perspective, no sky or rooftops or ground, no scenery, no spacing, no text logos, signage or labels, no watermark. Just four adjacent strips of night facade, directly usable as a UV map.
```

</details>

## World route art

The built-in ImageGen tool generated two original texture atlases, encoded as WebP. Both clients use the full atlases with texture coordinates. The horizontal split of `assets/moto/worlds.webp` is at 50%. The top two panoramas are Fuji and Guilin, the bottom two are Shanghai and New York. `assets/moto/classics.webp` contains the three original circuits in vertical order for destination selection.

### Generation prompt for worlds.webp

Use case: stylized-concept. One production-ready landscape texture atlas for the original 3D motorbike racing game MotoRush. 3072 x 1728 wide landscape canvas. EXACTLY 2 by 2 grid with four equal landscape rectangular panoramas touching edge-to-edge, split exactly on the center lines. Absolutely no frames, spacing, lines or text. Each panel must work as an independent scenic distant background viewed from just above water. Elegant premium cinematic 3D matte paintings, photographic realism, clear bold silhouettes, luminous light, intricate fine detail. Keep the important peaks in the central horizontal 60% of each panel, bold upper sky space, level horizons at 74% height, open dark water foreground along bottom 25% in every frame. All four environments seen across open water. No roads or paths anywhere. No foreground objects, no people, no vehicles. No lettering or logos.
TOP LEFT: Japan. An enormous beautifully detailed snow capped Mount Fuji centered across Lake Kawaguchi in spring, blushing pink summit, multiple layers of dark indigo foothills with sparse golden lights, pastel luminous red orange sun just left of peak in a salmon pink and blue dawn with streaky high clouds.
TOP RIGHT: China. Li River in Guilin. Brilliant jade-green and teal forested limestone karst spires with sculpted pale vertical rock faces receding on both sides into atmospheric mist, ethereal opal morning sunlight breaking through, turquoise sky, soft glowing golden mist over emerald river, otherworldly sunbeams, faint birds.
BOTTOM LEFT: Shanghai futuristic skyline lit up at night as seen across the Huangpu from the Bund. Unmistakable Oriental Pearl tower near center with glowing pink spheres, sweeping tall Shanghai Tower, and lit Shanghai world financial center. Dense extravagant hot pink and electric cyan illumination, brilliant jewel toned lights against deep midnight blue sky, dramatic purple clouds, reflections.
BOTTOM RIGHT: New York Manhattan at golden hour seen from across the East River, amber sun glinting off spectacular art deco skyscrapers, Empire State Building near center, warm glowing windows, golden peach sun and tangerine clouds, sharp contrasting navy shadows, reflective water. No bridges.
Composition locked: keep every landscape fully inside its rectangular quadrant.

### Generation prompt for classics.webp

Use case: stylized-concept. A single racing game landscape atlas for MotoRush. One square canvas split into THREE separate wide cinematic panoramas stacked vertically in equal height strips with horizontal cuts exactly at one third and two thirds. Three edge-to-edge images of the same size, each exactly 3:1 aspect ratio, no frames, gutters, outlines or dividers. Each strip is a different scene. Dramatic premium AAA racing game key art, fine photographic realism, gorgeous luminous detail, cinematic glossy atmosphere, saturated but tasteful. No text, no logos, no people or vehicles. No HUD or UI. Keep primary feature close to center in each panel.
TOP THIRD: Pacific Coast Highway high above western California's rugged sea cliffs at sunset. Huge coral peach sunset disc over indigo sea, silhouette palms to the right, springy sweeping wet highway hugging cliffs below with cyan guard rails, colorful magenta clouds.
MIDDLE THIRD: Futuristic Kowloon Hong Kong dense metropolitan canyon of dark glass towers at blue hour. A rain-slick expressway and tunnel snaking through the densely packed buildings, neon red and cyan illuminated signage without legible words, streaks of light, moody blue light fog.
BOTTOM THIRD: Orbital Spire. A huge impossibly close detailed silver blue moon suspended above an orbital racing track in the stars, violet and azure nebula, towering futuristic silver spires and luminous cyan racing rings across an elevated swooping highway in the foreground. Atmospheric epic.
