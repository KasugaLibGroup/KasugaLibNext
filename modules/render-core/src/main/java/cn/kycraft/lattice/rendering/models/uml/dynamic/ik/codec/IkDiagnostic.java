package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

/**
 * 一次内容解码的结构化诊断。JSON 解析、绑定和运行时会共享同一分类语言，因此本类型不是 JSON 专用：
 * severity 表达是否阻断成功值，code 是稳定分类，path 是 JSONPath 风格的位置（根为 {@code $}）。
 *
 * <p>构造后不可变；字符串字段不允许为 null，message 不允许为空白。parser 保证所有预期错误都返回
 * ERROR 诊断而不是抛出未分类异常；后续 binder/runtime 可以复用 WARNING 表达非阻断问题。</p>
 */
public record IkDiagnostic(
        /** 单位：无。ERROR 表示结果不可用；WARNING 表示仍可继续但调用方应关注。 */
        Severity severity,
        /** 单位：无。稳定的机器可读分类，不在小版本内重新命名。 */
        Code code,
        /** 单位：无。JSONPath 风格位置；根节点为 {@code $}。 */
        String path,
        /** 单位：无。面向调用方的简短说明，不拼接可变上下文之外的敏感内容。 */
        String message) {

    public IkDiagnostic {
        if (severity == null) {
            throw new IllegalArgumentException("diagnostic severity must not be null");
        }
        if (code == null) {
            throw new IllegalArgumentException("diagnostic code must not be null");
        }
        if (path == null) {
            throw new IllegalArgumentException("diagnostic path must not be null");
        }
        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException("diagnostic message must not be blank");
        }
    }

    /** 诊断级别。只有 ERROR 会阻止 parse 返回定义。 */
    public enum Severity {
        ERROR,
        WARNING
    }

    /**
     * 稳定诊断分类。JSON parser 只产生这里的前七类；binder/runtime 后续可追加自己的分类，
     * 但不会改变已有名称的含义。
     */
    public enum Code {
        /** 词法/语法错误：截断、尾随内容、注释、未加引号的键、NaN/Infinity 字面量等。 */
        MALFORMED_JSON,
        /** 字节输入不是严格 UTF-8：畸形序列、过长编码或编码的代理项。 */
        INVALID_UTF8,
        /** 字节数或嵌套深度超过 {@link IkParseOptions} 上限。 */
        LIMIT_EXCEEDED,
        /** 同一对象内出现重复键；在任何 DOM 覆盖之前报告。 */
        DUPLICATE_KEY,
        /** 核心对象出现未定义的扩展字段。 */
        UNKNOWN_FIELD,
        /** {@code format_version} 不是受支持的 schema 版本。 */
        UNSUPPORTED_VERSION,
        /** 类型/维度/枚举/单位/数值范围或 record 不变量不合法。 */
        INVALID_VALUE,
        /** roleBindings 的 key 集合与 roles 不一致、映射歧义或 null key/value。 */
        ROLE_BINDING_MISMATCH,
        /** 角色映射到的 Bone 不在传入的 Skeleton 身份集合中，或缺少骨架绑定变换。 */
        FOREIGN_BONE,
        /** 骨架层级损坏：循环、断连、父子链接矛盾或链不沿直接祖先排列。 */
        INVALID_HIERARCHY,
        /** 链的相邻 bind 段（含末 link→effector）长度为零或非有限。 */
        ZERO_LENGTH_SEGMENT,
        /** BONE 目标来源是驱动骨骼或驱动骨骼的后代，会依赖本次 IK 写入。 */
        TARGET_DEPENDENCY,
        /** 不同链共享同一被驱动 Bone（含 terminal 写集合），拥有关系冲突。 */
        DRIVER_CONFLICT,
        /** 已解析定义合法，但当前暂存绑定的 provider/joint/task 能力无法支持。 */
        UNSUPPORTED,
        /** diamond 两支不是独立、同 provider 的位置分支，或 pivot/ID/归属不满足闭合前提。 */
        INVALID_DIAMOND,
        /** 运行时请求的 mask/weights 超出绑定 provider 能力，拒绝而非降级。 */
        UNSUPPORTED_TASK,
        /** runtime 在已关闭实例上收到 mutation/evaluate。 */
        RUNTIME_CLOSED,
        /** 目标 ID/chain ID 未声明或不存在。 */
        UNKNOWN_ID,
        /** 后端写出了不属于该链的 Bone/DOF。 */
        FOREIGN_CORRECTION_BONE,
        /** 候选 correction 非有限、非刚体或包含未授权通道。 */
        INVALID_CORRECTION,
        /** 候选 correction 超出 legacy Euler 硬限位。 */
        LIMIT_VIOLATION,
        /** 后端抛异常或提交了非法候选。 */
        BACKEND_FAILURE,
        /** 提交到宿主 pose writer 失败。 */
        OUTPUT_WRITE_FAILURE,
        /** 既无合法历史解也无法投影 base。 */
        NO_VALID_POSE,
        /** 目标来源在本步不可用（例如无 fallback 的 EXTERNAL）。 */
        NO_TARGET_SOURCE,
        /** 绑定算法在提供的 registry 中没有 provider。 */
        SOLVER_UNAVAILABLE,
        /** 成功绑定但 runtime 当前不支持的组合（例如 diamond 组）。 */
        NOT_IMPLEMENTED,
        /** Non-blocking warning: spherical Euler Y includes a rank singularity. */
        GIMBAL_LOCK
    }
}
