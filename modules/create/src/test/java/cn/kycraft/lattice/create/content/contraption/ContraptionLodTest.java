package cn.kycraft.lattice.create.content.contraption;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.BlockPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ContraptionLodTest {
    @Test
    void fullGridKeepsDifferentPanelsWithinTheSameCoarseCell() {
        ContraptionLodMesh.Cell roof = new ContraptionLodMesh.Cell(new BlockPos(-1, 1, 0), 9);
        ContraptionLodMesh.Cell wall = new ContraptionLodMesh.Cell(new BlockPos(-2, 0, 0), 5);
        ContraptionLodMesh mesh = ContraptionLodMesh.capture(List.of(roof, wall), List.of());
        assertEquals(1, mesh.scale());
        assertEquals(List.of(wall, roof), mesh.cells());
        assertEquals(mesh, ContraptionLodMesh.capture(List.of(wall, roof), List.of()));

        ContraptionLodMesh coarse = mesh.coarse();
        assertEquals(2, coarse.scale());
        assertEquals(List.of(new ContraptionLodMesh.Cell(new BlockPos(-1, 0, 0), 5)), coarse.cells());
    }

    @Test
    void coarseGridKeepsNegativeLocalCoordinatesAndDominantState() {
        ContraptionLodMesh lod = ContraptionLodMesh.simplify(List.of(
                new ContraptionLodMesh.Cell(new BlockPos(-2, 0, 0), 3),
                new ContraptionLodMesh.Cell(new BlockPos(-1, 0, 0), 2),
                new ContraptionLodMesh.Cell(new BlockPos(-1, 1, 0), 3),
                new ContraptionLodMesh.Cell(new BlockPos(0, 0, 0), 7)));
        assertEquals(2, lod.scale());
        assertEquals(2, lod.cells().size());
        assertTrue(lod.cells().contains(new ContraptionLodMesh.Cell(new BlockPos(-1, 0, 0), 3)));
        assertTrue(lod.cells().contains(new ContraptionLodMesh.Cell(BlockPos.ZERO, 7)));
    }

    @Test
    void largeContraptionUsesACoarserGrid() {
        List<ContraptionLodMesh.Cell> blocks = new ArrayList<>();
        for (int x = 0; x < 90; x += 2) {
            for (int y = 0; y < 10; y += 2) {
                for (int z = 0; z < 90; z += 2) {
                    blocks.add(new ContraptionLodMesh.Cell(new BlockPos(x, y, z), 1));
                }
            }
        }
        ContraptionLodMesh lod = ContraptionLodMesh.capture(blocks, List.of());
        assertEquals(4, lod.scale());
        assertTrue(lod.cells().size() < blocks.size());
        assertTrue(lod.cells().size() <= ContraptionLodMesh.MAX_CELLS);
    }

    @Test
    void fullSnapshotPoseUpdateAndRemovalRoundTrip() {
        ResourceLocation dimension = ResourceLocation.parse("minecraft:overworld");
        UUID uuid = UUID.randomUUID();
        ContraptionLodPayload.Pose pose = new ContraptionLodPayload.Pose(77,
                new Vec3(-25_000_000.375, 123, 25_000_000.625), 0, 0, 0, 1, 0);
        ContraptionLodMesh mesh = new ContraptionLodMesh(1,
                List.of(new ContraptionLodMesh.Cell(new BlockPos(0, -2, 0), 5)),
                List.of(new ContraptionLodMesh.Bogey(new BlockPos(-7, 0, 2), 9,
                        ResourceLocation.parse("kuayue:df11g_bogey"))));
        for (ContraptionLodPayload packet : List.of(new ContraptionLodPayload(dimension, uuid, pose, mesh),
                new ContraptionLodPayload(dimension, uuid, pose, null), new ContraptionLodPayload(dimension, uuid, null, null))) {
            FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
            try {
                ContraptionLodPayload.CODEC.encode(buffer, packet);
                assertEquals(packet, ContraptionLodPayload.CODEC.decode(buffer));
                assertEquals(0, buffer.readableBytes());
            } finally {
                buffer.release();
            }
        }
    }

    @Test
    void previousBogeyChannelAcceptsCoarseGeometryAndRejectsFullGeometry() {
        ResourceLocation dimension = ResourceLocation.parse("minecraft:overworld");
        UUID uuid = UUID.randomUUID();
        ContraptionLodPayload.Pose pose = new ContraptionLodPayload.Pose(77, Vec3.ZERO, 0, 0, 0, 1, 0);
        ContraptionLodMesh mesh = new ContraptionLodMesh(1,
                List.of(new ContraptionLodMesh.Cell(new BlockPos(-2, 1, 0), 5)),
                List.of(new ContraptionLodMesh.Bogey(new BlockPos(-7, 0, 2), 9,
                        ResourceLocation.parse("kuayue:df11g_bogey"))));
        ContraptionLodPayload full = new ContraptionLodPayload(dimension, uuid, pose, mesh);
        ContraptionLodPayload.Coarse coarse = new ContraptionLodPayload.Coarse(
                new ContraptionLodPayload(dimension, uuid, pose, mesh.coarse()));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ContraptionLodPayload.Coarse.CODEC.encode(buffer, coarse);
            assertEquals(coarse, ContraptionLodPayload.Coarse.CODEC.decode(buffer));
            assertEquals(0, buffer.readableBytes());
            ContraptionLodPayload.CODEC.encode(buffer, full);
            assertThrows(DecoderException.class, () -> ContraptionLodPayload.Coarse.CODEC.decode(buffer));
        } finally {
            buffer.release();
        }
    }

    @Test
    void oldChannelKeepsBodyOnlyWireFormat() {
        ResourceLocation dimension = ResourceLocation.parse("minecraft:overworld");
        UUID uuid = UUID.randomUUID();
        ContraptionLodPayload.Pose pose = new ContraptionLodPayload.Pose(77, Vec3.ZERO, 0, 0, 0, 1, 0);
        ContraptionLodMesh.Cell cell = new ContraptionLodMesh.Cell(BlockPos.ZERO, 5);
        ContraptionLodMesh.Bogey bogey = new ContraptionLodMesh.Bogey(
                new BlockPos(3, 0, 0), 9, ResourceLocation.parse("kuayue:df11g_bogey"));
        ContraptionLodPayload packet = new ContraptionLodPayload(dimension, uuid, pose,
                new ContraptionLodMesh(2, List.of(cell), List.of(bogey)));
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            ContraptionLodPayload.Legacy.CODEC.encode(buffer, new ContraptionLodPayload.Legacy(packet));
            ContraptionLodPayload decoded = ContraptionLodPayload.Legacy.CODEC.decode(buffer).payload();
            assertEquals(new ContraptionLodPayload(dimension, uuid, pose,
                    new ContraptionLodMesh(2, List.of(cell))), decoded);
            assertEquals(0, buffer.readableBytes());
        } finally {
            buffer.release();
        }
    }
}
