package cn.kycraft.lattice.testkit.processor;

import java.util.List;
import java.util.Objects;

/** Describes the schema-v1 compile-time test manifest without loading test classes. */
public record TestManifest(int schemaVersion, List<Entry> entries) {
  /** Defensively copies the ordered manifest entries. */
  public TestManifest {
    entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
  }

  /** Describes one annotated test class in manifest field order. */
  public record Entry(
      String id,
      String className,
      List<String> tags,
      String fixtureId,
      List<String> backends,
      List<String> requires) {
    /** Defensively copies each annotation array while retaining its declaration order. */
    public Entry {
      tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
      backends = List.copyOf(Objects.requireNonNull(backends, "backends"));
      requires = List.copyOf(Objects.requireNonNull(requires, "requires"));
    }
  }
}
