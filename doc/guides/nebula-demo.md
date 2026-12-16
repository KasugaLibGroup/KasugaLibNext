# Nebula 曲速飞行 demo

Nebula 是 `contentTesting` 中的完整渲染示例：OBJ 星舰穿过体积星云，经过蓄能、跃迁、曲速和脱出，镜头从近景逐渐拉到远景。它演示 Lattice 后处理图、受管 MRT、OBJ/MTL 加载、GPU 资源、shader 参数和共享动画时钟的组合方式，不随正式库 jar 发布。

## 运行与录制

### Homecoming：七号艇归舰

《Homecoming》全长 100 秒。用单人开发世界中的 `/lattice_nebula cinematic` 播放或重播，`/lattice_nebula` 返回普通飞行。电影模式按固定时间线控制曲速。所有镜头由同一个 Minecraft 客户端场景渲染。空间站、企业号和七号艇共用深度、星云光场与时钟。镜头切换时保留飞行轨迹，背景为星空与云层。

| 时间（秒） | 画面 |
| --- | --- |
| 0–18 | 沿码头外墙掠过观察廊和主轴。七号艇从 11.5 秒开始滑出。 |
| 18–35 | 跟随七号艇穿过桁架，逐渐露出企业号。 |
| 35–58 | 沿碟面、舰名、舰桥与舷窗掠过。49.4 秒转到碟底看传感器和主偏导盘，52.25 秒经过蓝色收集器，55.55 秒掠过支架根部与工程船体。 |
| 58–73 | 小艇穿过拱形机库入口，在 71.3 秒停稳。上下各四块门板沿独立轨道滑动，73 秒合拢。 |
| 73–90 | 74.9 秒点亮琥珀色脉冲推进器，75.4 秒起航。77.6 秒展现港区全景，83.7 秒从侧下方跟拍，87.4 秒切回舰尾斜侧。 |
| 90–100 | 舰尾越过港区前沿约 1.33 千米时蓄能。90.375 至 92.625 秒近看尾鳍展开，随后回到侧后方。93.3 秒起跳时舰体沿纵轴拉伸，垂直视场从 28° 扩至 68°，伴随短促震动。视场回到 40° 时相机继续向前，逐渐落后于船体，航迹一直保留至末帧。 |

在仓库根目录运行。使用 JDK 21、Python 3.9 或更新版本，并将支持 `libx264` 的 `ffmpeg` 和 `ffprobe` 加入 `PATH`。首次运行需要联网下载开发环境，后续可用 `--offline`。录制使用独立的 Minecraft 客户端和临时世界。以下命令录制 6,000 帧 4K60 画面。

```sh
python3 scripts/nebula-sim.py --cinematic --fresh-world --record-seconds 100 \
  --width 3840 --height 2160 --fps 60 --film-samples 4 --timeout-seconds 43200 \
  --captions-zh examples/nebula-sim/homecoming/nebula-homecoming.zh.srt \
  --captions-en examples/nebula-sim/homecoming/nebula-homecoming.en.srt \
  --output build/nebula-homecoming
```

`--fresh-world` 在输出目录建立独立平坦世界。`nebula-sim.mp4` 是客户端录制的无声画面。`Nebula-Homecoming.mp4` 包含相同的视频流、英语立体声 AAC 和两条默认关闭的可选字幕。完整录制另存 24 张编码前的原始 PNG，包含 31.5 秒的双推进舱、35 秒的碟面掠过、50.8 秒的偏导盘和 67.5 秒的机库内景。

控制台和 `progress.json` 显示录制帧数、速度和预计剩余录制时间。加 `--progress-window` 可打开独立进度窗。等到 `Complete` 再取片，此时脚本已完成音轨合成和文件校验。失败时查看输出目录的 `render.log` 和 `ffmpeg.log`。

补录最后十秒时使用 `--picture-only --first-frame 5400 --record-seconds 10 --fps 60`，去掉音轨与字幕参数。录制器只推进前 5,400 帧的仿真。固定步长决定播放帧率，实际渲染速度可以低于播放速度。

