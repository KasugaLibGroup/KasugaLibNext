package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

/**
 * 失败策略，替代原稿的 failurePolicy 字符串字段。只指定 runtime 行为，不改变定义本身。
 */
public enum FailurePolicy {
    KEEP_LAST_VALID,
    LEGACY_BEST_FINITE,
    ACCEPT_BEST_VALID
}
