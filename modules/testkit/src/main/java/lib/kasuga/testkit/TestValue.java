package lib.kasuga.testkit;

/** Represents an immutable value whose JSON form uses only strict JSON values. */
public interface TestValue {
    /** Returns a JSON null, boolean, number, string, array, or string-key object value. */
    Object toJsonValue();

    /** Converts a strict JSON-compatible value into a test value. */
    static TestValue of(Object value) {
        throw new UnsupportedOperationException();
    }
}
