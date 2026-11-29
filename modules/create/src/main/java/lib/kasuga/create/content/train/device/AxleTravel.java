package lib.kasuga.create.content.train.device;

/** Temporarily identify the real wheel cursors during their backend's movement call. */
public interface AxleTravel {
    TrainDeviceManager kasuga$setAxleOwner(TrainDeviceManager owner);
}
