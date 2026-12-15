package cn.kycraft.lattice.testkit.processor;

import java.util.List;
import java.util.Objects;

/** Describes every required field in the strict schema-v1 fixture.json document. */
public record FixtureManifest(
    int schemaVersion,
    String id,
    String relativePath,
    String sha256,
    String minecraftVersion,
    int dataVersion,
    List<String> dimensions,
    List<String> allowedTestIds,
    List<String> allowedTags,
    boolean experimentalSettings,
    String source,
    String license) {
  /** Defensively copies all manifest arrays. */
  public FixtureManifest {
    dimensions = immutableList(dimensions);
    allowedTestIds = immutableList(allowedTestIds);
    allowedTags = immutableList(allowedTags);
  }

  private static List<String> immutableList(List<String> values) {
    return List.copyOf(Objects.requireNonNull(values, "list"));
  }
}
