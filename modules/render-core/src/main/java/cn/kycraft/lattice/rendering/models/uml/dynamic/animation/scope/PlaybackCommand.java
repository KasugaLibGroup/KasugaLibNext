package cn.kycraft.lattice.rendering.models.uml.dynamic.animation.scope;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Closed command set accepted by the scope command transaction. */
public sealed interface PlaybackCommand permits
        PlaybackCommand.Play,
        PlaybackCommand.Stop,
        PlaybackCommand.Pause,
        PlaybackCommand.Resume,
        PlaybackCommand.Seek,
        PlaybackCommand.SetSpeed,
        PlaybackCommand.SetBoundaryPolicy,
        PlaybackCommand.Replace {

    /**
     * Starts a new playback using the selected definition and optional placement override.
     *
     * @param definitionId definition to instantiate
     * @param parentId existing parent instance, or empty for a root playback
     * @param placementStart finite parent-local start in seconds, or empty to keep the definition's start
     * @param speed finite non-negative source time multiplier
     */
    record Play(
            String definitionId,
            Optional<PlaybackInstanceId> parentId,
            Optional<Double> placementStart,
            double speed
    ) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         * @throws IllegalArgumentException if the placement start or speed is invalid
         */
        public Play {
            Objects.requireNonNull(definitionId, "definitionId");
            parentId = Objects.requireNonNull(parentId, "parentId");
            placementStart = Objects.requireNonNull(placementStart, "placementStart");
            placementStart.ifPresent(value -> {
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException("placementStart must be finite");
                }
            });
            requireSpeed(speed);
        }
    }

    /**
     * Stops one playback and its descendants.
     *
     * @param instanceId root of the subtree to remove
     */
    record Stop(PlaybackInstanceId instanceId) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         */
        public Stop {
            Objects.requireNonNull(instanceId, "instanceId");
        }
    }

    /**
     * Pauses one playback and its descendants.
     *
     * @param instanceId root of the subtree to pause
     */
    record Pause(PlaybackInstanceId instanceId) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         */
        public Pause {
            Objects.requireNonNull(instanceId, "instanceId");
        }
    }

    /**
     * Resumes one playback and its descendants.
     *
     * @param instanceId root of the subtree to resume
     */
    record Resume(PlaybackInstanceId instanceId) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         */
        public Resume {
            Objects.requireNonNull(instanceId, "instanceId");
        }
    }

    /**
     * Moves an instance to a source-local time without seeking the root timeline.
     *
     * @param instanceId instance to seek
     * @param sourceTime finite non-negative source time in seconds
     */
    record Seek(PlaybackInstanceId instanceId, double sourceTime) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         * @throws IllegalArgumentException if the source time is invalid
         */
        public Seek {
            Objects.requireNonNull(instanceId, "instanceId");
            if (!Double.isFinite(sourceTime) || sourceTime < 0.0) {
                throw new IllegalArgumentException("sourceTime must be finite and non-negative");
            }
        }
    }

    /**
     * Changes the source time multiplier for one instance.
     *
     * @param instanceId instance to update
     * @param speed finite non-negative source time multiplier
     */
    record SetSpeed(PlaybackInstanceId instanceId, double speed) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         * @throws IllegalArgumentException if the speed is invalid
         */
        public SetSpeed {
            Objects.requireNonNull(instanceId, "instanceId");
            requireSpeed(speed);
        }
    }

    /**
     * Changes one instance's source boundary policy.
     *
     * @param instanceId instance to update
     * @param sourceBoundaryPolicy replacement source boundary policy
     */
    record SetBoundaryPolicy(
            PlaybackInstanceId instanceId,
            PlaybackBoundaryPolicy sourceBoundaryPolicy
    ) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         */
        public SetBoundaryPolicy {
            Objects.requireNonNull(instanceId, "instanceId");
            Objects.requireNonNull(sourceBoundaryPolicy, "sourceBoundaryPolicy");
        }
    }

    /**
     * Requests a different definition for an existing instance.
     *
     * @param instanceId instance to retain
     * @param definitionId replacement definition ID
     */
    record Replace(PlaybackInstanceId instanceId, String definitionId) implements PlaybackCommand {
        /**
         * Creates the command payload. Target and definition availability are checked when applied.
         *
         * @throws NullPointerException if a reference argument is null
         */
        public Replace {
            Objects.requireNonNull(instanceId, "instanceId");
            Objects.requireNonNull(definitionId, "definitionId");
        }
    }

    private static void requireSpeed(double speed) {
        if (!Double.isFinite(speed) || speed < 0.0) {
            throw new IllegalArgumentException("speed must be finite and non-negative");
        }
    }

    /**
     * Lists the command types supported by the playback command set.
     *
     * @return immutable list of supported command classes
     */
    static List<Class<? extends PlaybackCommand>> kinds() {
        return List.of(
                Play.class, Stop.class, Pause.class, Resume.class, Seek.class,
                SetSpeed.class, SetBoundaryPolicy.class, Replace.class);
    }
}
