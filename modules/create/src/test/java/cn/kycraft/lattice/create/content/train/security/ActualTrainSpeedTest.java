package cn.kycraft.lattice.create.content.train.security;
import static org.junit.jupiter.api.Assertions.*;
import com.simibubi.create.Create;
import cn.kycraft.lattice.create.compat.drive.*;
import cn.kycraft.lattice.create.content.train.device.TrainDeviceLocation;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.UUID;
class ActualTrainSpeedTest {
    @Test void oppositeCabPlacementsAndWholeBodyRotationPreserveMeasuredSense() {
        for (double radians : new double[] {0, .4, Math.PI / 2, Math.PI}) {
            var longitudinal = new net.minecraft.world.phys.Vec3(1, 0, 0).yRot((float) radians);
            var sideways = new net.minecraft.world.phys.Vec3(0, 0, 1).yRot((float) radians);
            assertEquals(1, ActualTrainSpeed.placementDirection(longitudinal, longitudinal));
            assertEquals(-1, ActualTrainSpeed.placementDirection(longitudinal.scale(-1), longitudinal));
            assertEquals(0, ActualTrainSpeed.placementDirection(sideways, longitudinal));
            for (double speed : new double[] {-10, 0, 10}) {
                var frame = new TrainInputEvents.MotionFrame(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
                var cab = new TrainInputEvents.CabReference(UUID.randomUUID(), frame, -1);
                var sample = new TrainInputEvents.Speed(speed, frame, cab, java.util.Map.of());
                assertEquals(-speed, cab.speed(sample));
                var front = new TrainInputEvents.JointPassage(UUID.randomUUID(), -1, frame, true, false);
                var rear = new TrainInputEvents.JointPassage(UUID.randomUUID(), -1, frame, false, true);
                assertFalse(cab.accepts(front));
                assertTrue(cab.accepts(rear));
                assertEquals(1, cab.passageDirection(rear));
            }
        }
    }

    @Test void signedUnitsAreMetersPerSecondAndNativeCarrierCannotMasqueradeAsCreate(){
        assertEquals(-10,ActualTrainSpeed.createMetersPerSecond(-.5));
        UUID body=UUID.randomUUID();var train=NativeTdsCarrier.create(body,UUID.randomUUID());train.speed=.5;
        var location=new TrainDeviceLocation(train.id,0,body,BlockPos.ZERO);
        assertTrue(ActualTrainSpeed.sample(train,location,"CREATE").isEmpty());assertTrue(ActualTrainSpeed.sample(train,location,"LATTICE").isEmpty());
        assertFalse(Create.RAILWAYS.trains.containsKey(train.id));
    }
}
