package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.function.Function;

final class ScriptContentProjectile extends ThrowableProjectile implements ScriptEntityLifecycle.Owner {
    record Definition(float width, float height, int trackingRange, int lifetime, float gravity, float damage,
                      boolean discardOnHit, boolean persistent, ScriptEntityVisual visual) {
        static Definition parse(JsonObject value, Function<String, ScriptEntityVisual> renderers) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(value);
            Definition result = new Definition(options.number("width", .25F, .01F, 8), options.number("height", .25F, .01F, 8),
                    options.integer("trackingRange", 8, 1, 32), options.integer("lifetime", 200, 1, 72_000),
                    options.number("gravity", .03F, 0, 4), options.number("damage", 0, 0, 2048),
                    options.flag("discardOnHit", true), options.flag("persistent", true),
                    ScriptEntityVisual.read(options, renderers));
            options.finish();
            return result;
        }
    }

    private final ScriptEntityLifecycle scripting;
    private final Definition definition;
    private int age;

    @SuppressWarnings("unchecked")
    ScriptContentProjectile(EntityType<?> type, Level level, ScriptContentRegistration content, ResourceLocation id,
                            Definition definition) {
        super((EntityType<? extends ThrowableProjectile>) type, level);
        this.definition = definition;
        scripting = new ScriptEntityLifecycle(this, content, id, definition.visual().model());
    }

    @Override public ScriptEntityLifecycle scripting() { return scripting; }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected double getDefaultGravity() { return definition.gravity(); }

    @Override public void tick() {
        if (!level().isClientSide() && age++ >= definition.lifetime()) {
            discard();
            return;
        }
        super.tick();
        scripting.tick();
    }

    @Override protected void onHit(HitResult hit) {
        super.onHit(hit);
        if (level().isClientSide()) return;
        scripting.behavior("projectile_hit", () -> ScriptGameEventBridge.projectileHit(this, hit));
        if (definition.discardOnHit()) discard();
    }

    @Override protected void onHitEntity(EntityHitResult hit) {
        if (!level().isClientSide() && definition.damage() > 0) {
            hit.getEntity().hurt(damageSources().thrown(this, getOwner()), definition.damage());
        }
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) {
        super.readAdditionalSaveData(data);
        age = Math.clamp(data.getInt("LatticeProjectileAge"), 0, definition.lifetime());
        scripting.loadedFromData();
    }

    @Override protected void addAdditionalSaveData(CompoundTag data) {
        super.addAdditionalSaveData(data);
        data.putInt("LatticeProjectileAge", age);
    }

    @Override public void onAddedToLevel() {
        super.onAddedToLevel();
        scripting.added();
    }

    @Override public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        scripting.removed();
    }

    @Override public void setLevelCallback(EntityInLevelCallback callback) {
        super.setLevelCallback(callback);
        scripting.levelCallback(callback);
    }
}
