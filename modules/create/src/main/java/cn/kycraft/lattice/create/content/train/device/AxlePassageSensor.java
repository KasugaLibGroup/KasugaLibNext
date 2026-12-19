package cn.kycraft.lattice.create.content.train.device;

/** A wayside edge point receiving committed axle passages from a train's TDS. */
public interface AxlePassageSensor {
    default void onAxlePassage(
            TrainDeviceManager train, boolean towardsPrimary, AxleReference reference) {
        onAxlePassage(train, towardsPrimary);
    }

    void onAxlePassage(TrainDeviceManager train, boolean towardsPrimary);
}
