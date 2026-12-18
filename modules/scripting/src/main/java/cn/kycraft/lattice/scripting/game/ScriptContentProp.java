package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonObject;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;

import java.util.function.Function;

final class ScriptContentProp extends Entity implements ScriptEntityLifecycle.Owner {
    record Definition(float width, float height, int trackingRange, float gravity, float drag, int seats,
                      boolean collidable, boolean pickable, boolean persistent, ScriptEntityVisual visual) {
        static Definition parse(JsonObject value, Function<String, ScriptEntityVisual> renderers) {
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(value);
            Definition result = new Definition(options.number("width", .6F, .01F, 32), options.number("height", 1, .01F, 32),
                    options.integer("trackingRange", 8, 1, 32), options.number("gravity", 0, 0, 4),
                    options.number("drag", 1, 0, 1), options.integer("seats", 0, 0, 8), options.flag("collidable", false),
                    options.flag("pickable", true), options.flag("persistent", true),
                    ScriptEntityVisual.read(options, renderers));
            options.finish();
            return result;
        }
    }

    private final ScriptEntityLifecycle scripting;
    private final Definition definition;

    ScriptContentProp(EntityType<?> type, Level level, ScriptContentRegistration content, ResourceLocation id,
                      Definition definition) {
        super(type, level);
        this.definition = definition;
        scripting = new ScriptEntityLifecycle(this, content, id, definition.visual().model());
    }

    @Override public ScriptEntityLifecycle scripting() { return scripting; }
    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}
    @Override protected double getDefaultGravity() { return definition.gravity(); }
    @Override public boolean isPickable() { return !isRemoved() && definition.pickable(); }
    @Override public boolean canBeCollidedWith() { return !isRemoved() && definition.collidable(); }
    @Override protected boolean canAddPassenger(Entity passenger) { return getPassengers().size() < definition.seats(); }

    @Override public void tick() {
        super.tick();
        applyGravity();
        if (getDeltaMovement().lengthSqr() > 1e-10) {
            move(MoverType.SELF, getDeltaMovement());
            setDeltaMovement(getDeltaMovement().scale(definition.drag()));
        }
        scripting.tick();
    }

    @Override protected void readAdditionalSaveData(CompoundTag data) { scripting.loadedFromData(); }
    @Override protected void addAdditionalSaveData(CompoundTag data) {}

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
