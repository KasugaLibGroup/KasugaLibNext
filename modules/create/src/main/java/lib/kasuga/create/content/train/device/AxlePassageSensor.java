package lib.kasuga.create.content.train.device;

/** A wayside edge point receiving committed axle passages from a train's TDS. */
public interface AxlePassageSensor {
    void onAxlePassage(TrainDeviceManager train, boolean towardsPrimary);
}
