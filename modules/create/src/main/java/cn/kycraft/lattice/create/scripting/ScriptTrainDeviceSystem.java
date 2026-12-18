package cn.kycraft.lattice.create.scripting;

import cn.kycraft.lattice.create.content.train.device.TrainDeviceManager;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceSystem;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.function.BiConsumer;

final class ScriptTrainDeviceSystem extends TrainDeviceSystem {
    private final ResourceLocation type;
    private final int interval;
    private final BiConsumer<MinecraftServer, Map<String, Object>> events;
    private String data;

    ScriptTrainDeviceSystem(TrainDeviceManager manager, ResourceLocation type, String initialData, int interval,
                            BiConsumer<MinecraftServer, Map<String, Object>> events) {
        super(manager);
        this.type = type;
        data = initialData;
        this.interval = interval;
        this.events = events;
    }

    String data() { return data; }
    void data(String value) { data = value; }

    @Override protected void writeData(CompoundTag tag) { tag.putString("json", data); }

    @Override protected void readData(CompoundTag tag, int version) {
        if (tag.contains("json", Tag.TAG_STRING)) data = tag.getString("json");
    }

    @Override public void initializeServer(Level level) { emit(level, "initialize"); }

    @Override public void tick(Level level) {
        super.tick(level);
        if (interval > 0 && level.getGameTime() % interval == 0) emit(level, "tick");
    }

    private void emit(Level level, String phase) {
        if (!(level instanceof ServerLevel server)) return;
        events.accept(server.getServer(), Map.of("event", "create.device", "phase", phase, "id", type.toString(),
                "train", getManager().getTrain().id.toString(), "dimension", level.dimension().location().toString(),
                "tick", (double) level.getGameTime()));
    }
}
