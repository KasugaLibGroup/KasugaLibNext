# Minecraft 模型附加组件 v1

下面的 v1 字段由独立 Blockbench 插件定义，不是 Minecraft 的命名空间。Lattice 资源 ID 使用 `lattice:`，模型扩展字段名保持不变。

Blockbench 编辑与预览插件由独立仓库 [Lattice-BlockBenchPlugin](https://github.com/KasugaLibGroup/Lattice-BlockBenchPlugin) 维护；本文描述的数据格式和游戏端加载行为仍由 Lattice 维护。

在既有模型 JSON 中增加 `lattice` 对象。该对象不取代原模型结构：原生几何、纹理、层级、显示变换、动画等仍由原 codec 原样输出。删除 `lattice` 后，得到同一份基础模型；普通读取器不需要理解附加组件即可读取静态几何。具体工具若使用拒绝未知字段的严格校验器，需要单独验证接受情况。

| 模型 | 字段位置 | 骨骼来源 |
|---|---|---|
| `.bbmodel` | 根 `lattice` | 原生大纲组 |
| Java 方块/物品 JSON | 根 `lattice` | 扩展 `bones`，原 `elements` 不变 |
| Bedrock geometry JSON | 每个 `minecraft:geometry[i].lattice` | 原生 bones + 扩展中的空控制骨骼 |

```json
{
  "elements": [],
  "textures": {},
  "lattice": {
    "version": 1,
    "bones": [],
    "bindings": [],
    "emitters": []
  }
}
```

上例只展示放置位置；完整可编辑工程、Java/Bedrock 示例以及 Schema 在 `examples/model-components/`。扩展未知字段在插件内保留。缺少扩展时使用旧模型加载路径；未知版本保留原文并禁止插件编辑，游戏加载器给出版本错误。

## 骨骼与引用

每项骨骼包含 `id`（项目内稳定标识，Blockbench 使用 UUID）、`name`（本次导出的原生骨骼名）、`parent`（父 ID 或 null）、`pivot`（绝对静止枢轴）与 `components`。引用以 ID 为准；游戏加载时映射到本次创建的 Bone 实例，不跨模型缓存。名称和 ID 必须唯一，父级不能成环。重命名后引用仍指向原 UUID。

三种扩展都使用 **Blockbench 坐标**：像素长度、角度单位度、+Y 向上。游戏入口将像素转换为 1/16 方块，角度转换为弧度。Bedrock 原生 pivot 的 X 在其既有加载器中反射；扩展已经是 Blockbench 坐标，不再反射。刚体与粒子源 `position` 是相对绑定骨骼的局部偏移；其 `rotation` 为局部 ZYX 欧拉角。Java 组只提供平移枢轴，模型体块原生旋转仍由 `elements[].rotation` 表达。

Java 的 `bindings` 以最终导出的 `elements` **零基索引**对应骨骼 ID：`{"element":0,"bone":"arm-id"}`；null 或未指定绑定则跟随合成根。映射按 codec 的实际大纲遍历顺序生成，不用名称、位置或 Cube.all 顺序猜测。继承父模型的元素时可继承其扩展；子模型有自有元素则不继承父扩展的索引映射。

## IK

IK 作为根级 `lattice.ik` 保存：`asset` 是与骨骼无关的 IK 定义，`role_bindings` 把角色映射到本次模型的骨骼 ID。在插件的 IK 侧栏新建 IK 资产；插件导出该结构，游戏加载时严格解析并挂到同一骨架。

```json
"ik": {
  "asset": {
    "format_version": 1,
    "units": {"length": "pixel", "angle": "degree"},
    "roles": ["base", "tip", "goal"],
    "chains": [{
      "id": "arm",
      "root": "base",
      "links": [{
        "role": "base", "type": "HINGE",
        "axis": [0, 0, 1], "reference_direction": [1, 0, 0],
        "min": -90, "max": 90
      }],
      "effector_role": "tip",
      "target_id": "goal_target",
      "solver": {
        "algorithm": "lattice:dls",
        "iterations": 32, "damping": 0.05,
        "max_translation_step": 4, "characteristic_length": 8,
        "variable_scales": [1], "seed_strategy": "current",
        "position_tolerance": 0.01, "orientation_tolerance": 0.01,
        "max_rotation_step": 45, "total_step_budget": 1056
      }
    }],
    "targets": [{
      "id": "goal_target", "mode": "POSITION",
      "source_kind": "BONE", "source_role": "goal"
    }],
    "diamonds": []
  },
  "role_bindings": {"base": "base", "tip": "top", "goal": "target"}
}
```

`links` 从根到末梢排列，是末端骨骼的连续祖先，不包含末端本身；BONE 目标可以位于驱动骨自身或其子树内（也可以是挂在驱动骨下的空控制组），只要链间依赖图不成环且链声明顺序为拓扑序：若链 X 的 BONE 目标来源骨落在链 Y 的驱动骨自身或其任意后代内，则 X 依赖 Y，Y 必须在 `asset.chains` 中排在 X 之前；自环与任意长度的跨链环都会被拒绝，未被任何链引用的 BONE 目标不产生依赖边。同一批次按 `asset.chains` 顺序逐链求解，每条链提交后的姿态对后续链的目标解析同帧可见（包括 BONE 目标来源骨、`constant_channels` 的目标骨父级帧以及根目标的骨架根父级帧）。此前目标位于所有驱动骨子树之外的合法资产行为完全不变。`asset` 的格式版本、单位、角色、链、目标和求解设置由游戏端严格校验；长度与误差使用像素，角度使用度，加载时转换一次到方块与弧度。求值顺序沿用动画 → IK → 物理 → 附着点。编辑器使用 CCD，游戏使用其求解后端，因此接近奇异姿态时不保证姿态逐项一致。旧的每骨骼 `components.ik` 与顶层 `diamonds` 仍由加载器兼容读取，新内容应直接使用 `lattice.ik`。

### 目标的每通道常值来源

`source_kind: "BONE"` 且 `mode` 非 `LEGACY_DIRECTION` 的目标可以可选地只让部分通道跟随目标骨，其余通道取自资产里的固定姿态：

```json
"targets": [{
  "id": "goal_target", "mode": "POSE",
  "source_kind": "BONE", "source_role": "goal",
  "source_offset": {"position": [0, 0, 0], "orientation": [0, 0, 0, 1]},
  "constant_channels": {"px": false, "py": true, "pz": false, "rx": true, "ry": true, "rz": true},
  "constant_pose": {"position": [160, 320, 0], "orientation": [0, 0, 0.6, 0.8]},
  "mask": {"px": true, "py": true, "pz": true, "rx": true, "ry": true, "rz": true},
  "weights": {"position": 1, "orientation": 1}
}]
```

- `constant_channels` 是六键布尔对象（与 `mask` 同形）。`px/py/pz` 为 `true` 时该平移轴取自 `constant_pose`，否则跟随目标骨。
- 朝向按整单位处理：`rx/ry/rz` 必须全为 `true`（三轴都取 `constant_pose.orientation`）或全为 `false`（跟随目标骨），混用会被拒绝。
- 至少一个通道为 `true` 时必须提供 `constant_pose`；否则 `constant_pose` 必须省略。全 `false` 的 `constant_channels` 等价于省略。
- 与 `source_offset` 的关系：跟随目标骨的通道仍叠加 `source_offset`；常值通道完全取自 `constant_pose`。
- `mask`/`weights` 仍只表示“该通道是否参与求解”，不改变取常值还是跟随目标骨的选择。
- 单位与所有 JSON 姿态一致：位置为像素、朝向为单位四元数。BONE 的 `constant_channels` 所用的 `constant_pose` 与目标骨（`source_role` 绑定的那根骨）自身的 position/rotation 使用同一坐标系，即目标骨的父级坐标系（换算到求解空间时乘目标骨父骨的当前已提交工作姿态绝对帧；若目标骨就是骨架根，则乘由当前根骨绝对帧与根骨当前局部姿态还原出的骨架根父级帧，而不是静态 `rigToSolve`）。同批次中先提交的上游链对该父级帧的写入同帧可见。因此目标点随目标骨父骨移动/旋转（常见导出中目标骨挂在合成根下，即随模型放置帧变换），不随目标骨自身在其父级内的局部位移/旋转移动；既有 `source_kind: "CONSTANT"` 仍保持旧约定，即 IK 骨架根骨骼的父级静止坐标系（求解空间姿态 = `rigToSolve * constant_pose`，其中 `rigToSolve = preAbsolute[skeletonRoot] * inverse(bindLocal[skeletonRoot])`）。

## 菱形闭环与主动输入

`lattice.ik` 的 `asset.diamonds` 将两条 IK 链的末端闭合到同一个销轴：

```json
"diamonds": [
  {"id": "valve-gear", "first_chain_id": "branch-a", "second_chain_id": "branch-b",
   "iterations": 64, "tolerance": 0.01}
]
```

`first_chain_id/second_chain_id` 引用同一资产中的链 ID。每条链只属于一个闭环；两条链必须不同。`iterations` 为 1–256，`tolerance` 为 0.000001–16 像素。插件的 IK 侧栏展开“高级设置”，点“菱形闭环约束…”即可选择分支、修改或删除闭环，支持 Undo/Redo。两端目标的中点作为初始闭合点，再交替求解两条固定杆长分支。

轮转角、滑块行程和结合杆调速位置可以先由动画或逻辑端 `PoseDriver` 主动写入。IK 随后调整允许的旋转自由度，保留这些主动平移；被动连杆不要再同时写入旋转轨道。将支点链节 `min/max` 都设为 `[0,0,0]` 可锁住其动画姿态，只允许后续杆件旋转。结合杆位置可来自加速度控制器，它是独立输入，不需要由闭环反推。

QJ 私有演示使用 `qj.running` 数值关键帧：轮转周期 2 秒，调速输入在 8 秒内独立变化，两组菱形加主连杆 IK。原始工程中的公式在编辑器采样成数值轨道后再导出；当前游戏 bbmodel 加载器不计算 Molang 公式。该模型的端点与可见几何须通过外部夹具比对，通用 CCD 与游戏求解器仍不保证任意机构逐项一致。

## 刚体与关节

每个骨骼最多一个 `components.physics`：

```json
{
  "shape": "capsule", "mode": "rotation",
  "size": [1, 4, 1], "position": [0, 4, 0], "rotation": [0, 0, 0],
  "mass": 1, "linear_damping": 0.2, "angular_damping": 0.2,
  "friction": 0.5, "restitution": 0,
  "collision_group": 0, "non_collision_mask": 0,
  "parent_body": "parent-bone-id",
  "joint": {"rotation_min": [-45, -45, -45], "rotation_max": [45, 45, 45], "rotation_spring": [0, 0, 0]},
  "stiffness": 80, "gravity": [0, -156.8, 0]
}
```

形状为 sphere/box/capsule：球取 size.x 半径，盒取三轴半长，胶囊取 size.x 半径与 size.y 圆柱长度（全高为 y + 2x）。模式 kinematic 跟随动画、dynamic 写回位置与旋转、rotation 只写回旋转。游戏使用既有 SkeletonDynamics/Box3D；`parent_body` 定义连接父刚体，连接点为本骨骼枢轴。关节是当前后端支持的球关节锥角/扭转近似，不宣称完整六自由度限位。

`stiffness` 与每骨骼 `gravity` 仅用于 Blockbench 的弹簧预览，后者单位像素/秒²。它用于观察次级骨骼惯性与阻尼，碰撞、父关节的精确响应以游戏为准；游戏重力由现有物理场景设置。

## 光源

Blockbench 的“Lattice：放置光源”创建原生 Locator。光源保存在可选 `lights` 数组中，字段位置与 `emitters` 相同；光源 `id` 与骨骼和粒子源共用同一唯一性命名空间（不可为空，且不能与已有骨骼、粒子源或光源 `id` 重复）：

```json
"lights": [{
  "id": "lamp-id", "name": "lamp", "bone": "tail-id",
  "position": [0, 16, 0], "rotation": [0, 0, 0],
  "type": "area", "enabled": true, "color": "#55aaff",
  "intensity": 12, "range": 256, "width": 32, "height": 16,
  "two_sided": false, "density": 0.08, "anisotropy": 0
}]
```

类型为 `point`、`area`、`volumetric` 和 `spot`。聚光灯零旋转朝 `+Z`，用 `inner_angle` 和 `outer_angle` 指定内外半角（默认 15° 和 25°）。外半角须大于 0° 且小于 90°，内半角可以为 0°，不能超过外半角。用 `"shadows": false` 可关闭该灯的模型阴影。颜色为 sRGB HEX，加载时转换为线性 RGB。
可选 `temperature` 为 1000–40000 K；存在时覆盖颜色，删除该字段后恢复 HEX 颜色。
位置相对绑定骨骼，旋转使用局部 ZYX 度数；面光零旋转朝 +Z，矩形面位于 XY。
`range`、`width`、`height` 使用像素（16 = 1 方块）。介质密度为每方块，各向异性范围 -0.9–0.9。

聚光灯的 `base_radius` 为灯口半径（像素）。设置 `"beam_profile": "gaussian"` 后，光柱和地面光斑从中心向外柔和衰减，灯口附近的散射峰值也会降低。`"surface_lighting": false` 可用于只在空气中散射的灯口光晕。

聚光灯和体积光可设置 `rain_density`（每方块 0–100）。渲染器按世界降雨强度从 `density` 线性过渡到 `rain_density`。例如 `"density": 0.0006, "rain_density": 0.00195` 让雨夜的光柱更明显。省略 `rain_density` 时，各种天气均使用 `density`。

模型实例自动安装光源模块，在现有 post-physics 附着点更新后采样骨骼变换，复用 `WorldLights`。
光源随模型根位置和骨骼动画运动；卸载、资源重载、销毁及世界切换清理其 effect handle。
无 `lights` 的旧模型保持原路径。表面光照和体积光的范围、遮挡与限制见 [世界空间光源](world-lights.md)。

## 粒子源

粒子源是大纲中的原生 Locator 零体积定位点，可随父骨骼运动，导出不产生三角面。参数保存在扩展 `emitters`：

```json
{
  "id": "emitter-id", "name": "exhaust", "bone": "tail-id",
  "position": [0, 8, 0], "rotation": [0, 0, 90],
  "enabled": true, "rate": 30, "max_particles": 256, "space": "world",
  "particle": {
    "texture": "minecraft:particle/flame",
    "lifetime": 1, "speed": 8, "spread": 15,
    "size": 1, "color": "#ff8844", "gravity": [0, -4, 0]
  }
}
```

骨骼可为 null，表示模型根空间。发射方向为定位点的局部 +Y，`spread` 是喷射锥半角，速度和加速度为像素/秒、像素/秒²，寿命为秒。world 粒子发射后独立运动，加速度位于模型世界空间；local 粒子坐标与加速度跟随粒子源。编辑器和游戏都使用指定颜色与纹理 ID；游戏运行时按固定步更新，并在模型实例销毁、资源重载和世界切换时清理。

每源最多 4096 粒子，发射率最多每秒 10000，且整个模型所有粒子源的 `max_particles` 总预算上限为 16384（由 `ModelComponents` 校验）；`ModelParticleRuntime` 的固定步（1/120 秒）模拟将后台恢复时的单帧追赶量限制为最多 0.1 秒 / 12 步，防止一次喷出长期积压的粒子。保存、导出、Undo、切项目和卸载均停止预览并释放临时资源；预览变换不写入模型的原始骨骼旋转。
