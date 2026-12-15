package cn.kycraft.lattice.testkit;

import java.util.ArrayList;
import java.util.List;

/** Immutable exact roster for one dedicated topology. */
public record TestTopology(int clients) {
    public TestTopology {if(clients<1)throw new IllegalArgumentException("CLIENT_COUNT_INVALID: "+clients);}
    public List<ParticipantId> participants(){var ids=new ArrayList<ParticipantId>();ids.add(ParticipantId.server(0));for(int i=0;i<clients;i++)ids.add(ParticipantId.client(i));return List.copyOf(ids);}
    public void requireClientCount(int requested){if(requested!=clients)throw new IllegalArgumentException("CLIENT_COUNT_MISMATCH: declared="+clients+" requested="+requested);}
}
