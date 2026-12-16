package cn.kycraft.lattice.testkit;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/** Single role-policy source; the compiler emits these constant values for the Gradle preflight. */
public final class TestCapabilities {
    public static final String SERVER_NAMES="WORLD_TICK,SAVE_LOADING,SERVER_READ,SERVER_FIXTURE_CONTROL,NETWORK_BARRIER";
    public static final String CLIENT_NAMES="WORLD_TICK,PLAYER_STATE,CLIENT_RENDERING,CLIENT_INPUT,CLIENT_WORLD_READ,NETWORK_BARRIER";
    private TestCapabilities(){}
    public static Set<ParticipantCapability> backendCapabilities(ParticipantRole role){
        EnumSet<ParticipantCapability> result=EnumSet.noneOf(ParticipantCapability.class);
        Arrays.stream((role==ParticipantRole.SERVER?SERVER_NAMES:CLIENT_NAMES).split(",")).map(ParticipantCapability::valueOf).forEach(result::add);
        return Collections.unmodifiableSet(result);
    }
    public static void validate(ParticipantId participant,Set<ParticipantCapability> declared){
        var missing=EnumSet.noneOf(ParticipantCapability.class);missing.addAll(declared);missing.removeAll(backendCapabilities(participant.role()));
        if(!missing.isEmpty())throw new IllegalArgumentException("ROLE_CAPABILITY_NOT_AVAILABLE: participant="+participant+" capabilities="+missing);
    }
}
