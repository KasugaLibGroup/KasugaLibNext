package test.lattice.modelling.demo.film;

import com.mojang.logging.LogUtils;
import com.mojang.math.Transformation;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.GenericRigidBody;
import cn.kycraft.lattice.rendering.models.uml.dynamic.physics.core.RigidBodyWorld;
import cn.kycraft.lattice.scene.MinecraftStage;
import cn.kycraft.lattice.scene.SceneProps;
import cn.kycraft.lattice.scene.SceneWarmup;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** A drop chamber in which the same native bodies fall toward both floor and ceiling. */
final class GravityFilm implements Film {
    private static final ResourceKey<Level> DIMENSION = ResourceKey.create(
            Registries.DIMENSION, ResourceLocation.fromNamespaceAndPath("lattice_demo", "gravity_film"));
    private static final int FLOOR = 65;
    private static final int CEILING = 80;
    private static final int FPS = 30;
    private static final float GRAVITY = 9.81f;
    private static final double FIRST_RELEASE = 1.4;
    private static final double REVERSE = 6.1;
    private static final double RESTORE = 10.3;
    private static final BlockState[] MATERIALS = {
            Blocks.COPPER_BLOCK.defaultBlockState(), Blocks.WEATHERED_COPPER.defaultBlockState(),
            Blocks.SMOOTH_QUARTZ.defaultBlockState(), Blocks.OXIDIZED_COPPER.defaultBlockState(),
            Blocks.HONEYCOMB_BLOCK.defaultBlockState()
    };
    private static final FilmShot SHOTS = new FilmShot(List.of(
            FilmShot.Key.of(0, -6.0, 72.2, -12.7, -24, -1, 55),
            FilmShot.Key.linear(4.9, -3.0, 70.0, -10.0, -13, 8, 57),
            FilmShot.Key.of(7.9, 1.5, 72.8, -10.0, 7, -7, 57),
            FilmShot.Key.of(10.1, 4.3, 74.2, -9.1, 20, -10, 59),
            FilmShot.Key.of(14, 5.8, 69.1, -8.8, 26, 13, 55)));

    @Override public String id() { return "gravity"; }
    @Override public String title() { return "Gravity Reversal"; }
    @Override public ResourceKey<Level> dimension() { return DIMENSION; }
    @Override public Vec3 entry() { return new Vec3(-6, 66, -12); }
    @Override public float entryYaw() { return -24; }
    @Override public float entryPitch() { return 0; }
    @Override public int fps() { return FPS; }
    @Override public int width() { return 1920; }
    @Override public int height() { return 1080; }
    @Override public int renderDistance() { return 6; }
    @Override public double seconds() { return 14; }
    @Override public FilmShot shots() { return SHOTS; }

