package cn.kycraft.lattice.rendering.models.uml.dynamic.ik.codec;

import java.nio.charset.CharacterCodingException;

import cn.kycraft.lattice.rendering.models.uml.dynamic.ik.IkAssetDefinition;

/**
 * 独立 IK 资产的严格内容解码入口。
 *
 * <p>本类只接收调用方已经读入的 JSON 字符串或 UTF-8 字节：不处理文件、路径、流、清单、重载、
 * Skeleton、Bone 或全局注册表。输入错误统一返回 {@link IkParseResult} 中的 ERROR 诊断，
 * 不抛未分类异常；成功结果与 ERROR 诊断互斥。UTF-8 严格解码，JSON token 遍历限制深度并检测
 * 每一层的重复键。</p>
 *
 * <p>unit 语义：输入 {@code units} 必须恰好是 length=pixel、angle=degree；几何长度除以 16 一次，
 * 角度转弧度一次，然后交给 canonical record。省略字段使用 §4.0/§4.3 的 canonical 默认值，
 * 默认值不会被再次换算。</p>
 */
public final class IkAssetParser {

    private IkAssetParser() {
    }

    /** 单位：无。使用模块默认 8 MiB / 64 层选项解析 JSON 文本。 */
    public static IkParseResult parse(String json) {
        return parse(json, IkParseOptions.defaults());
    }

    /** 单位：无。使用模块默认 8 MiB / 64 层选项解析 UTF-8 字节。 */
    public static IkParseResult parse(byte[] utf8) {
        return parse(utf8, IkParseOptions.defaults());
    }

    /** 单位：无。严格解析 JSON 文本；null 输入或选项返回分类诊断而不是抛出。 */
    public static IkParseResult parse(String json, IkParseOptions options) {
        if (options == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "parse options must not be null");
        }
        if (json == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "json input must not be null");
        }
        try {
            long byteLength = IkAssetJsonDecoder.utf8Length(json, "$");
            if (byteLength > options.maximumBytes()) {
                return failure(IkDiagnostic.Code.LIMIT_EXCEEDED, "$",
                        "UTF-8 input is " + byteLength + " bytes, exceeding maximumBytes " + options.maximumBytes());
            }
            IkAssetJsonDecoder.requireNoRawControlCharacters(json);
            IkAssetDefinition definition = IkAssetJsonDecoder.decode(json, options);
            return IkParseResult.success(definition);
        } catch (IkAssetJsonDecoder.ParseFailure failure) {
            return IkParseResult.failure(failure.diagnostic());
        } catch (StackOverflowError overflow) {
            return failure(IkDiagnostic.Code.LIMIT_EXCEEDED, "$",
                    "nesting exceeds the available stack");
        } catch (RuntimeException exception) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$",
                    "unclassified decoding failure: " + describe(exception));
        }
    }

    /** 单位：无。严格 UTF-8 解码后再解析；畸形/不可映射字节不替换，返回 INVALID_UTF8。 */
    public static IkParseResult parse(byte[] utf8, IkParseOptions options) {
        if (options == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "parse options must not be null");
        }
        if (utf8 == null) {
            return failure(IkDiagnostic.Code.INVALID_VALUE, "$", "utf8 input must not be null");
        }
        if (utf8.length > options.maximumBytes()) {
            return failure(IkDiagnostic.Code.LIMIT_EXCEEDED, "$",
                    "UTF-8 input is " + utf8.length + " bytes, exceeding maximumBytes " + options.maximumBytes());
        }
        String json;
        try {
            json = IkAssetJsonDecoder.decodeUtf8(utf8);
        } catch (CharacterCodingException exception) {
            return failure(IkDiagnostic.Code.INVALID_UTF8, "$",
                    "input is not strict UTF-8: " + describe(exception));
        }
        return parse(json, options);
    }

    private static IkParseResult failure(IkDiagnostic.Code code, String path, String message) {
        return IkParseResult.failure(new IkDiagnostic(IkDiagnostic.Severity.ERROR, code, path, message));
    }

    private static String describe(Throwable throwable) {
        String message = throwable.getMessage();
        return message == null || message.isBlank() ? throwable.getClass().getSimpleName() : message;
    }
}
