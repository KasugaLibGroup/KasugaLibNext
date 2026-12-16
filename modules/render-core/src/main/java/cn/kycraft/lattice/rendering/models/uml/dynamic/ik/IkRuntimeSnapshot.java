package cn.kycraft.lattice.rendering.models.uml.dynamic.ik;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 一个 {@link IkRuntime} 的纯值实例快照，供宿主自行持久化。它同时保存“下一次要解什么”
 * （persistent target/链级 override 与链 enable）和“上次实际提交了什么”（按 role 的最近
 * 已提交 correction），但不含 frame 输入、求解 scratch、provider/solver 实例或 Bone。
 *
 * <p>本类型构造后不可变、无宿主引用，可跨模型或实例恢复。位置单位 block，朝向为无量纲单位
 * quaternion；correction 的 scale 始终由 authored pose 拥有，快照不复制 scale。correction 保存完整平移与四元数，单轴、多轴及混合姿态使用同一值格式；
 * 恢复时按当前 BIND 关节帧选择欧拉等价分支并逐轴投影，不持久化 FREE 轴的圈数。</p>
 *
 * <p>键语义：{@code persistentTargets} 使用定义中的原始 target ID；{@code
 * persistentChainOverrides} 与 {@code chainEnabled} 使用绑定后的有效 chain ID（含
 * {@link cn.kycraft.lattice.rendering.models.uml.dynamic.ik.binding.IkBindOptions#chainPrefix()}）；
 * {@code lastCommittedCorrections} 使用该 rig 拥有的驱动 role ID。所有 map 在构造时防御
 * 复制；null/空/空白键与 null value 立即拒绝。</p>
 *
 * <p>当前只接受 schema {@value #FORMAT_VERSION}。快照不参与网络同步，也不编码资源 revision；
 * 需要持久化时由宿主把本值写进自己的数据格式。</p>
 */
public record IkRuntimeSnapshot(
        /** 单位：无。快照 schema 版本；当前只接受 {@value #FORMAT_VERSION}。 */
        int formatVersion,
        /** 单位：block/quaternion。按原始 target ID 保存 persistent 输入，不含 frame 输入。 */
        Map<String, IkTargetInput> persistentTargets,
        /** 单位：block/quaternion。按有效 chain ID 保存链级 persistent override。 */
        Map<String, IkTargetInput> persistentChainOverrides,
        /** 单位：无。按有效 chain ID 保存 enable；生成时必含该 rig 的全部 chain。 */
        Map<String, Boolean> chainEnabled,
        /** 单位：block/quaternion。按 role 保存最近已提交的局部 IK correction。 */
        Map<String, IkPose> lastCommittedCorrections) {

    /** 单位：无。当前唯一支持的快照 schema 版本。 */
    public static final int FORMAT_VERSION = 1;

    public IkRuntimeSnapshot {
        if (formatVersion != FORMAT_VERSION) {
            throw new IllegalArgumentException("unsupported snapshot formatVersion: " + formatVersion);
        }
        persistentTargets = copyEntries(persistentTargets, "persistentTargets");
        persistentChainOverrides = copyEntries(persistentChainOverrides, "persistentChainOverrides");
        chainEnabled = copyEntries(chainEnabled, "chainEnabled");
        lastCommittedCorrections = copyEntries(lastCommittedCorrections, "lastCommittedCorrections");
    }

    private static <T> Map<String, T> copyEntries(Map<String, T> entries, String name) {
        if (entries == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        Map<String, T> copy = new LinkedHashMap<>(entries.size());
        for (Map.Entry<String, T> entry : entries.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException(name + " contains a blank key");
            }
            T value = entry.getValue();
            if (value == null) {
                throw new IllegalArgumentException(name + " contains a null value for key '" + key + "'");
            }
            copy.put(key, value);
        }
        return Collections.unmodifiableMap(copy);
    }
}