    @Override
    public void build(MinecraftStage stage) {
        stage.level().setDayTime(6000);
        for (int y : new int[]{FLOOR, CEILING}) {
            stage.fill(new BlockPos(-12, y, -16), new BlockPos(12, y, 13), Blocks.DEEPSLATE_TILES.defaultBlockState());
            for (int x = -10; x <= 10; x += 5) {
                stage.fill(new BlockPos(x, y, -15), new BlockPos(x, y, 12), Blocks.POLISHED_DEEPSLATE.defaultBlockState());
            }
        }
        stage.fill(new BlockPos(-12, FLOOR + 1, 13), new BlockPos(12, CEILING - 1, 13),
                Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
        for (int x : new int[]{-12, 12}) {
            stage.fill(new BlockPos(x, FLOOR + 1, -15), new BlockPos(x, CEILING - 1, 13),
                    Blocks.CYAN_TERRACOTTA.defaultBlockState());
            for (int z = -11; z <= 8; z += 6) {
                stage.fill(new BlockPos(x, FLOOR + 6, z), new BlockPos(x, FLOOR + 10, z + 2),
                        Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
            }
        }
        for (int x = -11; x <= 11; x += 4) {
            stage.fill(new BlockPos(x, FLOOR + 1, 12), new BlockPos(x, CEILING - 1, 12),
                    Blocks.POLISHED_BLACKSTONE.defaultBlockState());
        }
        for (int y = FLOOR + 2; y < CEILING; y += 4) {
            for (int x = -11; x <= 11; x += 2) {
                stage.block(new BlockPos(x, y, 12), Blocks.SEA_LANTERN.defaultBlockState());
            }
        }
        for (int x : new int[]{-10, 10}) {
            stage.fill(new BlockPos(x, FLOOR + 1, 6), new BlockPos(x, CEILING - 1, 6),
                    Blocks.POLISHED_BLACKSTONE_BRICKS.defaultBlockState());
            stage.fill(new BlockPos(x, FLOOR + 2, 5), new BlockPos(x, CEILING - 2, 5),
                    Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        }
        for (int x = -8; x <= 8; x++) {
            stage.block(new BlockPos(x, FLOOR, -2), (x % 2 == 0 ? Blocks.YELLOW_CONCRETE : Blocks.BLACK_CONCRETE).defaultBlockState());
            stage.block(new BlockPos(x, CEILING, -2), (x % 2 == 0 ? Blocks.CYAN_CONCRETE : Blocks.BLACK_CONCRETE).defaultBlockState());
        }
        stage.fill(new BlockPos(-2, FLOOR + 1, 1), new BlockPos(1, FLOOR + 1, 3),
                Blocks.POLISHED_ANDESITE.defaultBlockState());
    }

    @Override
    public SceneWarmup warmup(ClientLevel level) {
        return SceneWarmup.forArea(level, new BlockPos(-12, FLOOR, -16), new BlockPos(12, CEILING, 13))
                .requireBlock(new BlockPos(0, FLOOR, 0), Blocks.POLISHED_DEEPSLATE.defaultBlockState())
                .requireBlock(new BlockPos(0, CEILING, 0), Blocks.POLISHED_DEEPSLATE.defaultBlockState())
                .requireBlock(new BlockPos(0, 71, 13), Blocks.LIGHT_GRAY_CONCRETE.defaultBlockState());
    }

    @Override
    public Decorator decorate(ClientLevel level) {
        if (!SceneProps.physicsAvailable()) throw new IllegalStateException("The gravity film requires native Box3D");
        RigidBodyWorld physics = new RigidBodyWorld(List.of(), List.of(), RigidBodyWorld.DEFAULT_SUBSTEP_COUNT);
        List<Drop> drops = new ArrayList<>();
        try {
            physics.setSimulationHertz(120);
            physics.addGroundPlane(FLOOR + 1, .55f, .34f);
            physics.addStaticBoxCollider(new Vector3f(-14, CEILING, -16), new Vector3f(14, CEILING + 1, 14), .55f, .28f);
            physics.addStaticBoxCollider(new Vector3f(-2, FLOOR + 1, 1), new Vector3f(2, FLOOR + 2, 4), .61f, .27f);
            physics.addStaticBoxCollider(new Vector3f(-13, FLOOR + 1, -16), new Vector3f(-11, CEILING, 14), .55f, .18f);
            physics.addStaticBoxCollider(new Vector3f(12, FLOOR + 1, -16), new Vector3f(13, CEILING, 14), .55f, .18f);
            createDrops(drops);
            return new BaseDecorator() {
                private int simulatedFrame;
                private ClientLevel cameraWorld;
                private final List<CrateDisplay> displays = new ArrayList<>();

                @Override
                public void frame(double seconds) {
                    int targetFrame = (int) Math.round(seconds * FPS);
                    while (simulatedFrame < targetFrame) {
                        advance(physics, drops, ++simulatedFrame);
                    }
                }

                @Override
                public void cameraLevel(ClientLevel world) {
                    if (cameraWorld != world) {
                        clearDisplays();
                        cameraWorld = world;
                        for (Drop drop : drops) {
                            CrateDisplay display = new CrateDisplay(world, drop.material(), drop.size());
                            display.pose(drop.body());
                            world.addEntity(display);
                            displays.add(display);
                        }
                        LogUtils.getLogger().info("FILM_GRAVITY_DISPLAYS count={} world={}", displays.size(), world.dimension().location());
                    }
                    for (int index = 0; index < displays.size(); index++) {
                        displays.get(index).pose(drops.get(index).body());
                    }
                }

                private void clearDisplays() {
                    for (CrateDisplay display : displays) cameraWorld.removeEntity(display.getId(), Entity.RemovalReason.DISCARDED);
                    displays.clear();
                }

                @Override
                protected void release() {
                    clearDisplays();
                    physics.close();
                }
            };
        } catch (RuntimeException | Error failure) {
            physics.close();
            throw failure;
        }
    }

    private static void createDrops(List<Drop> drops) {
        Random random = new Random(1473);
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 7; column++) {
                float x = (column - 3) * 1.54f;
                float y = 72.8f + row * 1.88f;
                float z = 2.6f - row * 1.46f;
                float size = .94f + random.nextFloat() * .27f;
                Quaternionf orientation = new Quaternionf().rotationXYZ(random.nextFloat() * .30f,
                        random.nextFloat() * 1.3f, random.nextFloat() * .36f - .18f);
                GenericRigidBody body = GenericRigidBody.box(new Vector3f(.5f * size), size * size * size)
                        .at(x, y, z).rotation(orientation).angularVelocity(new Vector3f(0, 0, (column - 3) * .11f))
                        .friction(.61f).restitution(.29f).damping(.13f, .38f);
                BlockState material = MATERIALS[(row * 2 + column) % MATERIALS.length];
                drops.add(new Drop(material, size, body, frameAt(FIRST_RELEASE + .61 * row + Math.abs(column - 3) * .095)));
            }
        }
    }

    private static void advance(RigidBodyWorld physics, List<Drop> drops, int frame) {
        for (Drop drop : drops) {
            if (frame == drop.releaseFrame() && !physics.add(drop.body())) {
                throw new IllegalStateException("Box3D could not release a crate");
            }
        }
        if (frame == frameAt(REVERSE) || frame == frameAt(RESTORE)) {
            float gravity = frame == frameAt(REVERSE) ? GRAVITY : -GRAVITY;
            physics.setGravity(new Vector3f(0, gravity, 0));
            physics.wake();
            LogUtils.getLogger().info("FILM_GRAVITY frame={} accelerationY={}", frame, gravity);
        }
        physics.step(1f / FPS, RigidBodyWorld.KinematicDriver.none());
    }

    private static int frameAt(double seconds) {
        return (int) Math.round(seconds * FPS);
    }

    private record Drop(BlockState material, float size, GenericRigidBody body, int releaseFrame) {}

    private static final class CrateDisplay extends Display.BlockDisplay {
        private final float size;
        private final CompoundTag data = new CompoundTag();

        CrateDisplay(ClientLevel level, BlockState block, float size) {
            super(EntityType.BLOCK_DISPLAY, level);
            this.size = size;
            data.put("block_state", NbtUtils.writeBlockState(block));
            data.putFloat("width", 2.1f);
            data.putFloat("height", 2.1f);
            CompoundTag brightness = new CompoundTag();
            brightness.putInt("block", 10);
            brightness.putInt("sky", 12);
            data.put("brightness", brightness);
        }

        void pose(GenericRigidBody body) {
            Vector3f center = body.positionRef();
            Quaternionf rotation = body.rotationRef();
            Vector3f offset = rotation.transform(new Vector3f(-size * .5f));
            Transformation transform = new Transformation(offset, rotation, new Vector3f(size), null);
            data.put("transformation", Transformation.CODEC.encodeStart(NbtOps.INSTANCE, transform).getOrThrow());
            readAdditionalSaveData(data);
            setPos(center.x, center.y, center.z);
            setOldPosAndRot();
            // The detached camera may render several frames between entity ticks.
            tick();
        }
    }
}
