package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;

/**
 * 一次内容解码的结果。成功时携带不可变定义且不含 ERROR；失败时定义为空且至少有一条 ERROR。
 * diagnostics 做防御复制且不可变，元素不允许为 null。
 */
public record IkParseResult(
        /** 单位：无。成功时存在的 canonical 定义；失败时为空。 */
        Optional<IkAssetDefinition> definition,
        /** 单位：无。不可变诊断列表；失败结果至少含一条 ERROR。 */
        List<IkDiagnostic> diagnostics) {

    /**
     * 创建解码结果并防御复制诊断。成功结果不能含 ERROR，失败结果至少需要一条 ERROR。
     *
     * @param definition 成功时的定义，失败时传入空 Optional
     * @param diagnostics 诊断列表，不能为 null 或含 null 元素
     * @throws IllegalArgumentException 若实参为 null，或定义与诊断级别不一致
     */
    public IkParseResult {
        if (definition == null) {
            throw new IllegalArgumentException("definition optional must not be null");
        }
        if (diagnostics == null) {
            throw new IllegalArgumentException("diagnostics must not be null");
        }
        List<IkDiagnostic> copy = new ArrayList<>(diagnostics.size());
        boolean hasError = false;
        for (IkDiagnostic diagnostic : diagnostics) {
            if (diagnostic == null) {
                throw new IllegalArgumentException("diagnostics must not contain null elements");
            }
            if (diagnostic.severity() == IkDiagnostic.Severity.ERROR) {
                hasError = true;
            }
            copy.add(diagnostic);
        }
        diagnostics = List.copyOf(copy);
        if (definition.isPresent() && hasError) {
            throw new IllegalArgumentException("a successful result must not carry ERROR diagnostics");
        }
        if (definition.isEmpty() && !hasError) {
            throw new IllegalArgumentException("a failed result must carry an ERROR diagnostic");
        }
    }

    /** 单位：无。成功结果只能携带一个定义和零条 ERROR。 */
    public static IkParseResult success(IkAssetDefinition definition) {
        if (definition == null) {
            throw new IllegalArgumentException("successful definition must not be null");
        }
        return new IkParseResult(Optional.of(definition), List.of());
    }

    /** 单位：无。失败结果只携带诊断，不携带半成品定义。 */
    public static IkParseResult failure(IkDiagnostic diagnostic) {
        if (diagnostic == null) {
            throw new IllegalArgumentException("failure diagnostic must not be null");
        }
        return new IkParseResult(Optional.empty(), List.of(diagnostic));
    }

    /** 单位：无。是否存在可用定义。 */
    public boolean isSuccess() {
        return definition.isPresent();
    }
}