电影中每米对应一个 Minecraft 方块。`NebulaCinematic` 在末地以 `(0, 513.62, 576)` 为泊位锚点，使用双精度世界坐标计算舰船、站体和相机的位置，在提交 GPU 前换算成相对坐标。资产通过世界渲染回调绘制，不占用方块或实体。普通飞行的 `NebulaDemo.WORLD_SCALE` 为 32。

### 港区通讯与混音

开场先听到维修广播，再听见四号拖船与调度员的通话。8.48 秒的两声换频提示引出 9.12 秒的七号艇放行指令。全片使用六个合成英语音色，中英字幕各十条。19 Hz 高通滤除接近直流的成分，立体声差分信号在 77 Hz 以下逐渐衰减，让重低音集中在中央。脉冲点火和曲速各有独立的低频起伏。跃迁前短暂压低环境声与乐队，保留起跳的冲击。

游戏和录制脚本默认使用[内置的 48 kHz 立体声混音](../../modules/modelling/src/contentTesting/resources/assets/lattice_demo/sounds/nebula/homecoming.ogg)。退出或重播会停止前一次播放。可通过 `--audio-master /path/to/mix.wav` 替换导出音轨。自备混音需要从第零秒开始对齐并覆盖完整录制时长。

### 普通飞行模式

需要 JDK 21 和 Python 3。录制需要 PATH 中的 `ffmpeg` 和 `ffprobe`。仅复制存档时需要安装 `nbtlib==2.0.4`。

```sh
python3 -m venv build/nebula-venv
build/nebula-venv/bin/pip install nbtlib==2.0.4
build/nebula-venv/bin/python scripts/nebula-sim.py --world /absolute/path/to/world
```

省略 `--fresh-world` 时，脚本将源存档复制到隔离客户端目录，默认是 `build/nebula-sim/client/saves/nebula-sim`。默认源存档为 `modules/modelling/run/client/saves/New World`。演示仅在未开放 LAN 的单人集成服务器启动。玩家临时进入末地高空，正常停止或退出世界时恢复原位置、维度、视角、游戏模式、飞行和 HUD 状态。

| 操作 | 行为 |
| --- | --- |
| `/lattice_nebula` | 启动或重启展示 |
| `/lattice_nebula warp` / 空格 | 允许手动触发的巡航阶段进入曲速蓄能 |
| 鼠标右键拖动 | 调整跟随镜头方位 |
| `/lattice_nebula stop` / Esc | 停止并恢复玩家状态 |
| F3+T | 通过资源重载链重建 shader、模型和纹理 |

画面不绘制左上角面板，放电频率默认保持 `0.25 Hz`。镜头在 10.5–15 秒间拉远；远景使用场景时间，不随 15 秒曲速周期回绕。

以下命令以 4K60 录制 15 秒普通飞行。

```sh
build/nebula-venv/bin/python scripts/nebula-sim.py --record-seconds 15 \
  --width 3840 --height 2160 --fps 60 \
  --timeout-seconds 1800 --output build/nebula-4k60
```

客户端将 900 帧画面写入 `nebula-sim.mp4`。每帧推进 `1/60` 秒仿真时间。`report.json` 记录显卡、画面尺寸、帧率、起始帧和实际录制帧数。

## 代码与资源入口

Java 示例位于 `modules/modelling/src/contentTesting/java/test/lattice/modelling/demo/nebula/`。

| 类 | 职责 |
| --- | --- |
| `NebulaDemo` | 注册 shader/graph，管理玩家会话、逐帧输入和资源 generation |
| `NebulaPipeline` | 声明实际使用的目标、pass 和读写依赖 |
| `NebulaStarshipRenderer` | 使用库内 OBJ loader 与 GPU 对象，向传入的 graph target 提交几何 |
| `NebulaTextures` | 生成噪声图集，将动态场景数据上传到 `TBOBuffer` |
| `NebulaSimulation` / `NebulaWarpSequence` | 统一时间轴、闪电、手动触发和曲速 FSM |
| `NebulaFlight` | 星舰轨迹、尾流、局部坐标和镜头业务曲线 |
| `NebulaRecorder` | 将固定步长采集的画面送入 FFmpeg，保存电影关键帧并报告进度 |

