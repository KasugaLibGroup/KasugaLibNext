# 影片录制（官网演示）

录制示例通过独立机位逐帧导出无 HUD 的 MP4。官网的《尘光》和《重力反转》均以 1080p、30 fps 录制。

| id | 名称 | 时长 | 展示 |
| --- | --- | --- | --- |
| `tidal` | 潮汐 | 24 s | 雨夜港口：动态世界光、雨体积、低机位推轨与吊臂 |
| `dustlight` | 尘光 | 20 s | 石拱长廊的窗光、深度截断的体积雾积分与浮尘 |
| `spotlight` | 光阑 | 10 s | 石厅中的移动聚光灯、旋转镂空投影和三维环形体积光 |
| `gravity` | 重力反转 | 14 s | 21 个 Box3D 刚体在地板与天花板之间翻滚碰撞 |
| `homecoming` | 归途 | 26 s | 日落高架：跟随移动车厢、立体云层、远景视差 |

## 运行

```bash
scripts/run-headless-client.sh \
  -PlatticeFilm=dustlight,gravity \
  -PlatticeRendererMods=false \
  -PlatticeClientDirectory=/absolute/path/to/isolated/game \
  -PlatticeFilmShaderpack=shaderpacks/ComplementaryUnbound_r5.9.3.zip
```

`-PlatticeFilm` 接受 `all` 或逗号分隔的 id。客户端会创建以
`film-stage` 开头的单人世界，然后依次进入每部影片的临时维度录制。
用兼容的 Iris 和 Sodium JAR 填充隔离客户端的 `mods/`，并将光影包放入 `shaderpacks/`。
官网录制使用 Iris 1.8.12、Sodium 0.6.13 和 Complementary Unbound r5.9.3。

录制结果：

```
<gameDirectory>/debug/films/tidal.mp4
<gameDirectory>/debug/films/dustlight.mp4
<gameDirectory>/debug/films/spotlight.mp4
<gameDirectory>/debug/films/gravity.mp4
<gameDirectory>/debug/films/homecoming.mp4
```

需要本机 `ffmpeg`（可用 `-PlatticeFilmFfmpeg=/path/to/ffmpeg` 指定）。编码参数为
H.264、`-crf 16`、`-preset slow`，因此素材可以直接再剪辑。

### 常用开关

| Gradle 属性 | 系统属性 | 作用 |
| --- | --- | --- |
| `latticeFilm` | `lattice.film` | 影片选择，`all` 或逗号分隔 |
| `latticeFilmPreview` | `lattice.film.preview` | 取片头、中段与片尾各一帧，输出 `-preview.mp4` |
| `latticeFilmQuit` | `lattice.film.quit` | 全部完成后退出游戏，默认 `true` |
| `latticeFilmWorld` | `lattice.film.world` | 承载客户端的世界名，默认 `film-stage` |
| `latticeFilmShaderpack` | `lattice.film.shaderpack` | 该机位使用的第三方光影包（zip 或目录） |
| `latticeFilmFfmpeg` | `lattice.film.ffmpeg` | ffmpeg 可执行文件 |

光影包路径接受绝对路径和相对游戏目录的路径。指定的路径不存在时，录制报错退出。
省略光影包属性可使用原版机位管线。

## 结构

- `Film`：一部影片的契约。拥有自己的维度、方块布局、装饰物（灯光/天气/云）和机位。
- `FilmShot`：纯数据的机位关键帧，按秒采样，线性段保持推轨的匀速感。
- `FilmRecorder`：渲染线程上的 ffmpeg 管道，一帧一写，不做缩放。
- `FilmDirector`：舞台生命周期、逐帧时钟、光影包选择、失败与超时处理。

装饰物在 `Film.Decorator.frame(seconds)` 中逐帧更新，因此移动道具（归途的车厢）与
机位使用同一个时钟，镜头与车厢不会漂移。

## 限制

- 影片时钟按输出帧数推进，Minecraft 世界仍按自己的 tick 运行。重力反转示例用影片时钟推进物理步进。
- 额外机位会输出无 HUD 的画面。
- 体积光、世界光和雨体积都由库自己的管线绘制；开启第三方光影包时，具体观感取决于
  该包的深度与色调映射约定，需要在目标包上单独确认。
