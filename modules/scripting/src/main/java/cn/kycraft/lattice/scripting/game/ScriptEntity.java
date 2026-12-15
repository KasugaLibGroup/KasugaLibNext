package cn.kycraft.lattice.scripting.game;

import cn.kycraft.lattice.rendering.models.mc.dynamic.fsm.FsmAnimatedModel;
import cn.kycraft.lattice.scripting.ScriptException;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ReusableScriptHandle;
import cn.kycraft.lattice.scripting.value.ScriptFunction;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ScriptEntity implements ReusableScriptHandle {
    private final ScriptGame game;
    private final ResourceLocation dimension;
    private final UUID uuid;
    private @Nullable WeakReference<Entity> known;

    ScriptEntity(ScriptGame game, ResourceLocation dimension, UUID uuid) {
        this.game = game;
        this.dimension = dimension;
        this.uuid = uuid;
    }

    @Api public String uuid() { return uuid.toString(); }
    @Api public void animation(ScriptFunction done) throws ScriptException {
        game.call(done, () -> ScriptContentAnimation.snapshot(animationModel()));
    }

    @Api public void setAnimationParameter(String id, ScriptValue value, ScriptFunction done) throws ScriptException {
        ScriptContentAnimation.set(game, this::animationModel, id, value, done);
    }

    @Api public void animationParameter(String id, ScriptFunction done) throws ScriptException {
        ScriptContentAnimation.get(game, this::animationModel, id, done);
    }

    private FsmAnimatedModel animationModel() {
        Entity target = entity();
        if (target instanceof ScriptEntityLifecycle.Owner owner) return owner.scripting().animation();
        return null;
    }

    @Api public String dimension() { return dimension.toString(); }

    @Api
    public ScriptInventory inventory() { return game.items().entityInventory(dimension, uuid, null); }

    @Api
    public ScriptInventory inventory(String side) {
        return game.items().entityInventory(dimension, uuid, ScriptItems.side(side));
    }

    @Api
    public void get(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Entity entity = loaded();
            return entity == null ? null : snapshot(entity);
        });
    }

    @Api
    public void teleport(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        double px = GameData.coordinate(x);
        double py = GameData.coordinate(y);
        double pz = GameData.coordinate(z);
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(dimension);
            ScriptGameRuntime.requireLoaded(level, BlockPos.containing(px, py, pz));
            entity().teleportTo(px, py, pz);
            return true;
        });
    }

    @Api
    public void teleportTo(String destination, Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        ResourceLocation world = GameData.id(destination);
        Vec3 position = GameData.vector(x, y, z);
        game.call(callback, () -> {
            ServerLevel target = game.runtime.level(world);
            ScriptGameRuntime.requireLoaded(target, BlockPos.containing(position));
            Entity entity = entity();
            if (entity.level() == target) {
                entity.teleportTo(position.x, position.y, position.z);
                return this;
            }
            Entity moved = entity.changeDimension(new DimensionTransition(target, position, entity.getDeltaMovement(),
                    entity.getYRot(), entity.getXRot(), DimensionTransition.PLACE_PORTAL_TICKET));
            return moved != null && moved.level() == target && moved.isAddedToLevel() ? game.entities().at(moved) : null;
        });
    }

    @Api
    public void setVelocity(Number x, Number y, Number z, ScriptFunction callback) throws ScriptException {
        Vec3 velocity = new Vec3(GameData.coordinate(x), GameData.coordinate(y), GameData.coordinate(z));
        game.call(callback, () -> {
            Entity entity = entity();
            entity.setDeltaMovement(velocity);
            entity.hurtMarked = true;
            return true;
        });
    }

    @Api
    public void navigate(Number x, Number y, Number z, Number speed, ScriptFunction callback) throws ScriptException {
        double px = GameData.coordinate(x);
        double py = GameData.coordinate(y);
        double pz = GameData.coordinate(z);
        double movementSpeed = GameData.coordinate(speed);
        if (movementSpeed <= 0) throw new IllegalArgumentException("Navigation speed must be positive");
        game.call(callback, () -> {
            ServerLevel level = game.runtime.level(dimension);
            ScriptGameRuntime.requireLoaded(level, BlockPos.containing(px, py, pz));
            Mob mob = mob();
            game.runtime.navigation.cancel(mob, "superseded");
            return mob.getNavigation().moveTo(px, py, pz, movementSpeed);
        });
    }

    @Api
    public void navigateTo(Number x, Number y, Number z, Number speed, int timeout, ScriptFunction callback) throws ScriptException {
        Vec3 destination = GameData.vector(x, y, z);
        double movementSpeed = GameData.coordinate(speed);
        if (movementSpeed <= 0 || movementSpeed > 16 || timeout < 1 || timeout > 1200) {
            throw new IllegalArgumentException("Tracked navigation requires speed in (0, 16] and a 1–1200 tick timeout");
        }
        game.schedule(callback, completion -> {
            ServerLevel level = game.runtime.level(dimension);
            ScriptGameRuntime.requireLoaded(level, BlockPos.containing(destination));
            game.runtime.navigation.start(game, mob(), destination, movementSpeed, game.runtime.hostTick() + timeout, completion);
        });
    }

    @Api
    public void navigation(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            PathNavigation navigation = mob().getNavigation();
            Path path = navigation.getPath();
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("active", navigation.isInProgress());
            data.put("stuck", navigation.isStuck());
            if (path != null) {
                BlockPos pos = path.getTarget();
                data.put("target", Map.of("dimension", dimension.toString(), "x", pos.getX(), "y", pos.getY(), "z", pos.getZ()));
                data.put("canReach", path.canReach());
            }
            return data;
        });
    }

    @Api
    public void stopNavigation(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Mob mob = mob();
            PathNavigation navigation = mob.getNavigation();
            boolean active = navigation.isInProgress();
            navigation.stop();
            game.runtime.navigation.cancel(mob, "cancelled");
            return active;
        });
    }

    @Api
    public void isAiEnabled(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> !mob().isNoAi());
    }

    @Api
    public void setAiEnabled(boolean enabled, ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Mob mob = mob();
            boolean changed = mob.isNoAi() == enabled;
            mob.setNoAi(!enabled);
            return changed;
        });
    }

    @Api
    public void goal(String name, ScriptFunction callback) throws ScriptException {
        String id = GameData.name(name);
        game.call(callback, () -> {
            ScriptContentMob.ContentGoal goal = scriptGoal(id);
            return Map.of("id", id, "enabled", goal.enabled(), "running", goal.running());
        });
    }

    @Api
    public void setGoalEnabled(String name, boolean enabled, ScriptFunction callback) throws ScriptException {
        String id = GameData.name(name);
        game.call(callback, () -> scriptGoal(id).setEnabled(game, enabled));
    }

    private ScriptContentMob.ContentGoal scriptGoal(String id) {
        if (!(entity() instanceof ScriptContentMob mob) || !game.contentOwner
                || !mob.scriptId().getNamespace().equals(game.packageName)) {
            throw new IllegalArgumentException("Scripted goals require an entity declared by this package");
        }
        return mob.scriptGoal(id);
    }

    @Api
    public void target(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            LivingEntity target = mob().getTarget();
            return target == null ? null : snapshot(target);
        });
    }

    @Api
    public void setTarget(String target, ScriptFunction callback) throws ScriptException {
        UUID targetId = UUID.fromString(target);
        game.call(callback, () -> {
            Mob actor = mob();
            Entity candidate = game.runtime.level(dimension).getEntity(targetId);
            if (!(candidate instanceof LivingEntity living) || candidate == actor || !living.isAlive()) {
                throw new IllegalArgumentException("Target must be another living entity in this dimension");
            }
            actor.setTarget(living);
            return actor.getTarget() == living;
        });
    }

    @Api
    public void clearTarget(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Mob actor = mob();
            actor.setTarget(null);
            return actor.getTarget() == null;
        });
    }

    @Api
    public void setName(String name, ScriptFunction callback) throws ScriptException {
        if (name.length() > 256) throw new IllegalArgumentException("Entity name is too long");
        game.call(callback, () -> {
            entity().setCustomName(name.isEmpty() ? null : Component.literal(name));
            return true;
        });
    }

    @Api
    public void setHealth(Number health, ScriptFunction callback) throws ScriptException {
        double value = GameData.coordinate(health);
        if (value <= 0 || value > Float.MAX_VALUE) throw new IllegalArgumentException("Expected positive health");
        game.call(callback, () -> {
            LivingEntity living = living();
            living.setHealth((float) value);
            return living.getHealth();
        });
    }

    @Api
    public void equipment(String slot, ScriptFunction callback) throws ScriptException {
        EquipmentSlot equipment = EquipmentSlot.byName(slot);
        game.call(callback, () -> ScriptItem.snapshot(equipmentOwner(equipment).getItemBySlot(equipment)));
    }

    @Api
    public void setEquipment(String slot, String id, int count, ScriptFunction callback) throws ScriptException {
        EquipmentSlot equipment = EquipmentSlot.byName(slot);
        ResourceLocation item = GameData.id(id);
        ScriptItem.checkCount(count);
        game.call(callback, () -> {
            LivingEntity living = equipmentOwner(equipment);
            ItemStack stack = new ItemStack(ScriptItem.resolve(item), count);
            if (count > stack.getMaxStackSize() || equipment.isArmor() && count > 1) {
                throw new IllegalArgumentException("Count exceeds equipment slot limit");
            }
            if (equipment.isArmor() && equipment != EquipmentSlot.HEAD && living.getEquipmentSlotForItem(stack) != equipment) {
                return false;
            }
            living.setItemSlot(equipment, stack.copy());
            return ItemStack.matches(stack, living.getItemBySlot(equipment));
        });
    }

    @Api
    public void clearEquipment(String slot, ScriptFunction callback) throws ScriptException {
        EquipmentSlot equipment = EquipmentSlot.byName(slot);
        game.call(callback, () -> {
            LivingEntity living = equipmentOwner(equipment);
            if (living.getItemBySlot(equipment).isEmpty()) return false;
            living.setItemSlot(equipment, ItemStack.EMPTY);
            return living.getItemBySlot(equipment).isEmpty();
        });
    }

    @Api
    public void effects(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            List<Map<String, Object>> effects = new ArrayList<>();
            for (MobEffectInstance instance : living().getActiveEffects()) effects.add(effectSnapshot(instance));
            return effects;
        });
    }

    @Api
    public void addEffect(String id, ScriptValue value, ScriptFunction callback) throws ScriptException {
        ResourceLocation effectId = GameData.id(id);
        ScriptContentDefinitions.Options options = new ScriptContentDefinitions.Options(GameData.object(value));
        int duration = options.integer("duration", 0, -1, Integer.MAX_VALUE);
        if (duration == 0) throw new IllegalArgumentException("Duration must be positive or -1 for an infinite effect");
        int amplifier = options.integer("amplifier", 0, 0, 255);
        boolean ambient = options.flag("ambient", false);
        boolean particles = options.flag("particles", true);
        boolean icon = options.flag("icon", particles);
        options.finish();
        game.call(callback, () -> living().addEffect(
                new MobEffectInstance(ScriptEffect.resolve(effectId), duration, amplifier, ambient, particles, icon)));
    }

    @Api
    public void removeEffect(String id, ScriptFunction callback) throws ScriptException {
        ResourceLocation effectId = GameData.id(id);
        game.call(callback, () -> living().removeEffect(ScriptEffect.resolve(effectId)));
    }

    @Api
    public void clearEffects(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> living().removeAllEffects());
    }

    @Api
    public void riding(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Entity rider = entity();
            Entity vehicle = rider.getVehicle();
            List<Map<String, Object>> passengers = new ArrayList<>();
            for (Entity passenger : rider.getPassengers()) passengers.add(snapshot(passenger));
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("vehicle", vehicle == null ? null : snapshot(vehicle));
            data.put("passengers", passengers);
            return data;
        });
    }

    @Api
    public void mount(ScriptEntity vehicle, ScriptFunction callback) throws ScriptException {
        if (vehicle.game != game || !vehicle.dimension.equals(dimension)) {
            throw new IllegalArgumentException("Vehicle must belong to this script session and dimension");
        }
        game.call(callback, () -> {
            Entity rider = entity();
            Entity target = vehicle.entity();
            if (rider.isPassenger() || rider == target || target instanceof Player) return false;
            return rider.startRiding(target);
        });
    }

    @Api
    public void dismount(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Entity rider = entity();
            if (!rider.isPassenger()) return false;
            rider.stopRiding();
            return !rider.isPassenger();
        });
    }

    @Api
    public void hurt(Number damage, ScriptFunction callback) throws ScriptException {
        applyDamage(damage, null, callback);
    }

    @Api
    public void hurt(Number damage, String attacker, ScriptFunction callback) throws ScriptException {
        applyDamage(damage, UUID.fromString(attacker), callback);
    }

    private void applyDamage(Number damage, @Nullable UUID attacker, ScriptFunction callback) throws ScriptException {
        float amount = (float) GameData.coordinate(damage);
        if (!Float.isFinite(amount) || amount <= 0) throw new IllegalArgumentException("Damage must be positive and finite");
        game.call(callback, () -> {
            Entity target = entity();
            DamageSource source = target.damageSources().generic();
            if (attacker != null) {
                Entity origin = game.runtime.level(dimension).getEntity(attacker);
                if (origin instanceof Player player) source = target.damageSources().playerAttack(player);
                else if (origin instanceof LivingEntity living) source = target.damageSources().mobAttack(living);
                else throw new IllegalArgumentException("Attacker must be a living entity in this dimension");
            }
            return target.hurt(source, amount);
        });
    }

    @Api
    public void discard(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            Entity entity = entity();
            if (entity instanceof Player) throw new IllegalArgumentException("Players cannot be discarded");
            entity.discard();
            return true;
        });
    }

    @Api
    public void droppedItem(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> {
            ItemEntity entity = itemEntity();
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("stack", ScriptItem.snapshot(entity.getItem()));
            result.put("age", entity.getAge());
            result.put("pickupDelayed", entity.hasPickUpDelay());
            result.put("target", entity.getTarget() == null ? null : entity.getTarget().toString());
            return result;
        });
    }

    @Api
    public void setDroppedItem(String item, int count, ScriptFunction callback) throws ScriptException {
        ResourceLocation key = GameData.id(item);
        ScriptItem.checkCount(count);
        game.call(callback, () -> {
            itemEntity().setItem(ScriptItem.stack(ScriptItem.resolve(key), count));
            return true;
        });
    }

    @Api
    public void setPickupDelay(int ticks, ScriptFunction callback) throws ScriptException {
        if (ticks < 0 || ticks > Short.MAX_VALUE) throw new IllegalArgumentException("Item pickup delay must be 0–32767 ticks");
        game.call(callback, () -> {
            itemEntity().setPickUpDelay(ticks);
            return true;
        });
    }

    @Api
    public void setPickupTarget(String player, ScriptFunction callback) throws ScriptException {
        UUID target = player.isEmpty() ? null : UUID.fromString(player);
        game.call(callback, () -> {
            itemEntity().setTarget(target);
            return true;
        });
    }

    private ItemEntity itemEntity() {
        if (!(entity() instanceof ItemEntity item)) throw new IllegalArgumentException("Entity is not a dropped item");
        return item;
    }

    @Api
    public void getData(ScriptFunction callback) throws ScriptException {
        game.call(callback, () -> ScriptWorldData.read(entity().getPersistentData(), game.packageName));
    }

    @Api
    public void setData(ScriptValue data, ScriptFunction callback) throws ScriptException {
        String value = GameData.encode(data, ScriptWorldData.MAX_VALUE_LENGTH);
        game.call(callback, () -> {
            ScriptWorldData.write(entity().getPersistentData(), game.packageName, value);
            return true;
        });
    }

    private Entity entity() {
        Entity entity = loaded();
        if (entity == null) throw new IllegalArgumentException("Entity is not loaded: " + uuid);
        return entity;
    }

    void remember(Entity entity) { known = new WeakReference<>(entity); }

    private @Nullable Entity loaded() {
        ServerLevel level = game.runtime.level(dimension);
        Entity current = level.getEntity(uuid);
        if (current != null && !current.isRemoved()) return current;
        // A native spawn or dimension transfer can register the object before its chunk starts tracking entities.
        Entity added = known == null ? null : known.get();
        return added != null && !added.isRemoved() && added.isAddedToLevel() && added.level() == level
                && level.hasChunkAt(added.blockPosition()) ? added : null;
    }

    private LivingEntity living() {
        if (!(entity() instanceof LivingEntity living)) throw new IllegalArgumentException("Entity is not living");
        return living;
    }

    private LivingEntity equipmentOwner(EquipmentSlot slot) {
        LivingEntity living = living();
        if (!living.canUseSlot(slot)) throw new IllegalArgumentException("Entity cannot use equipment slot: " + slot.getName());
        return living;
    }

    private Mob mob() {
        if (!(entity() instanceof Mob mob)) throw new IllegalArgumentException("Entity is not a mob");
        return mob;
    }

    static Map<String, Object> effectSnapshot(MobEffectInstance effect) {
        return Map.of("id", BuiltInRegistries.MOB_EFFECT.getKey(effect.getEffect().value()).toString(),
                "duration", effect.getDuration(), "amplifier", effect.getAmplifier(), "ambient", effect.isAmbient(),
                "particles", effect.isVisible(), "icon", effect.showIcon());
    }

    static Map<String, Object> snapshot(Entity entity) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString());
        data.put("entity", entity.getStringUUID());
        data.put("name", entity.getName().getString());
        data.put("dimension", entity.level().dimension().location().toString());
        data.put("x", entity.getX());
        data.put("y", entity.getY());
        data.put("z", entity.getZ());
        data.put("yaw", entity.getYRot());
        data.put("pitch", entity.getXRot());
        Vec3 velocity = entity.getDeltaMovement();
        data.put("velocity", List.of(velocity.x, velocity.y, velocity.z));
        if (entity instanceof LivingEntity living) {
            data.put("health", living.getHealth());
            data.put("maxHealth", living.getMaxHealth());
        }
        if (entity instanceof Projectile projectile) {
            Entity owner = projectile.getOwner();
            data.put("projectileOwner", owner == null ? null : owner.getStringUUID());
        }
        return data;
    }
}
