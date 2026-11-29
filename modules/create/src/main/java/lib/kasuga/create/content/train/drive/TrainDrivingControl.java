package lib.kasuga.create.content.train.drive;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** One instance per consist. First observation freezes the selected input for this game tick. */
public final class TrainDrivingControl {
    private final Map<UUID, CabCommand> inputs = new HashMap<>();
    private UUID selected;
    private long sampledTick = Long.MIN_VALUE;
    private Optional<CabCommand> sampled = Optional.empty();

    public synchronized void submit(UUID cab, CabCommand command) {
        inputs.put(Objects.requireNonNull(cab), Objects.requireNonNull(command));
    }

    public synchronized void select(UUID cab) {
        if (!inputs.containsKey(cab)) throw new IllegalArgumentException("Cab has no input");
        selected = cab;
    }

    /** Return control to the host mod, retaining the cabs' latest handle positions. */
    public synchronized void release() {
        selected = null;
    }

    public synchronized void remove(UUID cab) {
        inputs.remove(cab);
        if (Objects.equals(cab, selected)) selected = null;
    }

    public synchronized Optional<CabCommand> command(long gameTick) {
        if (sampledTick != gameTick) {
            sampledTick = gameTick;
            sampled = Optional.ofNullable(inputs.get(selected));
        }
        return sampled;
    }
}