资源在 `modules/modelling/src/contentTesting/resources/assets/lattice_demo/`：`models/constitution_starship.obj`、配套 MTL/PNG，`shaders/core/nebula_starship.{vert,frag}`、`nebula_volume.{json,vsh,fsh}` 和 `shaders/include/`。OBJ、MTL、贴图和几何 shader 均从 Minecraft `ResourceManager` 读取，支持资源包覆盖。

## 渲染管线

```mermaid
flowchart LR
  A[starship_geometry_pass] --> B[Camera MRT 3 × RGBA16F + depth]
  A --> L[Reflective shadow map 1024² / 2048²]
  A --> I[Irradiance 6 × 1]
  B --> C[nebula_march]
  L --> C
  I --> C
  D[TBOBuffer + noise atlases] --> C
  C --> E[Full resolution RGBA16F]
  E --> X[Glow 1/4]
  X --> Y[Halo 1/16]
  X --> F[nebula_present]
  Y --> F
  E --> F
  F --> G[MAIN]
```

`PostProcessTargetDescriptor.colorAttachments(...)` 声明三张半浮点附件；`useDepth(true)` 提供可采样深度。目标池通过 `MultiAttachmentRenderTarget` 适配库内 `FrameBuffer`，按实际输出尺寸分配。几何 renderer 不持有自己的 FBO，也不分配第二套目标池。

| G-buffer 槽 | 内容 |
| --- | --- |
| color 0 | 线性底色 RGB 与自发光强度 |
| color 1 | 世界法线 XYZ 与物体编号，依次为星舰 0、穿梭艇 1、空间站 2 |
| color 2 | metallic / roughness / AO / emission |
| depth | 可采样深度。体积 pass 在首次命中处截止。 |

`NebulaPipeline` 声明六个受管目标。相机视角和光源视角使用同一份动画顶点。`nebula_march` 读取两组颜色、深度和移动探针。电影模式保留线性 HDR 辐射亮度，分两次降采样到半浮点目标，提取并扩散高光。`nebula_optics.fsh` 合并两个尺度的光晕，压缩高光，做一次色调映射和抖动后输出 SDR。普通巡航和调试视图跳过两层滤镜，用 `copyColor` 呈现已完成色调映射的画面。

`--film-samples 4` 仅用于电影录制。相机 G-buffer 的宽高各加倍，反射阴影图从 1024² 升至 2048²。四个子像素分别取深度、材质、光照和体积，在色调映射前对线性 HDR 求平均。充能前若四次深度都未命中，该像素只积分一条天空射线。充能和曲速期间整帧用四条射线。预览默认 `--film-samples 1`。四采样 UHD 的相机附件为 7680 × 4320，需约 886 MiB。

库通过 `GlslProgram`、`VertexArrayObject`、`VBOBuffer`、`TBOBuffer`、`GpuTexture2D` 和目标池管理底层资源。资源重载后，着色器句柄的 `generation` 变化会触发网格、PBR 贴图和噪声纹理重建。场景停止时通过渲染图的物理目标 ID 释放资源，再次启动时按需分配。

## 模型与材质

工程船体采用 18 个截面，舰腹从最低点向机库收高约 23.9 米。直径约 48.6 米的主偏导盘通过独立支座接入舰艏。机库端面位于曲速喷口前方约 242 米，拱口最宽约 47.1 米。小艇航线、停泊点、相机及机库照明以模型坐标 Z = −0.182 的入口为基准，停泊点位于入口内约 27.5 米。

`KsgObjLoader.loadFlatMesh` 复用已有 OBJ/MTL processor，输出供自定义几何 shader 使用的三角化顶点流。负索引、group/object 和 `usemtl` 沿用公共解析链。缺法线时生成面法线，缺 UV 时补零。企业号实测长 725 米、宽 339.20 米、高 166.97 米，含 119,850 个三角面。七号艇长 9.83 米，含 1,670 个三角面。轨道站宽 3,215 米，高 2,898 米，纵深 2,883 米，含 133,510 个三角面。三者共用 MTL、贴图与一次性上传的静态顶点缓冲。顶点布局为 16 个 float，按顺序为 position3、normal3、UV2、baseColor/opacity4、emissionStrength/roughness/materialKind/padding4。金属度由数据贴图提供。

