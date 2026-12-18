package test.lattice.modelling.demo.film;

import com.mojang.logging.LogUtils;
import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.rendering.output.FrameTexture;
import cn.kycraft.lattice.rendering.output.OutputFrame;
import cn.kycraft.lattice.rendering.output.WorldCameraView;
import cn.kycraft.lattice.rendering.output.camera.CameraHandle;
import cn.kycraft.lattice.rendering.output.camera.CameraRenderSettings;
import cn.kycraft.lattice.rendering.output.camera.CameraState;
import cn.kycraft.lattice.rendering.output.mc.MinecraftCameras;
import cn.kycraft.lattice.rendering.output.mc.MinecraftWorldViews;
import cn.kycraft.lattice.scene.MinecraftStage;
import cn.kycraft.lattice.scene.SceneWarmup;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Records the website films: one disposable stage per film, a free camera driven by the film's
 * clock, and a frame-clocked ffmpeg sink. No HUD, no prompts, no live presentation — the output
 * is the mp4 under {@code debug/films/}.
 *
 * <p>Opt in from the command line with {@code -PlatticeFilm=dustlight,gravity} (or
 * {@code all}). Films run sequentially in one client session; the game exits after the last one
 * unless {@code -PlatticeFilmQuit=false}. A third-party shader pack can be bound per film with
 * {@code -PlatticeFilmShaderpack=/absolute/path/to/pack.zip}; without one the camera records the
 * vanilla pipeline.</p>
 */
@EventBusSubscriber(modid = Lattice.MODID, value = Dist.CLIENT)
public final class FilmDirector {
    private static final org.slf4j.Logger LOGGER = LogUtils.getLogger();
    private static final String SELECTION = System.getProperty("lattice.film", "");
    private static final String FFMPEG = System.getProperty("lattice.film.ffmpeg", "ffmpeg");
    private static final String SHADERPACK = System.getProperty("lattice.film.shaderpack", "");
    private static final String WORLD = System.getProperty("lattice.film.world", "film-stage");
    private static final boolean PREVIEW = Boolean.getBoolean("lattice.film.preview");
    private static final boolean QUIT = Boolean.getBoolean("lattice.film.quit");
    private static final long START = System.nanoTime();

    private static final Map<String, Supplier<Film>> FILMS = films();
    private static final Deque<String> QUEUE = new ArrayDeque<>();
    private static Session session;
    private static boolean queued;
    private static int cooldown;
    private static int worldWait;
    private static boolean worldRequested;
    private static boolean stopped;

    private FilmDirector() {
    }

    private static Map<String, Supplier<Film>> films() {
        Map<String, Supplier<Film>> map = new LinkedHashMap<>();
        map.put("tidal", TidalFilm::new);
        map.put("dustlight", DustlightFilm::new);
        map.put("spotlight", SpotlightFilm::new);
        map.put("rose", RoseWindowFilm::new);
        map.put("gravity", GravityFilm::new);
        map.put("homecoming", HomecomingFilm::new);
        return Collections.unmodifiableMap(map);
    }

    @SubscribeEvent
    public static void commands(RegisterClientCommandsEvent event) {
        var film = Commands.literal("film");
        for (String id : FILMS.keySet()) {
            film.then(Commands.literal(id).executes(context -> {
                queue(id);
                return 1;
            }));
        }
        film.then(Commands.literal("stop").executes(context -> {
            stop();
            return 1;
        }));
        event.getDispatcher().register(Commands.literal("lattice_film").then(film));
        event.getDispatcher().register(Commands.literal("lattice").then(Commands.literal("demo").then(film)));
    }

