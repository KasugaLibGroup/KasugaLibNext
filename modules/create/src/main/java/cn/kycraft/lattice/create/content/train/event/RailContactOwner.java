package cn.kycraft.lattice.create.content.train.event;

import net.minecraft.resources.ResourceLocation;

import java.util.Objects;
import java.util.UUID;

/** Identity of the vehicle whose axle supplies a contact; the UUID belongs to its type. */
public record RailContactOwner(ResourceLocation type, UUID id) {
    public static final ResourceLocation CREATE_TRAIN = ResourceLocation.parse("create:train");
    public static final ResourceLocation LOCONAUTICS_TRAIN = ResourceLocation.parse("loconautics:train");
    public static final ResourceLocation SIMURAIL_BODY = ResourceLocation.parse("simurail:body");

    public RailContactOwner {
        Objects.requireNonNull(type);
        Objects.requireNonNull(id);
    }

    public static RailContactOwner create(UUID id) { return new RailContactOwner(CREATE_TRAIN, id); }
    public static RailContactOwner loconautics(UUID id) { return new RailContactOwner(LOCONAUTICS_TRAIN, id); }
    public static RailContactOwner simurail(UUID id) { return new RailContactOwner(SIMURAIL_BODY, id); }
}
