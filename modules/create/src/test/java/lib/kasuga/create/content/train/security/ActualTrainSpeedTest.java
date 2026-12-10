package lib.kasuga.create.content.train.security;
import static org.junit.jupiter.api.Assertions.*;
import com.simibubi.create.Create;
import lib.kasuga.create.compat.drive.*;
import lib.kasuga.create.content.train.device.TrainDeviceLocation;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.UUID;
class ActualTrainSpeedTest {
    @Test void signedUnitsAreMetersPerSecondAndNativeCarrierCannotMasqueradeAsCreate(){
        assertEquals(-10,ActualTrainSpeed.createMetersPerSecond(-.5));
        UUID body=UUID.randomUUID();var train=NativeTdsCarrier.create(body,UUID.randomUUID());train.speed=.5;
        var location=new TrainDeviceLocation(train.id,0,body,BlockPos.ZERO);
        assertTrue(ActualTrainSpeed.sample(train,location,"CREATE").isEmpty());assertTrue(ActualTrainSpeed.sample(train,location,"KASUGA").isEmpty());
        assertFalse(Create.RAILWAYS.trains.containsKey(train.id));
    }
}
