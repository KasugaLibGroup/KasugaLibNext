package cn.kycraft.lattice.create.compat.createconsist;

import com.simibubi.create.content.trains.entity.Train;

/** {@link TrainAssembly} 的取用入口，避免各调用点自己 new。 */
public final class TrainAssemblies {

    private TrainAssemblies() {}

    public static TrainAssembly get() {
        return CreateTrainAssembly.INSTANCE;
    }

    public static java.util.List<java.util.UUID> carriageIds(Train train) {
        return get().carriageIds(train);
    }

    public record Ownership(
            com.simibubi.create.content.trains.entity.Train train,
            com.simibubi.create.content.trains.entity.Carriage carriage,
            int carriageIndex) {}

    public static java.util.UUID identity(
            com.simibubi.create.content.trains.entity.Carriage carriage) {
        return carriage instanceof CarriageIdentity identity ? identity.lattice$carriageId() : null;
    }

    /**
     * Resolves current membership by the existing persistent identity, never by a remembered index.
     */
    public static java.util.Optional<Ownership> resolve(
            java.util.Collection<Train> trains, java.util.UUID carriageId) {
        Ownership found = null;
        for (Train train : trains)
            for (int i = 0; i < train.carriages.size(); i++)
                if (carriageId.equals(identity(train.carriages.get(i)))) {
                    if (found != null) return java.util.Optional.empty();
                    found = new Ownership(train, train.carriages.get(i), i);
                }
        return java.util.Optional.ofNullable(found);
    }

    public static java.util.Optional<Ownership> resolve(java.util.UUID carriageId) {
        return resolve(com.simibubi.create.Create.RAILWAYS.trains.values(), carriageId);
    }
}
