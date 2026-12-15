package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import cn.kycraft.lattice.rendering.models.uml.math.Transform;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/** Shared native entity notifications and model lifetime for script-defined entity classes. */
final class ScriptEntityLifecycle {
    interface Owner { ScriptEntityLifecycle scripting(); }

    private final Entity entity;
    private final ScriptContentRegistration content;
    private final ResourceLocation id;
    private final @Nullable ScriptContentDefinitions.ModelBinding model;
    private @Nullable FsmAnimatedModel animation;
    private boolean managed;
    private boolean entered;
    private boolean seen;
    private boolean loadedFromData;

    ScriptEntityLifecycle(Entity entity, ScriptContentRegistration content, ResourceLocation id,
                          @Nullable ScriptContentDefinitions.ModelBinding model) {
        this.entity = entity;
        this.content = content;
        this.id = id;
        this.model = model;
    }

    ResourceLocation id() { return id; }
    @Nullable FsmAnimatedModel animation() { return animation; }
    void loadedFromData() { loadedFromData = true; }

    void added() {
        if (model != null && model.stateMachine() != null && animation == null) {
            ResourceLocation instance = ResourceLocation.fromNamespaceAndPath("lattice", "script_animated_entity/" + entity.getUUID());
            long discriminator = entity.getUUID().getMostSignificantBits() ^ entity.getUUID().getLeastSignificantBits();
            animation = ScriptContentAnimation.create(entity, discriminator, instance, model,
                    () -> new Transform().translate((float) entity.getX(), (float) entity.getY(), (float) entity.getZ()));
            animation.onLoad(entity.level());
        }
        if (!managed || entered || !(entity.level() instanceof ServerLevel level)) return;
        entered = true;
        ScriptContentEvents events = content.world(level.getServer());
        if (events != null) {
            events.lifecycle(ScriptContentKind.ENTITY, id, "load", () -> snapshot(Map.of("loadedFromData", loadedFromData)));
            if (!seen && !loadedFromData) events.lifecycle(ScriptContentKind.ENTITY, id, "spawn", () -> ScriptEntity.snapshot(entity));
        }
        seen = true;
    }

    void tick() {
        if (animation != null && !entity.isRemoved()) animation.tick(entity.level(), entity.blockPosition());
    }

    void removed() {
        if (animation == null) return;
        animation.onRemoved(entity.level());
        animation = null;
    }

    void levelCallback(EntityInLevelCallback callback) {
        managed = callback != EntityInLevelCallback.NULL;
        // The section manager also clears the callback when an entity leaves its tracked section.
        if (managed || !entered || !(entity.level() instanceof ServerLevel level)) return;
        entered = false;
        Entity.RemovalReason reason = entity.getRemovalReason();
        ScriptContentEvents events = content.world(level.getServer());
        if (events == null || reason == null) return;
        String hook = reason.shouldDestroy() ? "remove" : "unload";
        events.lifecycle(ScriptContentKind.ENTITY, id, hook, () -> snapshot(Map.of("reason", reason.name().toLowerCase(Locale.ROOT))));
    }

    void behavior(String hook, Supplier<Map<String, Object>> fields) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        ScriptContentEvents events = content.world(level.getServer());
        if (events != null) events.behavior(ScriptContentKind.ENTITY, id, hook, () -> snapshot(fields.get()));
    }

    private Map<String, Object> snapshot(Map<String, Object> fields) {
        Map<String, Object> data = ScriptEntity.snapshot(entity);
        data.putAll(fields);
        return data;
    }
}
