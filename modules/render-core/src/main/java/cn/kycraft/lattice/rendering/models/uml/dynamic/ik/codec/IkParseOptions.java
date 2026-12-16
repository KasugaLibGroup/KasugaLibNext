package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

/**
 * 内容解码的资源上限。两个值都必须为正；默认 8 MiB / 64 层，属于本模块自己的选择，
 * 不是资源平台政策。{@code maximumBytes} 作用于 UTF-8 表示长度，
 * {@code maximumDepth} 在进入每个嵌套对象/数组之前检查，先于无界分配或递归。
 */
public record IkParseOptions(
        /** 单位：byte。UTF-8 输入的最大字节数，必须为正。 */
        int maximumBytes,
        /** 单位：层。嵌套对象/数组的最大深度（根对象为第 1 层），必须为正。 */
        int maximumDepth) {

    /** 默认最大字节数：8 MiB。 */
    public static final int DEFAULT_MAXIMUM_BYTES = 8 * 1024 * 1024;
    /** 默认最大嵌套深度：64 层。 */
    public static final int DEFAULT_MAXIMUM_DEPTH = 64;

    public IkParseOptions {
        if (maximumBytes <= 0) {
            throw new IllegalArgumentException("maximumBytes must be positive");
        }
        if (maximumDepth <= 0) {
            throw new IllegalArgumentException("maximumDepth must be positive");
        }
    }

    /** 单位：byte/层。模块默认值 8 MiB 与 64 层。 */
    public static IkParseOptions defaults() {
        return new IkParseOptions(DEFAULT_MAXIMUM_BYTES, DEFAULT_MAXIMUM_DEPTH);
    }
}
