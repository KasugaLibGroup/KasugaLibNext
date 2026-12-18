package cn.kycraft.lattice.create.client.weather;

import com.simibubi.create.content.contraptions.Contraption;
import cn.kycraft.lattice.create.interaction.ContraptionBlockView;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate.StructureBlockInfo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** Finds the outermost collision face in each local column, including the roof and side walls. */
record ContraptionExterior(List<Anchor> anchors, List<FogFace> faces) {
    private static final List<Direction> DIRECTIONS = List.of(
            Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST);
    private static final int MAX_SAMPLES_PER_FACE = 40;

    static ContraptionExterior sample(Contraption contraption, BlockGetter level) {
        BlockGetter view = new ContraptionBlockView(contraption, level);
        Map<Direction, Map<Long, Surface>> surfaces = new EnumMap<>(Direction.class);
        for (Direction face : DIRECTIONS) surfaces.put(face, new HashMap<>());
        double bottom = Double.POSITIVE_INFINITY;
        double top = Double.NEGATIVE_INFINITY;
        for (StructureBlockInfo block : contraption.getBlocks().values()) {
            if (block.state().isAir()) continue;
            BlockPos pos = block.pos();
            for (AABB shape : block.state().getCollisionShape(view, pos).toAabbs()) {
                AABB box = shape.move(pos);
                bottom = Math.min(bottom, box.minY);
                top = Math.max(top, box.maxY);
                for (Direction direction : DIRECTIONS) {
                    Map<Long, Surface> columns = surfaces.get(direction);
                    long column = column(pos, direction.getAxis());
                    Surface previous = columns.get(column);
                    if (previous == null || edge(box, direction) > edge(previous.box(), direction)) {
                        columns.put(column, new Surface(pos, box));
                    }
                }
            }
        }
        if (bottom >= top) return new ContraptionExterior(List.of(), List.of());
        List<Anchor> anchors = new ArrayList<>();
        List<FogFace> faces = new ArrayList<>();
        Random random = new Random(0);
        for (Direction face : DIRECTIONS) {
            Map<Long, Surface> columns = surfaces.get(face);
            List<Surface> points = new ArrayList<>(columns.values());
            Collections.shuffle(points, random);
            Vec3 normal = Vec3.atLowerCornerOf(face.getNormal());
            for (int index = 0; index < points.size(); index++) {
                Surface surface = points.get(index);
                AABB box = surface.box();
                double y = face == Direction.UP ? box.maxY : box.getCenter().y;
                Anchor anchor = new Anchor(surface.block(), box, face, normal, (float) ((y - bottom) / (top - bottom)));
                if (index < MAX_SAMPLES_PER_FACE) anchors.add(anchor);
                Direction.Axis u = face.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
                Direction.Axis v = face == Direction.UP ? Direction.Axis.Z : Direction.Axis.Y;
                int borderU = borders(surface, columns, face, u, v);
                int borderV = borders(surface, columns, face, v, u);
                faces.add(new FogFace(anchor, u, v, borderU, borderV));
            }
        }
        return new ContraptionExterior(List.copyOf(anchors), List.copyOf(faces));
    }

    private static int borders(Surface surface, Map<Long, Surface> columns, Direction face,
                               Direction.Axis along, Direction.Axis across) {
        int result = 0;
        for (Direction.AxisDirection side : Direction.AxisDirection.values()) {
            Direction direction = Direction.fromAxisAndDirection(along, side);
            Surface neighbor = columns.get(column(surface.block().relative(direction), face.getAxis()));
            if (neighbor == null || !joins(surface.box(), neighbor.box(), face, direction, across)) {
                result |= side == Direction.AxisDirection.NEGATIVE ? 1 : 2;
            }
        }
        return result;
    }

    private static boolean joins(AABB box, AABB neighbor, Direction face, Direction along, Direction.Axis across) {
        return Mth.equal(edge(box, face), edge(neighbor, face))
                && Mth.equal(edge(box, along), -edge(neighbor, along.getOpposite()))
                && neighbor.min(across) <= box.min(across)
                && neighbor.max(across) >= box.max(across);
    }

    private static long column(BlockPos position, Direction.Axis axis) {
        return switch (axis) {
            case X -> BlockPos.asLong(0, position.getY(), position.getZ());
            case Y -> BlockPos.asLong(position.getX(), 0, position.getZ());
            case Z -> BlockPos.asLong(position.getX(), position.getY(), 0);
        };
    }

    private static double edge(AABB box, Direction face) {
        Direction.Axis axis = face.getAxis();
        return face.getAxisDirection() == Direction.AxisDirection.POSITIVE ? box.max(axis) : -box.min(axis);
    }

    private record Surface(BlockPos block, AABB box) {}

    record FogFace(Anchor anchor, Direction.Axis u, Direction.Axis v, int borderU, int borderV) {
        Vec3 center() {
            AABB box = anchor.box();
            double plane = edge(box, anchor.face()) * anchor.face().getAxisDirection().getStep();
            return point(plane, (box.min(u) + box.max(u)) * 0.5, (box.min(v) + box.max(v)) * 0.5);
        }

        Vec3 point(double plane, double u, double v) {
            return switch (anchor.face().getAxis()) {
                case X -> new Vec3(plane, v, u);
                case Y -> new Vec3(u, plane, v);
                case Z -> new Vec3(u, v, plane);
            };
        }
    }

    record Anchor(BlockPos block, AABB box, Direction face, Vec3 normal, float height) {
        Vec3 samplePoint(RandomSource random) {
            double x = Mth.lerp(random.nextDouble(), box.minX, box.maxX);
            double y = Mth.lerp(random.nextDouble(), box.minY, box.maxY);
            double z = Mth.lerp(random.nextDouble(), box.minZ, box.maxZ);
            return switch (face) {
                case UP -> new Vec3(x, box.maxY, z);
                case NORTH -> new Vec3(x, y, box.minZ);
                case SOUTH -> new Vec3(x, y, box.maxZ);
                case WEST -> new Vec3(box.minX, y, z);
                case EAST -> new Vec3(box.maxX, y, z);
                default -> throw new IllegalStateException("Unsupported face " + face);
            };
        }
    }
}
