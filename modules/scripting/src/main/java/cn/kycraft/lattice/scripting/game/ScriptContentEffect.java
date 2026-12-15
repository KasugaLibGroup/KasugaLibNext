package cn.kycraft.lattice.scripting.game;

import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attribute;

import java.util.Map;

final class ScriptContentEffect extends MobEffect {
    private final ScriptContentRegistration content;
    private final ResourceLocation id;
    private final int interval;

    ScriptContentEffect(MobEffectCategory category, int color, ScriptContentRegistration content, ResourceLocation id,
                        ScriptContentDefinitions.Effect definition) {
        super(category, color);
        this.content = content;
        this.id = id;
        interval = definition.tickInterval();
        for (ScriptContentDefinitions.EffectModifier modifier : definition.modifiers()) {
            Holder<Attribute> attribute = BuiltInRegistries.ATTRIBUTE.getHolder(modifier.attribute())
                    .orElseThrow(() -> new IllegalArgumentException("Unknown attribute for " + id + ": " + modifier.attribute()));
            addAttributeModifier(attribute, id.withPrefix("effect/"), modifier.amount(), modifier.operation());
        }
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int tick, int amplifier) { return interval > 0 && tick % interval == 0; }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        MobEffectInstance applied = entity.getEffect(BuiltInRegistries.MOB_EFFECT.wrapAsHolder(this));
        if (applied != null) behavior(entity, "tick", Map.of("effect", ScriptEntity.effectSnapshot(applied)));
        return true;
    }

    void behavior(LivingEntity entity, String hook, Map<String, Object> fields) {
        if (!(entity.level() instanceof ServerLevel level)) return;
        ScriptContentEvents events = content.world(level.getServer());
        if (events == null) return;
        events.behavior(ScriptContentKind.EFFECT, id, hook, () -> {
            Map<String, Object> snapshot = ScriptEntity.snapshot(entity);
            snapshot.putAll(fields);
            return snapshot;
        });
    }
}
