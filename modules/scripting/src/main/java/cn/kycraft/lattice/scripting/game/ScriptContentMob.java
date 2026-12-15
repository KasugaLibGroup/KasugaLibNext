package cn.kycraft.lattice.scripting.game;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;

final class ScriptContentMob extends PathfinderMob implements ScriptEntityLifecycle.Owner {
    private final ScriptEntityLifecycle scripting;
    private final Map<String, ContentGoal> scriptedGoals = new HashMap<>();

    @SuppressWarnings("unchecked")
    ScriptContentMob(EntityType<?> type, Level level, ScriptContentRegistration content, ResourceLocation id, ScriptContentDefinitions.Entity definition) {
        super((EntityType<? extends PathfinderMob>) type, level);
        scripting = new ScriptEntityLifecycle(this, content, id, definition.visual().model());
        ScriptMobGoals ai = definition.ai();
        if (!level.isClientSide()) {
            for (ScriptMobGoals.Behavior goal : ai.goals()) goalSelector.addGoal(goal.priority(), goal.create().apply(this));
            for (ScriptMobGoals.Behavior goal : ai.targets()) targetSelector.addGoal(goal.priority(), goal.create().apply(this));
        }
    }

    @Override public ScriptEntityLifecycle scripting() { return scripting; }

    @Override public void tick() {
        super.tick();
        scripting.tick();
    }

    @Override public void onRemovedFromLevel() {
        super.onRemovedFromLevel();
        scripting.removed();
    }

    ResourceLocation scriptId() { return scripting.id(); }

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
        scripting.loadedFromData();
    }

    @Override
    public void onAddedToLevel() {
        super.onAddedToLevel();
        scripting.added();
    }

    @Override
    public void setLevelCallback(EntityInLevelCallback callback) {
        super.setLevelCallback(callback);
        scripting.levelCallback(callback);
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
            scripting.behavior(hook, () -> Map.of("goal", definition.id(), "elapsed", elapsed));
        }
    }
}
