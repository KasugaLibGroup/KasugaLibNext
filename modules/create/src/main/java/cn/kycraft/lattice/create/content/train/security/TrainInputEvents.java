package cn.kycraft.lattice.create.content.train.security;

import net.minecraft.resources.ResourceLocation;

import java.util.UUID;

/** Only approved runtime inputs. Signed speed is metres/second in fixed vehicle orientation. */
public final class TrainInputEvents {
    private TrainInputEvents() {}

    /** Acquisition coordinate identity; it changes when its physical longitudinal axis changes. */
    public record MotionFrame(UUID id, UUID forwardCarriageId, UUID reverseCarriageId) {
        public MotionFrame {
            java.util.Objects.requireNonNull(id);
            java.util.Objects.requireNonNull(forwardCarriageId);
            java.util.Objects.requireNonNull(reverseCarriageId);
        }
    }

    /** Captured from the selected cab's placement, never from its reverser handle. */
    public record CabReference(UUID cabId, MotionFrame frame, int direction) {
        public CabReference {
            java.util.Objects.requireNonNull(cabId);
            java.util.Objects.requireNonNull(frame);
            if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction");
        }

        public UUID leadingCarriageId() {
            return direction == 1 ? frame.forwardCarriageId() : frame.reverseCarriageId();
        }

        /** Input-boundary conversion to the reference frozen when monitoring was positioned. */
        public double speed(Speed sample) {
            if (!frame.equals(sample.frame())) throw new IllegalArgumentException("Motion frame changed");
            return sample.metersPerSecond() * direction;
        }

        public boolean accepts(JointPassage passage) {
            return frame.equals(passage.frame())
                    && (direction == 1 ? passage.forwardReference() : passage.reverseReference());
        }

        public int passageDirection(JointPassage passage) {
            if (!accepts(passage)) throw new IllegalArgumentException("Wrong axle reference");
            return passage.direction() * direction;
        }
    }

    public record Speed(double metersPerSecond, MotionFrame frame, CabReference cab, java.util.Map<UUID, String> deviceErrors) {
        public Speed(double metersPerSecond) {
            this(metersPerSecond, null, null, java.util.Map.of());
        }

        public Speed {
            if (!Double.isFinite(metersPerSecond)) throw new IllegalArgumentException("speed");
            deviceErrors = java.util.Map.copyOf(deviceErrors);
            if (cab != null && !cab.frame().equals(frame)) throw new IllegalArgumentException("frame");
        }
    }

    /** Stable acquisition model, separate from instantaneous speed and target curve inputs. */
    public record Model(cn.kycraft.lattice.create.content.train.drive.TrainGradeModel gradeModel) {
        public Model { java.util.Objects.requireNonNull(gradeModel); }
    }
    public static final CarriageEventBus.Type<Model> MODEL = type("vehicle_model", Model.class, true);

    public record SourceValidity(UUID selectedSource, boolean valid, String reason) {}

    public record JointLevel(boolean high) {}

    public record JointPassage(UUID eventId, int direction, MotionFrame frame,
            boolean forwardReference, boolean reverseReference) {
        public JointPassage(UUID eventId, int direction) {
            this(eventId, direction, null, false, false);
        }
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
                ResourceLocation.fromNamespaceAndPath("lattice", id), value, retained);
    }
}
