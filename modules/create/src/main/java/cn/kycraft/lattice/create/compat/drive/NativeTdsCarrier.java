package cn.kycraft.lattice.create.compat.drive;

import com.simibubi.create.AllBlocks;
import com.simibubi.create.content.trains.entity.*;

import cn.kycraft.lattice.create.compat.createconsist.CarriageIdentity;

import java.util.*;

/**
 * Compatibility host for a native rigid body that has no Create train. This is NEVER registered in
 * Create.RAILWAYS, advanced on a track, rendered, or used as a source of speed/geometry. Existing
 * TDS systems can use its stable carriage membership; execution remains in the native body adapter.
 */
public final class NativeTdsCarrier {
    private NativeTdsCarrier() {}

    private static final class HostTrain extends Train {
        HostTrain(UUID id, Carriage carriage) {
            super(id, null, null, new ArrayList<>(List.of(carriage)), new ArrayList<>(), true, 0);
        }
    }

    public static boolean owns(Train train) {
        return train instanceof HostTrain;
    }

    public static Train create(UUID bodyId, UUID trainId) {
        var carriage =
                new Carriage(new CarriageBogey(AllBlocks.SMALL_BOGEY.get(), false, null), null, 0);
        ((CarriageIdentity) carriage).lattice$setCarriageId(Objects.requireNonNull(bodyId));
        return new HostTrain(Objects.requireNonNull(trainId), carriage);
    }
}
