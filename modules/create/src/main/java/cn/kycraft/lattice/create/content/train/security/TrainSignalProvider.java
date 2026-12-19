package cn.kycraft.lattice.create.content.train.security;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * Explicit acquisition contract. No implicit world, mode, signal or gravity lookup. New real-time
 * inputs into LKJ require prior discussion of source, purpose and update cadence.
 */
@FunctionalInterface
public interface TrainSignalProvider {
    Input sample();

    /**
     * Clear queued transient events when acquisition ownership changes; retain current levels as
     * baseline.
     */
    default void resetTransientInput() {}

    record Input(
            OptionalDouble speedKph,
            OptionalDouble distanceMeters,
            Optional<String> runningMode,
            OptionalInt locomotiveSignal,
            Optional<Boolean> insulatedJoint,
            long gameTick,
            List<TrainSignalMessage> messages) {
        public Input {
            messages = List.copyOf(messages);
        }

        public Input(
                OptionalDouble speedKph,
                OptionalDouble distanceMeters,
                Optional<String> runningMode,
                OptionalInt locomotiveSignal,
                Optional<Boolean> insulatedJoint) {
            this(
                    speedKph,
                    distanceMeters,
                    runningMode,
                    locomotiveSignal,
                    insulatedJoint,
                    Long.MIN_VALUE,
                    List.of());
        }

        public Input atTick(long tick) {
            return new Input(
                    speedKph,
                    distanceMeters,
                    runningMode,
                    locomotiveSignal,
                    insulatedJoint,
                    tick,
                    messages);
        }

        public static Input unavailable() {
            return new Input(
                    OptionalDouble.empty(),
                    OptionalDouble.empty(),
                    Optional.empty(),
                    OptionalInt.empty(),
                    Optional.empty());
        }
    }
}
