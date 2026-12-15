package cn.kycraft.lattice.testkit;

/** Collects evidence references for the current test result. */
public interface EvidenceCollector {
    /** Adds an evidence reference to the current result. */
    void add(EvidenceRef evidence);
}
