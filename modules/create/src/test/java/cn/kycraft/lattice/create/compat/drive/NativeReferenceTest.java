package cn.kycraft.lattice.create.compat.drive;

import static org.junit.jupiter.api.Assertions.*;

import com.crystaelix.simurail.content.bogey.PhysicsBogeyBlockEntity;
import com.crystaelix.simurail.content.bogey.PhysicsBogeyGroup;
import it.unimi.dsi.fastutil.booleans.BooleanArrayList;
import net.minecraft.core.BlockPos;
import org.joml.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.List;

class NativeReferenceTest {
    static final class Bogey extends PhysicsBogeyBlockEntity {
        final Vector3d tangent = new Vector3d(1, 0, 0);

        Bogey() {
            super(net.minecraft.core.registries.BuiltInRegistries.BLOCK_ENTITY_TYPE.get(
                            net.minecraft.resources.ResourceLocation.parse("simurail:physics_bogey")),
                    BlockPos.ZERO, net.minecraft.core.registries.BuiltInRegistries.BLOCK.get(
                            net.minecraft.resources.ResourceLocation.parse("simurail:physics_bogey")).defaultBlockState());
        }

        void group(PhysicsBogeyGroup value) {
            group = value;
        }

        @Override
        public Vector3d getDirection() {
            return new Vector3d(tangent);
        }
    }

    @Test
    void groupReversalSurvivesCurvesIncludingOppositeWorldTangents() {
        var first = new Bogey();
        var last = new Bogey();
        var group = new PhysicsBogeyGroup(List.of(first, last),
                new BooleanArrayList(new boolean[] {false, true}), null);
        first.group(group);
        last.group(group);
        for (double turn : new double[] {0, .6, Math.PI / 2, Math.PI}) {
            last.tangent.set(Math.cos(turn), 0, Math.sin(turn));
            assertEquals(1, ExternalTrainCarriers.referenceSense(first, group));
            assertEquals(-1, ExternalTrainCarriers.referenceSense(last, group));
        }
        group.reverseStates.set(1, false);
        assertEquals(1, ExternalTrainCarriers.referenceSense(last, group));
        last.group(null);
        assertEquals(0, ExternalTrainCarriers.referenceSense(last, group));
    }
}
