package cn.kycraft.lattice.shader.v8;

import com.caoccao.javet.exceptions.BaseJavetScriptingException;
import com.caoccao.javet.exceptions.JavetException;
import com.caoccao.javet.exceptions.JavetScriptingError;
import com.caoccao.javet.exceptions.JavetTerminatedException;

/** A JavaScript or DSL-construction failure with the original source and cause. */
public final class ShaderScriptException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    /** The original diagnostic source name. */
    private final String sourceName;
    /** One-based source line, or zero when unavailable. */
    private final int line;
    /** One-based source column, or zero when unavailable. */
    private final int column;

    ShaderScriptException(String sourceName, int line, int column, String message, Throwable cause) {
        super(sourceName + (line > 0 ? ":" + line + ":" + column : "") + ": " + message, cause);
        this.sourceName = sourceName;
        this.line = line;
        this.column = column;
    }

    static ShaderScriptException from(String sourceName, JavetException cause) {
        // A builder may call back into JS several times. Prefer the innermost failing call site.
        JavetScriptingError location = null;
        for (Throwable error = cause; error != null; error = error.getCause()) {
            if (error instanceof JavetTerminatedException) {
                return new ShaderScriptException(sourceName, 0, 0, "V8 execution timed out", error);
            }
            if (error instanceof BaseJavetScriptingException script) {
                JavetScriptingError candidate = script.getScriptingError();
                if (sourceName.equals(candidate.getResourceName()) && candidate.getLineNumber() > 0) {
                    location = candidate;
                }
            }
        }
        if (location == null) return new ShaderScriptException(sourceName, 0, 0, cause.getMessage(), cause);
        return new ShaderScriptException(sourceName, location.getLineNumber(), location.getStartColumn() + 1,
                location.getDetailedMessage(), cause);
    }

    /**
     * Identifies the definition that failed.
     * @return the file path or source name supplied to the compiler
     */
    public String sourceName() { return sourceName; }

    /**
     * Locates the failure's line in the original source.
     * @return the one-based line, or zero when no source location is available
     */
    public int line() { return line; }

    /**
     * Locates the failure's column in the original source.
     * @return the one-based column, or zero when no source location is available
     */
    public int column() { return column; }
}
