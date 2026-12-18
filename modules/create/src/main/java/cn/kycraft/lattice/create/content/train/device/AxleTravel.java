package cn.kycraft.lattice.create.content.train.device;

/** Temporarily identify the real wheel cursors during their backend's movement call. */
public interface AxleTravel {
    AxleReference lattice$setReference(AxleReference reference);

    TrainDeviceManager lattice$setAxleOwner(TrainDeviceManager owner);
}
