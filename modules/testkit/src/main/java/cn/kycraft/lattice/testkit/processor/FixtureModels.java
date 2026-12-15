package cn.kycraft.lattice.testkit.processor;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Declares the JDK-only validation, world metadata, and unpacking contracts for fixtures. */
public final class FixtureModels {
  public static final Duration WORLD_READY_BUDGET = Duration.ofSeconds(360);
  public static final Duration TEST_LIFECYCLE_BUDGET = Duration.ofSeconds(600);
  public static final Duration CLEANUP_BUDGET = Duration.ofSeconds(5);
  public static final Duration WRAPPER_BUDGET = Duration.ofSeconds(1200);

  private FixtureModels() {
    throw new AssertionError("no instances");
  }

  /** Supplies the consumer request fields checked against an allowed fixture. */
  public record ValidationRequest(String minecraftVersion, String testId, Set<String> tags) {
    /** Defensively copies the selected test tags. */
    public ValidationRequest {
      tags = Set.copyOf(Objects.requireNonNull(tags, "tags"));
    }
  }

  /** Holds a validated manifest and the checked source paths passed to the unpacker. */
  public record ValidatedFixture(
      FixtureManifest manifest, Path fixtureDirectory, Path archivePath) {}

  /** Holds the data version and dimensions observed after the copied world becomes ready. */
  public record LoadedWorldMetadata(int dataVersion, List<String> dimensions) {
    /** Defensively copies the observed dimension identifiers. */
    public LoadedWorldMetadata {
      dimensions = List.copyOf(Objects.requireNonNull(dimensions, "dimensions"));
    }
  }

  /** Identifies the stage to include in a fixture validation failure. */
  public enum ValidationStage { PREFLIGHT, WORLD_READY }

  /** Reports fixture validation details in the stable expected/actual/cause form. */
  public static final class ValidationException extends IOException {
    private final String fixtureId;
    private final ValidationStage stage;
    private final String expected;
    private final String actual;
    private final String causeDescription;

    /** Creates the stable fixture diagnostic with its structured expected and actual values. */
    public ValidationException(
        String fixtureId, ValidationStage stage, String expected, String actual, String causeDescription) {
      super("fixture=" + fixtureId + " stage=" + stageText(stage) + " expected=" + expected
          + " actual=" + actual + " cause=" + causeDescription);
      this.fixtureId = fixtureId;
      this.stage = stage;
      this.expected = expected;
      this.actual = actual;
      this.causeDescription = causeDescription;
    }

    private static String stageText(ValidationStage stage) {
      return switch (stage) {
        case PREFLIGHT -> "preflight";
        case WORLD_READY -> "world-ready";
      };
    }

    /** Returns the fixture identifier associated with this validation failure. */
    public String fixtureId() { return fixtureId; }

    /** Returns the fixture validation stage. */
    public ValidationStage stage() { return stage; }

    /** Returns the expected metadata or path value. */
    public String expected() { return expected; }

    /** Returns the observed metadata or path value. */
    public String actual() { return actual; }

    /** Returns the concise reason validation failed. */
    public String causeDescription() { return causeDescription; }
  }

  /** Validates the fixture manifest and archive before any game process starts. */
  public interface Validator {
    /** Validates schema and source data before launch and returns checked archive paths. */
    ValidatedFixture validatePreflight(
        Path fixtureDirectory, FixtureManifest manifest, ValidationRequest request)
        throws ValidationException;

    /** Compares loaded level metadata against the validated manifest after world readiness. */
    void verifyLoadedWorld(FixtureManifest manifest, LoadedWorldMetadata actual)
        throws ValidationException;
  }

  /** Unpacks a validated archive into the isolated saves directory for one test/backend pair. */
  public interface Unpacker {
    /** Creates one isolated Quick Play save and game directory for the planned execution. */
    PreparedFixture unpack(
        ValidatedFixture fixture,
        Path buildDirectory,
        String runId,
        String testIdSlug,
        String backend) throws IOException;
  }

  /** Holds the isolated game directory, loaded save directory, and Quick Play world id. */
  public record PreparedFixture(Path gameDirectory, Path worldDirectory, String worldId) {}
}