| MTL 指令 | Nebula 用途 |
| --- | --- |
| `map_Kd` | imagegen 底色，以 sRGB 解码 |
| `map_Bump` | 切线空间法线数据图 |
| `map_Pr` | 示例约定的 metallic / roughness / AO 数据图 |
| `map_Ke` | 自发光数据图 |
| `Ke` / `Pr` | 材质自发光颜色 / 标量粗糙度 |

`map_Pr` 在本 demo 中承载打包数据图。通道解释属于 Nebula shader 约定，不能推断其他 OBJ renderer 自动采用同样语义。贴图名称由 MTL 提供。底色生成提示词见 [imagegen-material-prompt.txt](../../examples/nebula-sim/imagegen-material-prompt.txt)，其余数据图由 [资产脚本](../../scripts/generate-nebula-starship-obj.py) 生成。

主碟直径约占全舰长度的 47%。推进舱的前肩宽于尾段。以 OBJ 局部坐标计，收集器中心位于 `x=±0.116, y=0.098`，下倾的椭圆喷口中心为 `(±0.116, 0.054, -0.560)`。顶点着色器让两侧叶片反向旋转，充能时打开分体尾鳍并带动作动杆。相机和反射阴影图使用相同的变形，金属蒙皮的 UV 沿用静止坐标。前端玻璃按视线折射到内层绕组，与转动的叶片共享曲面高光。运行 `python3 scripts/generate-nebula-starship-obj.py` 可重建两艘船、轨道站的网格和共用 MTL，保留已有图像。

电影使用[十张 1254 × 1254 的 sRGB 分区贴图](../../modules/modelling/src/contentTesting/resources/assets/lattice_demo/models/)，覆盖船壳、维修面板、推进舱、港区模块、散热器、飞行甲板和管线等表面。公共 `GpuTexture2D.png` 支持按需请求各向异性过滤。这里的 sRGB 图请求 4 倍，取硬件支持上限，无扩展时回退到三线性过滤。

| 分区 | 映射方式 |
| --- | --- |
| 碟面与压力壳 | Aztec 径向拼板每圈宽约 8.4 米，接缝宽 2.8 和 3.8 厘米。工程壳采用 20 米三平面投影，支架沿后掠方向铺设 |
| 推进舱与管线 | 推进舱钛合金沿椭圆截面展开。检修管线的 UV 沿供给方向延伸 |
| 港区 | 耐压模块、石墨散热器、飞行甲板、金色隔热层的周期分别为 32、12、8、6 米 |
| 舷窗 | 近处按视线与虚拟舱室求交，映射后壁与侧墙。远处分级淡出视差细节。舱室深度为 3.25 或 4.4 米 |

独立材质名跟随实际网格分区。着色器从 mipmap 过滤后的明暗梯度估算浅浮雕、粗糙度与局部遮蔽。原始四个 MTL 槽仍提供公共底色和数据图。

### 电影后期

仅电影模式使用这套后期。`nebula_optics` 参数块可以在运行时单独调整以下三项。

| 参数 | 默认值 | 范围 | 用途 |
| --- | --- | --- | --- |
| `EdgeStrength` | 1 | 0 到 1 | 单帧边缘抗锯齿。根据压缩后的亮度估计轮廓方向和覆盖率，在线性 HDR 中混合。 |
| `BloomStrength` | 1 | 0 到 2 | 控制近场暖色光晕、宽幅散射和强光源的横向光芒。归零后仍执行两次降采样。 |
| `GrainStrength` | 0.009 | 0 到 0.035 | 单色胶片颗粒。中间调最明显，暗部和高光减弱。 |

胶片时钟按模拟时间每秒取 24 个样本，暂停和同一时间点重拍时颗粒保持一致。合成还包括轻微暗角、亮部去饱和、冷色阴影和暖色高光，显示端 RGB 在颗粒与量化抖动之前乘 0.90。光晕目标按宽高的 1/4 和 1/16 分配。抗锯齿与胶片在最终合成中完成，无历史缓冲。单帧算法无法还原采样时完全丢失的亚像素线段，细桁架在远景移动时仍可能闪烁。

