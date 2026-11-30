package lib.kasuga.create.client.weather;

import lib.kasuga.rendering.effect.RenderEffect;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Water mist that keeps its world-space motion after leaving a contraption. */
final class ContraptionMistPuff implements RenderEffect {
    private final int lifetime;
    private final float alpha;
    private final float noiseOffset;
    private final boolean requiresSkyExposure;
    private Vec3 previousPosition;
    private Vec3 position;
    private Vec3 velocity;
    private int age;

    ContraptionMistPuff(Vec3 position, Vec3 velocity, int lifetime, float alpha, float noiseOffset,
                        boolean requiresSkyExposure) {
        this.position = position;
        this.previousPosition = position;
        this.velocity = velocity;
        this.lifetime = lifetime;
        this.alpha = alpha;
        this.noiseOffset = noiseOffset;
        this.requiresSkyExposure = requiresSkyExposure;
    }

    @Override
    public void tick(ClientLevel level) {
        if (!level.tickRateManager().runsNormally()) return;
        previousPosition = position;
        position = position.add(velocity);
        velocity = velocity.scale(0.98);
        age++;
        if (!ContraptionWeatherEffects.canEmit(level, position, requiresSkyExposure)) age = lifetime;
    }

    @Override
    public boolean isAlive() {
        return age < lifetime;
    }

    @Override
    public Vec3 position(float partialTick) {
        return previousPosition.lerp(position, partialTick);
    }

    @Override
    public AABB bounds(float partialTick) {
        Vec3 center = position(partialTick);
        return new AABB(center, center).inflate(halfWidth(partialTick) * 1.2);
    }

    float halfWidth(float partialTick) {
        return Mth.lerp(progress(partialTick), 0.45f, 1.65f);
    }

    float opacity(float partialTick) {
        float progress = progress(partialTick);
        float fade = 1f - progress;
        return alpha * Math.min(1f, progress * 10f) * fade * fade;
    }

    float noiseOffset() {
        return noiseOffset;
    }

    private float progress(float partialTick) {
        return Mth.clamp((age + partialTick) / lifetime, 0f, 1f);
    }
}
