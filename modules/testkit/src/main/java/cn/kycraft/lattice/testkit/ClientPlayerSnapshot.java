package cn.kycraft.lattice.testkit;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/** Immutable local/remote player state read only from the observer's ClientLevel. */
public record ClientPlayerSnapshot(UUID uuid,String typeId,Vec3 position,String pose,boolean shiftKeyDown,
                                   boolean sprinting,String mainHandItemId,int mainHandCount,
                                   ParticipantId sourceParticipant,String dimension,long sampleTick) implements TestValue {
    public ClientPlayerSnapshot {Objects.requireNonNull(uuid);Objects.requireNonNull(typeId);Objects.requireNonNull(position);Objects.requireNonNull(pose);Objects.requireNonNull(mainHandItemId);Objects.requireNonNull(sourceParticipant);Objects.requireNonNull(dimension);}
    public String worldKind(){return "client";}
    public EntityRef entityRef(){return new EntityRef(uuid,typeId,position,Optional.empty());}
    public Object stableValue(){return java.util.List.of(uuid,typeId,position,pose,shiftKeyDown,sprinting,mainHandItemId,mainHandCount,sourceParticipant,dimension);}
    @Override public Object toJsonValue(){var out=new java.util.LinkedHashMap<String,Object>();out.put("uuid",uuid.toString());out.put("typeId",typeId);out.put("position",position.toJsonValue());out.put("pose",pose);out.put("shiftKeyDown",shiftKeyDown);out.put("sprinting",sprinting);out.put("mainHandItemId",mainHandItemId);out.put("mainHandCount",mainHandCount);out.put("sourceParticipant",sourceParticipant.toString());out.put("worldKind",worldKind());out.put("dimension",dimension);out.put("sampleTick",sampleTick);return Map.copyOf(out);}
}
