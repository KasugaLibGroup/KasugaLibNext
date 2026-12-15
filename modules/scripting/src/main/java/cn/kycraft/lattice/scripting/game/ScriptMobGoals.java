package cn.kycraft.lattice.scripting.game;

import com.google.gson.JsonElement;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.PanicGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/** Registration-time specifications for native goals and target selectors. */
record ScriptMobGoals(List<Behavior> goals, List<Behavior> targets) {
    record Behavior(int priority, Function<ScriptContentMob, Goal> create, @Nullable ResourceLocation targetType) {
        Behavior(int priority, Function<ScriptContentMob, Goal> create) {
            this(priority, create, null);
        }
    }

    static ScriptMobGoals parse(@Nullable JsonElement goals, @Nullable JsonElement targets) {
        Set<String> scriptIds = new HashSet<>();
        return new ScriptMobGoals(parseGoals(goals, false, scriptIds), parseGoals(targets, true, scriptIds));
    }

    private static List<Behavior> parseGoals(@Nullable JsonElement value, boolean targets, Set<String> scriptIds) {
        if (value == null) return List.of();
        if (!value.isJsonArray() || value.getAsJsonArray().size() > 64) {
            throw new IllegalArgumentException("Expected an array of up to 64 goals");
        }
        List<Behavior> behaviors = new ArrayList<>();
        for (JsonElement item : value.getAsJsonArray()) {
            if (!item.isJsonObject()) throw new IllegalArgumentException("Expected a goal object");
            ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(item.getAsJsonObject());
            String type = options.string("type", "");
            int priority = options.integer("priority", -1, 0, Integer.MAX_VALUE - 1);
            if (priority < 0) throw new IllegalArgumentException("Goal priority is required");
            if (type.equals("script")) {
                ScriptGoal spec = ScriptGoal.parse(options);
                if (!scriptIds.add(spec.id())) throw new IllegalArgumentException("Duplicate script goal: " + spec.id());
                behaviors.add(new Behavior(priority, mob -> mob.scriptGoal(spec)));
            } else {
                behaviors.add(targets ? target(type, priority, options) : goal(type, priority, options));
            }
            options.finish();
        }
        return List.copyOf(behaviors);
    }

    record ScriptGoal(String id, Set<Goal.Flag> flags, boolean enabledByDefault, int interval) {
        static ScriptGoal parse(ScriptContentDefinitions.Options options) {
            String id = GameData.name(options.string("id", ""));
            JsonElement flags = options.values().remove("flags");
            Set<Goal.Flag> controls = EnumSet.noneOf(Goal.Flag.class);
            if (flags != null) {
                if (!flags.isJsonArray()) throw new IllegalArgumentException("Expected an array of goal flags");
                for (JsonElement flag : flags.getAsJsonArray()) {
                    if (!flag.isJsonPrimitive() || !flag.getAsJsonPrimitive().isString()) {
                        throw new IllegalArgumentException("Expected native goal flag name");
                    }
                    controls.add(Goal.Flag.valueOf(flag.getAsString().toUpperCase(Locale.ROOT)));
                }
            }
            return new ScriptGoal(id, Set.copyOf(controls), options.flag("enabledByDefault", false),
                    options.integer("tickInterval", 1, 1, 1200));
        }
    }

    private static Behavior goal(String type, int priority, ScriptContentDefinitions.Options options) {
        return switch (type) {
            case "float" -> new Behavior(priority, FloatGoal::new);
            case "random_stroll" -> {
                double speed = speed(options);
                int interval = options.integer("interval", 120, 1, Integer.MAX_VALUE - 1);
                yield new Behavior(priority, mob -> new RandomStrollGoal(mob, speed, interval));
            }
            case "panic" -> {
                double speed = speed(options);
                yield new Behavior(priority, mob -> new PanicGoal(mob, speed));
            }
            case "look_at_player" -> {
                float distance = options.number("distance", 8, 0.01F, 2048);
                float probability = options.number("probability", 0.02F, 0, 1);
                yield new Behavior(priority, mob -> new LookAtPlayerGoal(mob, Player.class, distance, probability));
            }
            case "random_look_around" -> new Behavior(priority, RandomLookAroundGoal::new);
            case "melee_attack" -> {
                double speed = speed(options);
                boolean followUnseen = options.flag("followUnseen", false);
                yield new Behavior(priority, mob -> new MeleeAttackGoal(mob, speed, followUnseen));
            }
            default -> throw new IllegalArgumentException("Unknown entity goal: " + type);
        };
    }

    private static Behavior target(String type, int priority, ScriptContentDefinitions.Options options) {
        return switch (type) {
            case "hurt_by_target" -> new Behavior(priority, HurtByTargetGoal::new);
            case "nearest_attackable_target" -> {
                ResourceLocation entityType = GameData.id(options.string("entityType", "minecraft:player"));
                int interval = options.integer("interval", 10, 1, Integer.MAX_VALUE - 1);
                boolean mustSee = options.flag("mustSee", true);
                boolean mustReach = options.flag("mustReach", false);
                yield new Behavior(priority, mob -> nearestTarget(mob, entityType, interval, mustSee, mustReach), entityType);
            }
            default -> throw new IllegalArgumentException("Unknown entity target goal: " + type);
        };
    }

    private static double speed(ScriptContentDefinitions.Options options) {
        return options.number("speed", 1, 0.01F, 16);
    }

    private static Goal nearestTarget(ScriptContentMob mob, ResourceLocation id, int interval, boolean mustSee, boolean mustReach) {
        EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.get(id);
        if (type == EntityType.PLAYER) {
            return new NearestAttackableTargetGoal<>(mob, Player.class, interval, mustSee, mustReach, null);
        }
        return new NearestAttackableTargetGoal<>(mob, LivingEntity.class, interval, mustSee, mustReach, target -> target.getType() == type);
    }

    void validateTargets() {
        for (Behavior behavior : targets) {
            ResourceLocation id = behavior.targetType();
            if (id != null && !BuiltInRegistries.ENTITY_TYPE.containsKey(id)) {
                throw new IllegalArgumentException("Unknown target entity type: " + id);
            }
        }
    }
}
