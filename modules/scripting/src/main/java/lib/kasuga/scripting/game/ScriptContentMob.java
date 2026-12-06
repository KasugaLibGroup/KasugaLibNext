package lib.kasuga.scripting.game;

import lib.kasuga.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import lib.kasuga.rendering.models.uml.math.Transform;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static lib.kasuga.scripting.game.ScriptContentKind.ENTITY;

final class ScriptContentMob extends PathfinderMob {
    private final ScriptContentRegistration content;
    private final ResourceLocation id;
    private final Map<String, ContentGoal> scriptedGoals = new HashMap<>();
    private final @Nullable ScriptContentDefinitions.ModelBinding model;
    private @Nullable FsmAnimatedModel animation;
    private boolean managed;
    private boolean entered;
    private boolean seen;
    private boolean loadedFromData;

    @SuppressWarnings("unchecked")
    ScriptContentMob(EntityType<?> type, Level level, ScriptContentRegistration content, ResourceLocation id, ScriptContentDefinitions.Entity definition) {
        super((EntityType<? extends PathfinderMob>) type, level);
        this.content = content;
        this.id = id;
        model = definition.model();
        ScriptMobGoals ai = definition.ai();
        if (!level.isClientSide()) {
            for (ScriptMobGoals.Behavior goal : ai.goals()) goalSelector.addGoal(goal.priority(), goal.create().apply(this));
            for (ScriptMobGoals.Behavior goal : ai.targets()) targetSelector.addGoal(goal.priority(), goal.create().apply(this));
        }
    }

    @Nullable FsmAnimatedModel animation() { return animation; }

    @Override public void tick() {
        super.tick();
        if (animation != null && !isRemoved()) animation.tick(level(), blockPosition());
    }

    @Override public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        if (animation != null) {
            animation.onRemoved(level());
            animation = null;
        }
    }

    ResourceLocation scriptId() { return id; }

    Goal scriptGoal(ScriptMobGoals.ScriptGoal definition) {
        ContentGoal goal = new ContentGoal(definition);
        scriptedGoals.put(definition.id(), goal);
        return goal;
    }

    ContentGoal scriptGoal(String name) {
        ContentGoal goal = scriptedGoals.get(name);
        if (goal == null) throw new IllegalArgumentException("Unknown script goal: " + name);
        return goal;
    }

    @Override
    public boolean removeWhenFarAway(double distanceToPlayer) { return false; }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        loadedFromData = true;
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        if (model != null && model.stateMachine() != null && animation == null) {
            ResourceLocation instance = ResourceLocation.fromNamespaceAndPath("kasuga_lib", "script_animated_entity/" + getUUID());
            long discriminator = getUUID().getMostSignificantBits() ^ getUUID().getLeastSignificantBits();
            animation = ScriptContentAnimation.create(this, discriminator, instance, model,
                    () -> new Transform().translate((float) getX(), (float) getY(), (float) getZ()));
            animation.onLoad(level());
        }
        if (!managed || entered || !(level() instanceof ServerLevel server)) return;
        entered = true;
        ScriptContentEvents events = content.world(server.getServer());
        if (events != null) {
            events.lifecycle(ENTITY, id, "load", () -> snapshot(Map.of("loadedFromData", loadedFromData)));
            if (!seen && !loadedFromData) events.lifecycle(ENTITY, id, "spawn", () -> ScriptEntity.snapshot(this));
        }
        seen = true;
    }

    @Override
    public void setLevelCallback(EntityInLevelCallback callback) {
        super.setLevelCallback(callback);
        managed = callback != EntityInLevelCallback.NULL;
        // The section manager also clears the callback for entities in hidden chunks.
        if (managed || !entered || !(level() instanceof ServerLevel server)) return;
        entered = false;
        RemovalReason reason = getRemovalReason();
        ScriptContentEvents events = content.world(server.getServer());
        if (events == null || reason == null) return;
        String hook = reason.shouldDestroy() ? "remove" : "unload";
        events.lifecycle(ENTITY, id, hook, () -> snapshot(Map.of("reason", reason.name().toLowerCase(Locale.ROOT))));
    }

    private Map<String, Object> snapshot(Map<String, Object> fields) {
        Map<String, Object> snapshot = ScriptEntity.snapshot(this);
        snapshot.putAll(fields);
        return snapshot;
    }

    final class ContentGoal extends Goal {
        private final ScriptMobGoals.ScriptGoal definition;
        private @Nullable WeakReference<ScriptGame> owner;
        private boolean enabled;
        private boolean running;
        private int elapsed;

        private ContentGoal(ScriptMobGoals.ScriptGoal definition) {
            this.definition = definition;
            EnumSet<Flag> flags = EnumSet.noneOf(Flag.class);
            flags.addAll(definition.flags());
            setFlags(flags);
        }

        boolean enabled() {
            ScriptGame game = owner == null ? null : owner.get();
            return game != null && game.isReady() ? enabled : definition.enabledByDefault();
        }

        boolean running() { return running; }

        boolean setEnabled(ScriptGame game, boolean value) {
            boolean changed = enabled() != value;
            owner = new WeakReference<>(game);
            enabled = value;
            return changed;
        }

        @Override public boolean canUse() { return enabled(); }
        @Override public boolean canContinueToUse() { return enabled(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void start() {
            running = true;
            elapsed = 0;
            emit("goal_start");
        }

        @Override public void tick() {
            elapsed++;
            if (elapsed % definition.interval() == 0) emit("goal_tick");
        }

        @Override public void stop() {
            running = false;
            emit("goal_stop");
        }

        private void emit(String hook) {
            if (!(level() instanceof ServerLevel server)) return;
            ScriptContentEvents events = content.world(server.getServer());
            if (events != null) events.behavior(ENTITY, id, hook,
                    () -> snapshot(Map.of("goal", definition.id(), "elapsed", elapsed)));
        }
    }
}
