package cn.kycraft.lattice.scripting.game.client;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.effect.EffectHandle;
import cn.kycraft.lattice.rendering.effect.builtin.BillboardBlendMode;
import cn.kycraft.lattice.rendering.effect.builtin.BillboardEffect;
import cn.kycraft.lattice.rendering.effect.builtin.BillboardEffects;
import cn.kycraft.lattice.rendering.effect.builtin.blackhole.BlackHoleEffect;
import cn.kycraft.lattice.rendering.effect.builtin.blackhole.BlackHoleEffects;
import cn.kycraft.lattice.scripting.game.ScriptRenderEffect;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ScriptRenderClient {
    private ScriptRenderClient() {}

    public static ScriptRenderEffect.Effect blackHole(Vec3 position, float radius, float influence, float distortion,
                                                       float glow, boolean depthTest) {
        ClientLevel level = ScriptGameClient.level();
        BlackHoleEffect effect = BlackHoleEffect.builder(ResourceLocation.fromNamespaceAndPath(Lattice.MODID,
                        "script/black_hole/" + UUID.randomUUID()), position)
                .eventHorizonRadius(radius).influenceRadius(influence).distortionStrength(distortion)
                .glowStrength(glow).depthTest(depthTest).build();
        return new BlackHole(level, BlackHoleEffects.register(effect));
    }

    public static ScriptRenderEffect.Effect billboard(BillboardBlendMode blend, BillboardEffect effect) {
        ClientLevel level = ScriptGameClient.level();
        EffectHandle<BillboardEffect> handle = BillboardEffects.spawnManaged(blend, effect);
        return new ScriptRenderEffect.Effect() {
            @Override public boolean isClosed() {
                if (level != ScriptGameClient.currentLevel()) close();
                return !handle.isActive() || !effect.isAlive();
            }

            @Override public Map<String, Object> snapshot() {
                Vec3 position = effect.position(1);
                return Map.of("type", "billboard", "closed", isClosed(), "position", List.of(position.x, position.y, position.z),
                        "age", effect.age(), "lifetime", effect.lifetime(), "texture", effect.texture().toString());
            }

            @Override public void move(Vec3 position) { effect.moveTo(position); }
            @Override public void close() { handle.remove(); }
        };
    }

    public static int particles(ResourceLocation dimension, Vec3 pos, JsonObject definition, int count,
                                double spread, double speed) {
        ClientLevel level = ScriptGameClient.level();
        if (!level.dimension().location().equals(dimension)) throw new IllegalArgumentException("Client dimension is not loaded");
        ParticleOptions particle = ParticleTypes.CODEC.parse(level.registryAccess().createSerializationContext(JsonOps.INSTANCE),
                definition).getOrThrow();
        for (int i = 0; i < count; i++) {
            level.addParticle(particle, pos.x + level.random.nextGaussian() * spread, pos.y + level.random.nextGaussian() * spread,
                    pos.z + level.random.nextGaussian() * spread, level.random.nextGaussian() * speed,
                    level.random.nextGaussian() * speed, level.random.nextGaussian() * speed);
        }
        return count;
    }

    private static final class BlackHole implements ScriptRenderEffect.Effect {
        private final ClientLevel level;
        private final BlackHoleEffects.Registration registration;
        private boolean closed;

        private BlackHole(ClientLevel level, BlackHoleEffects.Registration registration) {
            this.level = level;
            this.registration = registration;
        }

        @Override public boolean isClosed() {
            if (level != ScriptGameClient.currentLevel()) close();
            return closed;
        }

        @Override public Map<String, Object> snapshot() {
            BlackHoleEffect effect = registration.effect();
            return Map.of("type", "black_hole", "closed", isClosed(), "radius", effect.eventHorizonRadius(),
                    "position", List.of(effect.position().x, effect.position().y, effect.position().z));
        }

        @Override public void move(Vec3 position) {
            registration.update(registration.effect().toBuilder().position(position).build());
        }

        @Override public void close() {
            if (closed) return;
            closed = true;
            registration.close();
        }
    }
}
