package cn.kycraft.lattice.testkit;

import java.util.Objects;

/** Holds the report-relative path of captured screenshot evidence. */
public final class EvidenceRef {
    private final String relativePath;

    /** Creates an evidence reference for testkit-owned capture data. */
    EvidenceRef(String relativePath) {
        this.relativePath = Objects.requireNonNull(relativePath, "relativePath");
    }

    /** Returns the report-relative path for this evidence. */
    public String relativePath() {
        return relativePath;
    }
}
