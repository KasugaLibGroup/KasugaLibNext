package cn.kycraft.lattice.create.content.train.device;

import java.util.UUID;

/** Implemented directly by each system; location scopes every registration. */
public interface ITrainDeviceRegistration<D> {
    Connection register(TrainDeviceLocation location, UUID deviceId, D device);

    interface Connection extends AutoCloseable {
        TrainDeviceLocation location();

        UUID deviceId();

        @Override
        void close();
    }
}
