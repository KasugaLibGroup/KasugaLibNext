package cn.kycraft.lattice.scripting;

public class ScriptException extends Exception {
    public ScriptException(Exception e) {
        super(e);
    }

    public ScriptException(String s) {
        super(s);
    }
}
