package cn.kycraft.lattice.create.content.train.device;

import java.util.UUID;

/**
 * Registration contract for devices managed by a train system. Use the server thread and keep the
 * returned connection for the corresponding device attachment.
 *
 * @param <D> configuration or capability object supplied by the device
 */
public interface ITrainDeviceRegistration<D> {
    /**
     * Registers a device at a location in the receiving system.
     *
     * @param location stable carriage-local position and current route
     * @param deviceId identifier used by the system for this device
     * @param device device-specific registration input
     * @return the connection to close when this attachment ends
     */
    Connection register(TrainDeviceLocation location, UUID deviceId, D device);

    /** Owns one registered device attachment in a train system. */
    interface Connection extends AutoCloseable {
        /** @return the carriage-local location and route associated with this connection */
        TrainDeviceLocation location();

        /** @return the registered device identifier */
        UUID deviceId();

        /** Releases resources and registration state owned by this connection. */
        @Override
        void close();
    }
}
