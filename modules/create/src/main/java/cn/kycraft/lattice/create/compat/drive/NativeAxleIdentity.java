package cn.kycraft.lattice.create.compat.drive;

import java.util.UUID;

/** Physical carriage owning a native axle; no track position crosses this boundary. */
public interface NativeAxleIdentity {
    UUID lattice$carriageId();
}