    public static void queue(String id) {
        if (!FILMS.containsKey(id)) throw new IllegalArgumentException("Unknown film: " + id);
        QUEUE.addLast(id);
    }

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (stopped) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (!queued) {
            if (!enqueueSelection(minecraft)) return;
            queued = true;
        }
        if (System.nanoTime() - START > Duration.ofMinutes(45).toNanos()) {
            fail("Film recording timed out");
            return;
        }
        Session current = session;
        if (current != null) {
            current.tick(minecraft);
            return;
        }
        if (cooldown > 0) {
            cooldown--;
            return;
        }
        if (QUEUE.isEmpty()) {
            finishSession(minecraft);
            return;
        }
        if (minecraft.level == null || minecraft.player == null || minecraft.getOverlay() != null) {
            requestWorld(minecraft);
            return;
        }
        try {
            session = new Session(FILMS.get(QUEUE.removeFirst()).get(), minecraft);
        } catch (RuntimeException failure) {
            fail(failure.getMessage());
        }
    }

    /** Starts the camera update at the top of the frame, before the world view is sampled. */
    @SubscribeEvent
    public static void frame(RenderFrameEvent.Pre event) {
        Session current = session;
        if (current == null || current.decorator == null || current.finished) return;
        current.decorator.frame(current.seconds());
    }

    @SubscribeEvent
    public static void cameraStage(RenderLevelStageEvent event) {
        Session current = session;
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_SKY || current == null || current.finished
                || current.camera == null || !current.camera.viewId().equals(MinecraftWorldViews.currentViewId())) return;
        current.decorator.cameraLevel(Minecraft.getInstance().level);
    }

    private static boolean enqueueSelection(Minecraft minecraft) {
        if (!SELECTION.isEmpty()) {
            if (SELECTION.equals("all")) {
                QUEUE.addAll(FILMS.keySet());
                return true;
            }
            for (String id : SELECTION.split(",")) {
                String name = id.trim().toLowerCase(Locale.ROOT);
                if (!FILMS.containsKey(name)) {
                    fail("Unknown film in lattice.film: " + name);
                    return false;
                }
                QUEUE.addLast(name);
            }
            return true;
        }
        return !QUEUE.isEmpty();
    }

    private static void requestWorld(Minecraft minecraft) {
        if (worldRequested || ++worldWait < 60) return;
        worldRequested = true;
        try {
            // A reused save stalls on its loading overlay in headless mode; a fresh, uniquely named
            // world always reaches the stage teleport. The world itself is disposable.
            String world = WORLD + "-" + Long.toString(System.currentTimeMillis(), 36);
            var settings = new net.minecraft.world.level.LevelSettings(world,
                    net.minecraft.world.level.GameType.CREATIVE, false,
                    net.minecraft.world.Difficulty.NORMAL, true,
                    new net.minecraft.world.level.GameRules(),
                    net.minecraft.world.level.WorldDataConfiguration.DEFAULT);
            minecraft.createWorldOpenFlows().createFreshLevel(world, settings,
                    net.minecraft.world.level.levelgen.WorldOptions.defaultWithRandomSeed(),
                    net.minecraft.world.level.levelgen.presets.WorldPresets::createNormalWorldDimensions,
                    minecraft.screen);
            LOGGER.info("FILM_WORLD_REQUESTED world={}", world);
        } catch (RuntimeException failure) {
            worldRequested = false;
            worldWait = 0;
            fail("Cannot open film world " + WORLD + ": " + failure.getMessage());
        }
    }

    private static void finishSession(Minecraft minecraft) {
        if (!QUIT || stopped) {
            stopped = true;
            return;
        }
        stopped = true;
        LOGGER.info("FILM_ALL_DONE");
        minecraft.stop();
    }

    private static void fail(String message) {
        LOGGER.error("FILM_FAILED {}", message);
        stopped = true;
        if (QUIT) Minecraft.getInstance().stop();
    }

    /** One film in flight. All mutable camera/encoder state lives here. */
    static final class Session {
        final Film film;
        volatile MinecraftStage stage;
        volatile String failure;
        SceneWarmup warmup;
        Film.Decorator decorator;
        CameraHandle camera;
        FilmRecorder recorder;
        int frames;
        int cameraWarmup = 75;
        int wait;
        boolean finished;
        boolean starting;

        Session(Film film, Minecraft minecraft) {
            this.film = film;
            minecraft.options.hideGui = true;
            minecraft.setScreen(null);
            var player = minecraft.player;
            var server = minecraft.getSingleplayerServer();
            if (player == null || server == null) throw new IllegalStateException("A private singleplayer world is required");
            var playerId = player.getUUID();
            server.execute(() -> {
                try {
                    var serverPlayer = server.getPlayerList().getPlayer(playerId);
                    if (serverPlayer == null) throw new IllegalStateException("Player left before the stage opened");
                    stage = MinecraftStage.open(serverPlayer, film.dimension(), film.entry(),
                            film.entryYaw(), film.entryPitch(), film::build);
                } catch (RuntimeException problem) {
                    failure = problem.getMessage();
                }
            });
            LOGGER.info("FILM_START id={} title={} seconds={} fps={} size={}x{}",
                    film.id(), film.title(), film.seconds(), film.fps(), film.width(), film.height());
        }

        double seconds() {
            if (PREVIEW) return (film.seconds() - 1.0 / film.fps()) * frames / (totalFrames() - 1);
            return frames / (double) film.fps();
        }

        int totalFrames() {
            return PREVIEW ? 3 : (int) Math.round(film.seconds() * film.fps());
        }

        void tick(Minecraft minecraft) {
            if (finished) return;
            if (failure != null) {
                abort(failure);
                return;
            }
            if (stage == null) {
                if (++wait > 1200) abort("Stage did not open");
                return;
            }
            ClientLevel level = minecraft.level;
            if (level == null || !level.dimension().equals(film.dimension())) {
                if (++wait > 1200) abort("Stage teleport did not complete");
                return;
            }
            if (starting) {
                if (camera != null && camera.state() == CameraState.FAILED) {
                    abort(camera.failure().map(Throwable::toString).orElse("Camera failed"));
                }
                return;
            }
            if (warmup == null) warmup = film.warmup(level);
            if (!warmup.ready()) {
                if (++wait > 4000) abort("Stage geometry did not warm up: " + warmup.waitReason());
                return;
            }
            try {
                begin(level, minecraft);
            } catch (Exception problem) {
                abort(problem.getMessage());
            }
        }

        private void begin(ClientLevel level, Minecraft minecraft) throws Exception {
            starting = true;
            decorator = film.decorate(level);
            Path directory = minecraft.gameDirectory.toPath().resolve("debug/films");
            recorder = FilmRecorder.open(directory.resolve(film.id() + (PREVIEW ? "-preview" : "") + ".mp4"),
                    film.width(), film.height(), film.fps(), FFMPEG);
            CameraRenderSettings settings = new CameraRenderSettings(
                    film.renderDistance(),
                    CameraRenderSettings.Quality.FANCY,
                    shaderPack(minecraft),
                    java.util.List.of(),
                    2,
                    true);
            camera = MinecraftCameras.createFree("film:" + film.id(), this::pose, settings, this::deliver);
            LOGGER.info("FILM_CAMERA id={} shader={} output={}", film.id(), settings.shader(), recorder.target());
        }

        private CameraRenderSettings.Shader shaderPack(Minecraft minecraft) throws java.io.IOException {
            if (SHADERPACK.isEmpty()) return CameraRenderSettings.Shader.disabled();
            Path candidate = Path.of(SHADERPACK);
            if (!candidate.isAbsolute()) candidate = minecraft.gameDirectory.toPath().resolve(SHADERPACK);
            if (!Files.exists(candidate)) throw new java.io.IOException("Shader pack does not exist: " + candidate);
            return CameraRenderSettings.Shader.pack(candidate.toAbsolutePath());
        }

        private WorldCameraView pose() {
            return film.pose(seconds(), film.width(), film.height());
        }

        private void deliver(OutputFrame<FrameTexture> frame) {
            if (finished || recorder == null) return;
            // Detached cameras have their own chunk builds and temporal shader history.
            if (cameraWarmup > 0) {
                cameraWarmup--;
                return;
            }
            try {
                recorder.write(frame.resource());
                frames++;
                if (frames >= totalFrames()) finish();
            } catch (Exception problem) {
                abort(problem.getMessage());
            }
        }

        private void finish() {
            if (finished) return;
            finished = true;
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.execute(() -> {
                String output = recorder == null ? "closed" : recorder.target().toString();
                close();
                LOGGER.info("FILM_DONE id={} frames={} output={}", film.id(), frames, output);
                session = null;
                cooldown = 40;
            });
        }

        private void abort(String message) {
            if (finished) return;
            finished = true;
            LOGGER.error("FILM_ABORTED id={} reason={}", film.id(), message);
            Minecraft minecraft = Minecraft.getInstance();
            minecraft.execute(() -> {
                close();
                session = null;
                if (QUIT) {
                    stopped = true;
                    minecraft.stop();
                }
            });
        }

        private void close() {
            Minecraft minecraft = Minecraft.getInstance();
            if (camera != null) {
                try {
                    camera.close();
                } catch (Exception problem) {
                    LOGGER.warn("Film camera close failed", problem);
                }
                camera = null;
            }
            if (recorder != null) {
                try {
                    recorder.close();
                } catch (Exception problem) {
                    LOGGER.error("Film encoder close failed for {}", film.id(), problem);
                }
                recorder = null;
            }
            if (decorator != null) {
                try {
                    decorator.close();
                } catch (Exception problem) {
                    LOGGER.warn("Film decorator close failed", problem);
                }
                decorator = null;
            }
            var currentStage = stage;
            stage = null;
            if (currentStage != null) {
                var server = minecraft.getSingleplayerServer();
                if (server != null) server.execute(currentStage::close);
            }
            if (minecraft.player != null) minecraft.options.hideGui = false;
        }
    }

    private static void stop() {
        Session current = session;
        if (current == null) return;
        current.abort("Stopped by command");
        QUEUE.clear();
        stopped = true;
        var player = Minecraft.getInstance().player;
        if (player != null) player.displayClientMessage(Component.literal("Film recording stopped"), false);
    }
}
