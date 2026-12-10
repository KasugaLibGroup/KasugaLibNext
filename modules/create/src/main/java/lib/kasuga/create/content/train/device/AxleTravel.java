package lib.kasuga.create.content.train.device;

/** Temporarily identify the real wheel cursors during their backend's movement call. */
public interface AxleTravel {
    AxleReference kasuga$setReference(AxleReference reference);

    TrainDeviceManager kasuga$setAxleOwner(TrainDeviceManager owner);
}
