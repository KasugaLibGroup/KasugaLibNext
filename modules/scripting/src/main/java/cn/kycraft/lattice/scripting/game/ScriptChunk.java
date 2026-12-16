package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

import java.util.UUID;

public final class ScriptChunk implements ReusableScriptHandle {
    private static final TicketType<UUID> TICKET = TicketType.create("lattice_script_chunk", UUID::compareTo);
    private final ScriptGame game;
    private final ResourceLocation dimension;
    private final ChunkPos position;
    private @Nullable Lease active;

    ScriptChunk(ScriptGame game, ResourceLocation dimension, ChunkPos position) {
        this.game = game;
        this.dimension = dimension;
        this.position = position;
    }

    @Api public String dimension() { return dimension.toString(); }
    @Api public int x() { return position.x; }
    @Api public int z() { return position.z; }

    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> ScriptWorld.chunkSnapshot(game.runtime.level(dimension), position.x, position.z));
    }

    @Api
    public void pin(String mode, ScriptFunction callback) throws ScriptException {
        int radius = switch (mode) {
            case "full" -> 0;
            case "block_ticking" -> 1;
            case "entity_ticking" -> 2;
            default -> throw new IllegalArgumentException("Unknown chunk ticket mode: " + mode);
        };
        game.call(callback, () -> {
            if (active != null && !active.isClosed()) return false;
            ServerLevel level = game.runtime.level(dimension);
            BlockPos origin = new BlockPos(Math.multiplyExact(position.x, 16), level.getMinBuildHeight(), Math.multiplyExact(position.z, 16));
            if (!level.isInWorldBounds(origin)) throw new IllegalArgumentException("Chunk is outside the world");
            Lease lease = new Lease(level, position, radius);
            game.hostResources.add(lease);
            level.getChunkSource().addRegionTicket(TICKET, position, radius, lease.id);
            lease.open = true;
            active = lease;
            return true;
        });
    }

    @Api
    public void release(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            if (active == null || active.isClosed()) return false;
            active.close();
            active = null;
            return true;
        });
    }

    private static final class Lease implements ScriptHostResources.Resource {
        private final UUID id = UUID.randomUUID();
        private final ServerLevel level;
        private final ChunkPos position;
        private final int radius;
        private boolean open;

        Lease(ServerLevel level, ChunkPos position, int radius) {
            this.level = level;
            this.position = position;
            this.radius = radius;
        }

        @Override public boolean isClosed() { return !open; }

        @Override public boolean isIn(ServerLevel level) { return this.level == level; }

        @Override public void close() {
            if (!open) return;
            level.getChunkSource().removeRegionTicket(TICKET, position, radius, id);
            open = false;
        }
    }
}
