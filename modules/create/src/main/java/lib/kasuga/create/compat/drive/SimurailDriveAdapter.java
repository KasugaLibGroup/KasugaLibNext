package lib.kasuga.create.compat.drive;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import lib.kasuga.create.content.train.drive.CabCommand;
import lib.kasuga.create.content.train.drive.TrainDrivingControl;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.WeakHashMap;

/** Re-resolve the bogey group after uncoupling. Rebuilt groups start with native control. */
public final class SimurailDriveAdapter {
    private static final Map<PhysicsBogeyGroup, TrainDrivingControl> GROUPS = new WeakHashMap<>();

    private SimurailDriveAdapter() {}

    public static synchronized TrainDrivingControl controls(PhysicsBogeyGroup group) {
        return GROUPS.computeIfAbsent(Objects.requireNonNull(group), ignored -> new TrainDrivingControl());
    }

    public static synchronized Optional<CabCommand> command(PhysicsBogeyGroup group, long tick) {
        var controls = GROUPS.get(group);
        return controls == null ? Optional.empty() : controls.command(tick);
    }

    public static float stressMultiplier(CabCommand command) {
        return (float) command.traction();
    }

    public static float groupBrake(CabCommand command) {
        return (float) command.brake();
    }

    /** Simurail multiplies kinetic RPM, facing axis sign and stress sign to get wheel target speed. */
    public static float stressSign(CabCommand command, float rpm, int facingSign, boolean bogeyReversed) {
        double direction = bogeyReversed ? -command.signedTraction() : command.signedTraction();
        return (float) Math.signum(direction * rpm * facingSign);
    }
}
