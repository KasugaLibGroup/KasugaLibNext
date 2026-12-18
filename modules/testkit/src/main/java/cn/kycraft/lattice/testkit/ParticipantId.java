package cn.kycraft.lattice.testkit;

import java.util.Objects;

/** Stable role and zero-based index, independent of player UUID and JVM PID. */
public record ParticipantId(ParticipantRole role, int index) implements Comparable<ParticipantId> {
    public ParticipantId {
        Objects.requireNonNull(role);
        if(index<0 || role==ParticipantRole.SERVER && index!=0) throw new IllegalArgumentException("INVALID_PARTICIPANT: "+role+":"+index);
    }
    public static ParticipantId server(int index){return new ParticipantId(ParticipantRole.SERVER,index);}
    public static ParticipantId client(int index){return new ParticipantId(ParticipantRole.CLIENT,index);}
    public static ParticipantId parse(String text){
        String[] parts=text.split(":",-1);
        if(parts.length!=2)throw new IllegalArgumentException("INVALID_PARTICIPANT: "+text);
        return new ParticipantId(ParticipantRole.valueOf(parts[0].toUpperCase(java.util.Locale.ROOT)),Integer.parseInt(parts[1]));
    }
    @Override public String toString(){return role.name().toLowerCase(java.util.Locale.ROOT)+":"+index;}
    @Override public int compareTo(ParticipantId other){int r=role.compareTo(other.role);return r==0?Integer.compare(index,other.index):r;}
}
