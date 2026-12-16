package cn.kycraft.lattice.testkit;

import java.util.Map;
import java.util.Objects;

/** One immutable sample from the observing participant's own ClientLevel. */
public record ClientBlockSnapshot(BlockPos position,String blockId,Map<String,String> properties,
                                  ParticipantId sourceParticipant,String dimension,long sampleTick) implements TestValue {
    public ClientBlockSnapshot {Objects.requireNonNull(position);Objects.requireNonNull(blockId);properties=Map.copyOf(properties);Objects.requireNonNull(sourceParticipant);Objects.requireNonNull(dimension);}
    public String worldKind(){return "client";}
    public Object stableValue(){return Map.of("position",position,"blockId",blockId,"properties",properties,"dimension",dimension,"source",sourceParticipant);}
    @Override public Object toJsonValue(){return Map.of("position",Map.of("x",position.x(),"y",position.y(),"z",position.z()),"blockId",blockId,"properties",properties,"sourceParticipant",sourceParticipant.toString(),"worldKind",worldKind(),"dimension",dimension,"sampleTick",sampleTick);}
}
