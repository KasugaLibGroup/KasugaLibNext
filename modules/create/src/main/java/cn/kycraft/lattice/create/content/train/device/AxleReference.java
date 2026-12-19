package cn.kycraft.lattice.create.content.train.device;

import java.util.UUID;

/** Passage metadata only. No world coordinate is delivered to a monitoring device. */
public record AxleReference(
        UUID carriageId,
        boolean forwardReference,
        boolean reverseReference,
        int direction,
        long tick) {
    public AxleReference {
        if (direction != 1 && direction != -1) throw new IllegalArgumentException("direction");
    }
}