### 光照与限制

六个世界方向沿用 Lattice `DiffuseIrradiance` 的顺序和方向余弦平方权重。`nebula_irradiance.fsh` 每帧采样 96 个球面方向，每个半球内的射线步进 16 次。相机和探针共用云密度场与远处尘埃。`nebula_hull_lighting.glsl` 计算 GGX 与 Schlick 反射、16 点过滤阴影、反射阴影图的一次漫反射回弹以及近场深度遮蔽。电影模式的体积积分上限为 144 步，漫反射回弹取 48 个样本，接触遮蔽取 32 个样本。普通飞行对应 72 步、24 个和 16 个样本。阴影过滤会根据接收平面修正每个采样点的深度。近场采样还从可见舷窗和引导灯估算邻近表面的彩色溢光，离屏灯具无法参加这部分估算。机库另有四组顶灯、随小艇移动的软影和甲板灯光的屏幕空间反射。该 GI 近似会丢失被遮住的反射面和多次反弹。体积积分在最近表面处截止。

## 动态数据与参数

动态数据使用 `samplerBuffer DataSampler`，经 `FullscreenPassBuilder.bufferSampler` 在 shader apply 后绑定。TBO 使用 Minecraft 保留的 2D sampler 单元之后的第一个槽（当前为 12）；公共 sampler JSON 条目不能当成普通 `getUniform()` 处理。

布局共 384 个 `vec4`，即 `64 × 6 × 16 = 6144` 字节，每帧完整上传。旧行号仅用于理解打包，实际 shader 以 `texelFetch(DataSampler, y * 64 + x)` 读取（`y` 为行、`x` 为列）。

| 区间（vec4 索引） | 内容 |
| --- | --- |
| 0–23 / 24–25 | 船尾历史位置 / 闪电点光；26–63 补零 |
| 64–127 / 128–191 | 闪电线段起点与能量 / 终点与宽度 |
| 192–223 / 224–255 | 剔除后的星点 / 近景尘埃，不足补零 |
| 256–319 / 320–383 | 双引擎粒子头部与亮度 / 尾部与半径 |

`RenderShaderDescriptor` 的 `ShaderParameterSchema` / `ShaderParameterBlock` 管理七项标量参数：`InteractionStrength`、`IndirectStrength`、`SmokeStrength`、`CoreStrength`、`DetailStrength`、`GlobalFlash`、`ShipScale`。时间、矩阵和逐帧计数仍通过 uniform 设置；它们是场景输入，不另建参数存储系统。

## 镜头、FSM 与时钟

只有 `AnimationTimeline` 推进场景时间：交互模式由 20 Hz tick 驱动，录制模式关闭 tick 推进，改由逐帧 `captureFrame(fps)` 驱动。云、船体、航迹、闪电、镜头都读取同一时钟。

`StateMachine<DoubleSupplier>` 的守卫直接读取曲速周期时间，处理 CRUISE、CHARGING、JUMP、WARP、EXIT、READY，以及跨阶段 seek；FSM 不拥有第二套播放时钟。手动触发只改变曲速偏移，不重置飞行和收尾镜头。

阶段镜头使用 `CameraAnimationClip.Track`、`Keyframe` 与公共 `Easing.quinticHermite`，共享节点速度和加速度。收尾光学变化使用跟随场景 timeline 的 `CameraAnimationPlayer`，将基准 66° 镜头展开到 74°；采样不会推进时钟。该自定义 Hermite easing 供 Java 构造，当前没有对应的自定义参数 JSON codec。

镜头保留程序化跟随与曲速业务位移，最终产出 `WorldCameraView`。几何和体积共同使用其 `forward`、`inverseView`、`projection`，保持 yaw/pitch/roll、FOV 与局部坐标一致，不需要额外渲染一份 Minecraft 世界。

## 运行环境

[示例 README](../../examples/nebula-sim/README.md) 提供 960 × 540 的预览命令。启动脚本关闭可选渲染模组。开发环境为 Apple M3 Max、Java 21、Minecraft 1.21.1 和 NeoForge 21.1.268。其他 GPU 和外部光影包的兼容性与性能可能不同。
