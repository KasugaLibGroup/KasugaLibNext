package lib.kasuga.create.content.train.security;

import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Only approved runtime inputs. Signed speed is metres/second in fixed vehicle orientation. */
public final class TrainInputEvents {
    private TrainInputEvents() {}

    public record Speed(double metersPerSecond) {
        public Speed {
            if (!Double.isFinite(metersPerSecond)) throw new IllegalArgumentException("speed");
        }
    }

    public record SourceValidity(UUID selectedSource, boolean valid, String reason) {}

    public record JointLevel(boolean high) {}

    public record JointPassage(UUID eventId, int direction) {
        public JointPassage {
            if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction");
        }
    }

    public record Signal(UUID signalId, boolean red, boolean valid) {}

    public static final CarriageEventBus.Type<Speed> SPEED = type("speed", Speed.class, false);
    public static final CarriageEventBus.Type<SourceValidity> VALIDITY =
            type("source_validity", SourceValidity.class, true);
    public static final CarriageEventBus.Type<JointLevel> JOINT_LEVEL =
            type("joint_level", JointLevel.class, true);
    public static final CarriageEventBus.Type<JointPassage> JOINT =
            type("joint_passage", JointPassage.class, false);
    public static final CarriageEventBus.Type<Signal> SIGNAL_TEST =
            type("signal_test", Signal.class, true);

    private static <T> CarriageEventBus.Type<T> type(String id, Class<T> value, boolean retained) {
        return new CarriageEventBus.Type<>(
                ResourceLocation.fromNamespaceAndPath("kasuga_lib", id), value, retained);
    }
}
