package builder.lattice

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import static org.junit.jupiter.api.Assertions.*

class MultiplayerPlanTest {
    @TempDir File directory
    private Map manifest(){[schemaVersion:2,entries:[[kind:'multiplayer',id:'mp',class:'sample.Mp',tags:['smoke'],fixtureId:'world',
        topology:[kind:'dedicated',serverCount:1,clientCount:2],barriers:['ready'],participants:[
            [role:'server',index:0,requires:['WORLD_TICK','SERVER_READ','NETWORK_BARRIER']],
            [role:'client',index:0,requires:['WORLD_TICK','CLIENT_WORLD_READ','NETWORK_BARRIER']],
            [role:'client',index:1,requires:['WORLD_TICK','NETWORK_BARRIER']]]]]]}
    private Map plan(Map input=manifest(),Map request=[testId:'mp',clients:'2']){
        File classes=new File(directory,'classes');classes.mkdirs()
        File test=new File(classes,'sample/Mp.class');test.parentFile.mkdirs();test.bytes=[0] as byte[]
        File m=new File(directory,'manifest.json'),p=new File(directory,'policy.json')
        TestkitSupport.writeAtomic(m,input)
        TestkitSupport.writeAtomic(p,[schemaVersion:1,server:['WORLD_TICK','SERVER_READ','NETWORK_BARRIER'],client:['WORLD_TICK','CLIENT_WORLD_READ','NETWORK_BARRIER']])
        MultiplayerPlan.create(m,p,[classes],request)
    }
    @Test void requiresExactClientCount(){
        assertTrue(assertThrows(IllegalArgumentException){plan(manifest(),[testId:'mp',clients:'1'])}.message.contains('CLIENT_COUNT_MISMATCH'))
        assertTrue(assertThrows(IllegalArgumentException){plan(manifest(),[testId:'mp',clients:'3'])}.message.contains('CLIENT_COUNT_MISMATCH'))
    }
    @Test void rejectsCapabilityFromAnotherRoleBeforeLaunch(){
        Map m=manifest();m.entries[0].participants[1].requires << 'SERVER_READ'
        assertTrue(assertThrows(IllegalArgumentException){plan(m)}.message.contains('ROLE_CAPABILITY_NOT_AVAILABLE: participant=client:0'))
    }
    @Test void rejectsServerRequestingClientObservationBeforeLaunch(){
        Map m=manifest();m.entries[0].participants[0].requires << 'CLIENT_WORLD_READ'
        assertTrue(assertThrows(IllegalArgumentException){plan(m)}.message.contains('ROLE_CAPABILITY_NOT_AVAILABLE: participant=server:0'))
    }
    @Test void rejectsVersionAndDigestMismatch(){
        Map m=manifest();m.schemaVersion=1
        assertTrue(assertThrows(IllegalArgumentException){plan(m)}.message.contains('MANIFEST_VERSION_MISMATCH'))
        assertTrue(assertThrows(IllegalArgumentException){plan(manifest(),[testId:'mp',clients:'2',manifestDigest:'wrong'])}.message.contains('MANIFEST_DIGEST_MISMATCH'))
    }
    @Test void expandsRosterAndKeepsRoleCapabilitiesSeparate(){
        Map result=plan();assertEquals(['server:0','client:0','client:1'],result.tests[0].participants*.participant)
        assertFalse(result.tests[0].participants[0].backendCapabilities.contains('CLIENT_WORLD_READ'))
        assertFalse(result.tests[0].participants[1].backendCapabilities.contains('SERVER_READ'))
        assertEquals(64,result.manifestDigest.size())
        Map m=manifest();m.entries[0].participants.removeLast()
        assertTrue(assertThrows(IllegalArgumentException){plan(m)}.message.contains('PARTICIPANT_SET_MISMATCH'))
    }
}
