package test.lattice.slp.javet.gameTest;

import cn.kycraft.lattice.Lattice;
import cn.kycraft.lattice.core.resource.ResourceSystem;
import cn.kycraft.lattice.core.vfs.VfsPath;
import cn.kycraft.lattice.core.vfs.VfsReadOnlyException;
import cn.kycraft.lattice.core.vfs.backend.MountTableVfs;
import cn.kycraft.lattice.scripting.ScriptConsole;
import cn.kycraft.lattice.scripting.ScriptingSystem;
import cn.kycraft.lattice.scripting.discovery.ScriptThread;
import cn.kycraft.lattice.scripting.discovery.ScriptThreadGroup;
import cn.kycraft.lattice.scripting.game.ScriptExternalEvents;
import cn.kycraft.lattice.scripting.game.ScriptGame;
import cn.kycraft.lattice.scripting.game.ScriptGameEventBridge;
import cn.kycraft.lattice.scripting.game.ScriptGamePackets;
import cn.kycraft.lattice.scripting.game.ScriptGameRuntime;
import cn.kycraft.lattice.scripting.security.Api;
import cn.kycraft.lattice.scripting.value.ScriptValue;
import cn.kycraft.lattice.slp.javet.JavetScriptEngine;
import cn.kycraft.lattice.slp.javet.LatticeJavet;
import io.netty.buffer.Unpooled;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.GameTestServer;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundStopSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.BusBuilder;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.ItemEntityPickupEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

@GameTestHolder
@PrefixGameTestTemplate(false)
@EventBusSubscriber(modid = LatticeJavet.MODID)
public final class ScriptGameApiGameTest {
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void placeGameTestGrid(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server instanceof GameTestServer && server.getTickCount() == 1) {
            // The harness picks a random grid origin after this event. Some origins never reach
            // entity-ticking status and the test's timeout does not count those ticks.
            server.overworld().getRandom().setSeed(374L);
        }
    }

    @GameTest(template = "fsmscriptinggametest.empty", templateNamespace = "lattice_javet",
            batch = "scriptGameApi", timeoutTicks = 240)
    @SuppressWarnings("removal")
    public static void scriptDrivesWorldAndCommands(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        ScriptGameRuntime runtime = Lattice.getBean(ScriptingSystem.class).gameRuntime(server);
        if (runtime == null || LatticeJavet.ENGINE_TYPE == null) {
            helper.fail("Game script runtime did not start");
            return;
        }

        String dimension = helper.getLevel().dimension().location().toString();
        BlockPos position = helper.absolutePos(new BlockPos(1, 1, 1));
        ServerPlayer player = ScriptTestPlayer.join(helper);
        ServerLevel nether = server.getLevel(Level.NETHER);
        helper.assertTrue(nether != null, "Test server did not create the Nether");
        nether.setChunkForced(0, 0, true);
        nether.getChunk(0, 0);
        helper.getLevel().setBlockAndUpdate(position.east(), Blocks.REDSTONE_BLOCK.defaultBlockState());
        Results results = new Results();
        UUID offlinePlayer = UUID.randomUUID();
        ScriptThreadGroup group = new ScriptThreadGroup("game-api-test", null);
        IEventBus externalBus = BusBuilder.builder().build();
        ScriptExternalEvents.Subscription monitor = ScriptExternalEvents.bindServer(externalBus, ExternalProbeEvent.class,
                ResourceLocation.parse("javet_content_test:external_monitor"), EventPriority.HIGH,
                event -> event.player.getServer(), event -> Map.of("signal", event.signal));
        ScriptExternalEvents.Subscription external = ScriptExternalEvents.bindCancellableServer(externalBus, ExternalProbeEvent.class,
                ResourceLocation.parse("javet_content_test:external_probe"), EventPriority.LOWEST,
                event -> event.player.getServer(), event -> Map.of("id", "javet_content_test:machine",
                        "player", event.player.getStringUUID(), "signal", event.signal));

        String script = """
                function checked(next) {
                    return (value, error) => {
                        try {
                            if (error != null) throw Error(error)
                            next(value)
                        } catch (cause) {
                            TestResults.failed(String(cause.stack || cause))
                        }
                    }
                }
                function check(ok, context) {
                    if (!ok) throw Error(context)
                }
                check(Game.side() === "server", "wrong logical side")
                const blocks = Game.blocks()
                const block = blocks.at("%s", %d, %d, %d)
                check(blocks === Game.blocks() && block === blocks.at(block.dimension(), block.x(), block.y(), block.z()),
                      "blocks wrapper identity")
                const worlds = Game.worlds()
                const world = worlds.get(block.dimension())
                check(worlds === Game.worlds() && world === worlds.get(world.dimension())
                      && world.block(block.x(), block.y(), block.z()) === block, "world and block wrapper identity")
                const commands = Game.commands()
                const worldData = Game.data()
                const items = Game.items()
                const entities = Game.entities()
                const player = "%s"
                const offlinePlayer = "%s"
                /** @param {string} key */
                const dataKey = key => `api-test/${player}/${key}`
                const audio = Game.audio()
                const sound = audio.sound("javet_content_test:bell")
                check(audio === Game.audio() && sound === audio.sound(sound.id()), "sound wrapper identity")
                sound.get(checked(definition => {
                    check(definition.rangeAtVolumeOne === 24 && definition.rangeAtVolumeTwo === 24, "fixed sound range")
                    sound.broadcast(world.dimension(), block.x(), block.y(), block.z(), {}, checked(started => {
                        check(started, "sound broadcast")
                        sound.playFor(player, block.x() + 0.5, block.y(), block.z(), { category: "voice", pitch: 1.5 },
                            checked(sent => {
                                check(sent, "sound packet")
                                sound.stopFor(player, "voice", checked(stopped => check(stopped, "stop sound packet")))
                            }))
                    }))
                }))
                const slot = items.slot(player, 0)
                check(slot === Game.items().slot(player, 0), "inventory wrapper identity")
                const network = Game.network()
                const channel = "game-api-test"
                let gotForm = false
                let liveForm
                let liveChanged = false
                let staleUpdateRejected = false
                let liveSubmitted = false
                let workspaceChanged = false
                let gotRpcReply = false
                let rpcTokenConsumed = false
                let observedCommandResult = false
                let externalObserved = false
                let externalIntercepted = false
                let offHand = false
                let itemUsedOnBlock = false
                let attacked = false
                let attackedBlock = false
                let pickedUp = false
                let tossed = false
                let worldReady = false
                let worldTick = false
                let worldLoaded = false
                let worldSaved = false
                let worldUnloaded = false
                let chunkLoaded = false
                let chunkUnloaded = false
                const chunkX = Math.floor(block.x() / 16)
                const chunkZ = Math.floor(block.z() / 16)
                function finish() {
                    const missing = Object.entries({gotForm, liveChanged, staleUpdateRejected, liveSubmitted, workspaceChanged,
                        gotRpcReply, rpcTokenConsumed, observedCommandResult, offHand, itemUsedOnBlock, attacked, attackedBlock,
                        pickedUp, tossed, worldReady, worldTick, worldLoaded, worldSaved, worldUnloaded, chunkLoaded, chunkUnloaded,
                        externalObserved, externalIntercepted})
                        .filter(([, observed]) => !observed).map(([event]) => event)
                    TestResults.observed(missing.join(", "))
                    if (missing.length === 0) TestResults.passed()
                }
                const events = Game.events()
                events.listen("external:javet_content_test:external_monitor", {id: "javet_content_test:external_monitor",
                    fields: {signal: 3}}, checked(event => {
                    check(!externalObserved && event.signal === 3, "External event monitor snapshot")
                    externalObserved = true
                    finish()
                }))
                events.interceptMatching("external:javet_content_test:external_probe", {
                    id: "javet_content_test:machine", player, fields: {signal: 7}
                }, checked(event => {
                    check(!externalIntercepted && event.player === player && event.signal === 7, "External event filter")
                    externalIntercepted = true
                    finish()
                }))
                let readOnlyEventRejected = false
                try {
                    events.interceptMatching("external:javet_content_test:external_monitor", {}, () => {})
                } catch (error) {
                    readOnlyEventRejected = String(error).includes("Event cannot be intercepted")
                }
                check(readOnlyEventRejected, "External monitor allowed an interception")
                const workspace = Game.resources().workspace()
                check(workspace === Game.resources().workspace(), "Workspace wrapper identity")
                const changes = workspace.watch("live", checked(change => {
                    check(change.changes.some(entry => entry.kind === "moved"
                        && entry.path === "live/payload" && entry.previousPath === "live/input"), "Workspace move event")
                    check(workspace.readBase64("live/payload", 16) === "AQID", "Workspace binary round trip")
                    check(workspace.unwatch(changes), "Workspace unsubscribe from inside the callback")
                    workspace.delete("live")
                    workspaceChanged = true
                    finish()
                }))
                const transaction = workspace.transaction([
                    {type: "mkdirs", path: "live"},
                    {type: "write_base64", path: "live/input", base64: "AQID"},
                    {type: "move", path: "live/input", target: "live/payload"}
                ])
                check(transaction.changes.length === 3, "Workspace transaction change count: " + transaction.changes.length)
                check(workspace.stat("live/input").kind === "missing", "Workspace source still exists after move")
                check(workspace.stat("live/payload").size === 3, "Workspace destination size is not a JavaScript number of 3")
                Game.events().on("world.ready", checked(event => {
                    check(event.worlds.some(snapshot => snapshot.dimension === world.dimension()), "world readiness snapshot")
                    worldReady = true
                    finish()
                }))
                const worldTicks = Game.events().on("world.tick", checked(event => {
                    if (event.dimension !== world.dimension()) return
                    check(typeof event.gameTime === "number" && typeof event.dayTime === "number", "world tick snapshot")
                    worldTick = true
                    Game.events().off(worldTicks)
                    finish()
                }))
                Game.events().on("world.load", checked(event => {
                    worldLoaded = event.dimension === world.dimension() && event.maxY > event.minY
                    finish()
                }))
                Game.events().on("world.save", checked(event => {
                    worldSaved = event.dimension === world.dimension()
                    finish()
                }))
                Game.events().on("world.unload", checked(event => {
                    worldUnloaded = event.dimension === world.dimension()
                    finish()
                }))
                Game.events().on("chunk.load", checked(event => {
                    if (event.dimension !== world.dimension() || event.chunkX !== chunkX || event.chunkZ !== chunkZ) return
                    check(event.newlyGenerated === false, "chunk load snapshot")
                    chunkLoaded = true
                    finish()
                }))
                Game.events().on("chunk.unload", checked(event => {
                    chunkUnloaded = event.dimension === world.dimension() && event.chunkX === chunkX && event.chunkZ === chunkZ
                    finish()
                }))
                blocks.intercept("minecraft:lever", "use", checked(event => {
                    check(event.hand === "off_hand" && event.player === player && event.face === "up", "off-hand interaction")
                    offHand = true
                    finish()
                }))
                blocks.intercept("minecraft:lever", "attack", checked(event => {
                    check(event.hand === "main_hand" && event.player === player, "block attack")
                    attackedBlock = true
                    finish()
                }))
                items.on("minecraft:stick", "use_on", checked(event => {
                    check(event.hand === "off_hand" && event.x === block.x() && event.count === 1, "off-hand item use")
                    itemUsedOnBlock = true
                    finish()
                }))
                items.on("minecraft:stick", "pickup", checked(event => {
                    check(event.player === player && event.count === 3 && event.pickedUp === 2 && event.remaining === 1,
                          "partial pickup snapshot")
                    pickedUp = true
                    finish()
                }))
                items.on("minecraft:stick", "toss", checked(event => {
                    check(event.player === player && typeof event.itemEntity === "string", "toss snapshot")
                    tossed = true
                    finish()
                }))
                entities.intercept("minecraft:pig", "attack", checked(event => {
                    check(event.player === player && event.hand === "main_hand", "entity attack event")
                    attacked = true
                    finish()
                }))
                const forms = Game.forms()
                const updatedForm = {
                    title: "Live form revision two",
                    fields: [{ id: "confirmed", type: "toggle", initial: true }]
                }
                Game.events().on("form.input", checked(input => {
                    check(input.form === liveForm && input.player === player && input.revision === 1 &&
                        input.values.name === "Lattice", "Live form input correlation or validation")
                    if (input.kind === "change") {
                        check(!liveChanged && input.action === "", "Unexpected change event")
                        liveChanged = true
                        finish()
                        return
                    }
                    check(input.action === "refresh" && liveChanged, "Disabled or unknown action delivered")
                    forms.update(input.player, input.form, input.revision, updatedForm, checked(updated => {
                        check(updated, "Live form update")
                        forms.update(player, liveForm, 1, updatedForm, checked(stale => {
                            check(!stale, "Live form accepted a stale update")
                            staleUpdateRejected = true
                            finish()
                        }))
                    }))
                }))
                network.on(channel, checked(message => {
                    check(message.player === player && message.data.ready === true, "serverbound script message")
                    forms.open(player, {
                        title: "Game API test",
                        fields: [
                            { id: "name", type: "text", max_length: 10 },
                            { id: "alerts", type: "toggle" },
                            { id: "direction", type: "choice", options: ["east", "west"] }
                        ]
                    }, checked(form => {
                        check(form.status === "submitted" && form.values.name === "Lattice"
                              && form.values.alerts === true && form.values.direction === "west", "form reply")
                        gotForm = true
                        finish()
                        liveForm = forms.openLive(player, {
                            title: "Live form revision one",
                            fields: [{ id: "name", type: "text", max_length: 10 }],
                            actions: [{ id: "disabled", enabled: false }, { id: "refresh" }]
                        }, checked(result => {
                            check(result.status === "submitted" && result.values.confirmed === true &&
                                !("name" in result.values), "Live form accepted a stale submission")
                            liveSubmitted = true
                            finish()
                        }))
                    }))
                }))
                network.handle("question_for_server", checked(request => {
                    check(request.player === player && request.data.count === 8, "incoming RPC sender or payload")
                    network.respond(request.token, {answer: request.data.count + 1}, checked(sent => {
                        check(sent, "RPC reply")
                        network.respond(request.token, {answer: 0}, checked(sentAgain => {
                            check(!sentAgain, "RPC token accepted a second reply")
                            rpcTokenConsumed = true
                            finish()
                        }))
                    }))
                }))
                let customEvent = false
                let commandEvent = false
                const subscription = Game.events().on("custom:game_api_test", event => {
                    customEvent = event.data.value === 9
                    Game.events().off(subscription)
                })
                Game.events().on("command.before", event => {
                    if (event.command === "lattice_script ksg_test_command hello world") commandEvent = true
                })
                Game.events().on("command.result", checked(event => {
                    if (event.command !== "time query daytime") return
                    check(!observedCommandResult && event.origin === "script" && event.success && event.messages.length > 0
                          && event.package === "lattice:game-api-test",
                          "script command result event")
                    observedCommandResult = true
                    finish()
                }))
                Game.events().emit("game_api_test", { value: 9 })
                commands.register("ksg_test_command", 2, checked(context => {
                    check(context.arguments === "hello world", "custom command arguments")
                    check(commandEvent, "vanilla command event")
                    commands.reply(context.invocation, "reply from JS", true, checked(replied => {
                        check(replied, "custom command reply")
                        check(customEvent, "custom event")
                        network.sendToPlayer(player, channel, { hello: 4 }, checked(sent => {
                            check(sent, "clientbound script message")
                        }))
                        network.broadcast("game-api-broadcast", {value: 42}, checked(count => check(count === 1, "broadcast delivery count")))
                        network.capabilities(player, checked(capabilities => {
                            check(capabilities.messages && capabilities.forms && capabilities.requests && capabilities.liveForms,
                                "payload negotiation")
                            network.requestToPlayer(player, "question_for_client", {count: 11}, checked(answer => {
                                check(answer.answer === 12, "wrong or forged RPC reply")
                                gotRpcReply = true
                                finish()
                            }))
                        }))
                    }))
                }))
                function verifyCommands() {
                    TestResults.stage("commands")
                    commands.execute("time query daytime", checked(result => {
                        check(result.success && result.messages.length > 0, "vanilla command result")
                        commands.execute("lattice_script ksg_test_missing_command", checked(missing => {
                            check(!missing.success && missing.messages.some(text => text.includes("Unknown or unavailable")),
                                  "missing script command must report failure")
                            commands.execute("lattice_script ksg_test_command hello world", checked(() => {}))
                        }))
                    }))
                }
                async function verifyEnvironment() {
                    TestResults.stage("world")
                    const result = invoke => new Promise((resolve, reject) => {
                        invoke((value, error) => error === null ? resolve(value) : reject(Error(error)))
                    })
                    const [previous, loadedWorlds, chunk, unloaded, biome, height] = await Promise.all([
                        result(done => world.get(done)),
                        result(done => worlds.list(done)),
                        result(done => world.chunk(chunkX, chunkZ, done)),
                        result(done => world.chunk(1999999, 1999999, done)),
                        result(done => world.biomeAt(block.x(), block.y(), block.z(), done)),
                        result(done => world.heightAt(block.x(), block.z(), "world_surface", done))
                    ])
                    check(previous.dimension === world.dimension() && loadedWorlds.some(level => level.dimension === previous.dimension),
                          "dimension lookup")
                    check(chunk.chunkX === chunkX && chunk.chunkZ === chunkZ && chunk.status === "entity_ticking"
                          && unloaded === null, "loaded and unloaded chunk queries")
                    check(typeof biome === "string" && height > block.y() && height <= previous.maxY, "biome and height map")
                    await result(done => world.setDayTime(6000, done))
                    await result(done => world.setWeather("rain", 1200, done))
                    const changed = await result(done => world.get(done))
                    check(changed.dayTime >= 6000 && changed.dayTime < 6100 && changed.weather === "rain", "world time and weather")
                    await result(done => world.setDayTime(previous.dayTime, done))
                    await result(done => world.setWeather(previous.weather, 1200, done))
                    const handle = world.chunkHandle(chunkX, chunkZ)
                    check(handle === world.chunkHandle(chunkX, chunkZ) && handle.dimension() === world.dimension()
                          && (await result(done => handle.get(done))).chunkX === chunkX, "chunk wrapper identity")
                    check(await result(done => handle.pin("entity_ticking", done))
                          && !(await result(done => handle.pin("full", done)))
                          && await result(done => handle.release(done))
                          && !(await result(done => handle.release(done))), "chunk ticket lifecycle")

                    const start = block.x() + 1
                    const end = start + 1
                    const y = block.y() + 6
                    const z = block.z()
                    const originalBlocks = await result(done => world.blocks(end, y, z, start, y, z, done))
                    check(originalBlocks.length === 2 && originalBlocks[0].x === start, "region iteration order")
                    check(await result(done => world.fill(start, y, z, end, y, z, "minecraft:gold_block", {}, done)) === 2,
                          "region fill result")
                    const hit = await result(done => world.raycast({
                        from: [start + 0.5, y + 2, z + 0.5], to: [start + 0.5, y + 0.5, z + 0.5]
                    }, done))
                    check(hit?.block === world.block(start, y, z) && hit.face === "up", "native raycast or hit wrapper identity")
                    for (const saved of originalBlocks) {
                        await result(done => world.block(saved.x, saved.y, saved.z).set(saved.id, saved.properties, done))
                    }

                    const rules = await result(done => world.gameRules(done))
                    check(typeof rules.sendCommandFeedback === "boolean", "boolean game rule snapshot")
                    check(await result(done => world.setGameRule("sendCommandFeedback", !rules.sendCommandFeedback, done))
                          && (await result(done => world.gameRules(done))).sendCommandFeedback === !rules.sendCommandFeedback,
                          "native game rule update")
                    await result(done => world.setGameRule("sendCommandFeedback", rules.sendCommandFeedback, done))
                    const spawn = await result(done => world.spawn(done))
                    check(await result(done => world.setSpawn(spawn.x, spawn.y, spawn.z, spawn.angle, done)), "world spawn update")
                    const border = await result(done => world.border(done))
                    await result(done => world.setBorder(border.centerX + 0.5, border.centerZ, border.size, 0, done))
                    check((await result(done => world.border(done))).centerX === border.centerX + 0.5, "world border update")
                    await result(done => world.setBorder(border.centerX, border.centerZ, border.size, 0, done))
                    TestResults.stage("dimension transfer")
                    const before = await result(done => entities.spawn(world.dimension(), "minecraft:chicken",
                        block.x() + 0.5, block.y() + 2, block.z() + 0.5, done))
                    const original = entities.get(before.dimension, before.entity)
                    const moved = await result(done => original.teleportTo("minecraft:the_nether", 1.5, 64, 1.5, done))
                    check(moved !== null && moved.uuid() === original.uuid()
                        && moved === entities.get("minecraft:the_nether", original.uuid()), "cross-dimension entity handle")
                    for (let attempt = 0; attempt < 8; attempt++) {
                        const snapshot = await result(done => moved.get(done))
                        if (snapshot !== null) break
                        await result(done => Game.tasks().after(3, done))
                    }
                    const arrived = await result(done => moved.get(done))
                    check(await result(done => original.get(done)) === null && arrived?.dimension === "minecraft:the_nether",
                        "native dimension transfer was not visible in the destination")
                    await result(done => moved.discard(done))
                    verifyCommands()
                }
                function verifyWorldData() {
                    TestResults.stage("saved data")
                    worldData.set(dataKey("test"), { count: 7, nested: [true, null] }, checked(() => {
                        worldData.get(dataKey("test"), checked(saved => {
                            check(saved.count === 7 && saved.nested[1] === null, "world data")
                            verifyDataTransactions().catch(error => TestResults.failed(String(error.stack || error)))
                        }))
                    }))
                }
                async function verifyDataTransactions() {
                    TestResults.stage("transactions")
                    const result = invoke => new Promise((resolve, reject) => {
                        invoke((value, error) => error === null ? resolve(value) : reject(Error(error)))
                    })
                    check(await result(done => worldData.transaction({
                        expect: [{ key: dataKey("revision"), missing: true }],
                        set: {[dataKey("revision")]: 0, [dataKey("nullable")]: null,
                            [dataKey("shape")]: {x: 1, y: 2}}
                    }, done)), "could not initialize schema")
                    const initial = await result(done => worldData.readMany(
                        [dataKey("nullable"), dataKey("absent"), dataKey("revision")], done))
                    check(initial[0].exists && initial[0].value === null && !initial[1].exists
                        && initial[2].key === dataKey("revision") && initial[2].value === 0,
                        "readMany lost order or stored null")
                    const compareAndSet = value => result(done => worldData.transaction({
                        expect: [{key: dataKey("revision"), value: 0},
                            {key: dataKey("shape"), value: {y: 2, x: 1}},
                            {key: dataKey("nullable"), value: null}],
                        set: {[dataKey("revision")]: 1, [dataKey("winner")]: value},
                        remove: [dataKey("nullable")]
                    }, done))
                    const contenders = await Promise.all([compareAndSet("first"), compareAndSet("second")])
                    check(contenders.filter(Boolean).length === 1, "competing transactions both committed or failed")
                    const tooMany = Object.fromEntries(Array.from({length: 1025}, (_, index) =>
                        [dataKey("extra/" + index), index]))
                    let rejected = false
                    try {
                        await result(done => worldData.transaction({set: tooMany, remove: [dataKey("revision")]}, done))
                    } catch (error) {
                        rejected = String(error).includes("Too many saved keys")
                    }
                    check(rejected, "over-capacity transaction was not rejected")
                    const saved = await result(done => worldData.readMany([
                        dataKey("revision"), dataKey("winner"), dataKey("nullable"), dataKey("extra/0")
                    ], done))
                    check(saved[0].value === 1 && saved[1].value === (contenders[0] ? "first" : "second")
                        && !saved[2].exists && !saved[3].exists, "transaction applied an incomplete change")
                    await verifyPlayerData(result)
                    await verifyWorkspaceMount(result)
                    await verifyCharacter(result)
                    await verifyEnvironment()
                }
                async function verifyCharacter(result) {
                    TestResults.stage("physics character")
                    const physics = Game.physics()
                    if (!await result(done => physics.available(done))) return
                    const simulation = await result(done => physics.open(world.dimension(), {}, done))
                    await result(done => simulation.ground(0, done))
                    const actor = await result(done => simulation.character({x: 0, y: 2, z: 0}, done))
                    const landing = await result(done => actor.move(2, -3, 0, done))
                    check(landing.grounded && Math.abs(landing.position[1]) < .04 && Math.abs(landing.moved[0] - 2) < .04,
                        "Native character did not land and slide")
                    const jump = await result(done => actor.move(0, 1, 0, done))
                    check(!jump.grounded && jump.position[1] > .9, "Character was stuck on the ground")
                    await result(done => simulation.remove(done))
                    let retired = false
                    try { await result(done => actor.get(done)) }
                    catch (error) { retired = String(error).includes("Physics character is closed") }
                    check(retired, "Physics character survived closing its world")

                    const terrainBlock = blocks.at(world.dimension(), block.x() + 2, block.y(), block.z())
                    await result(done => terrainBlock.set("minecraft:stone", {}, done))
                    const terrain = await result(done => physics.open(world.dimension(), {terrain: true}, done))
                    const walker = await result(done => terrain.character({x: terrainBlock.x() + .5,
                        y: terrainBlock.y() + 2, z: terrainBlock.z() + .5}, done))
                    const onStone = await result(done => walker.move(0, -2, 0, done))
                    check(onStone.grounded && Math.abs(onStone.position[1] - terrainBlock.y() - 1) < .04,
                        "Physics character did not collide with loaded Minecraft terrain")
                    await result(done => terrain.remove(done))
                }
                async function verifyWorkspaceMount(result) {
                    TestResults.stage("workspace mount")
                    const resources = Game.resources()
                    const path = await result(done => resources.mountWorkspace(done))
                    check(path === await result(done => resources.mountWorkspace(done)), "Workspace mount changed identity")
                    workspace.writeText("export/value.txt", "first")
                    check(TestResults.readMount(path, "first"), "Host VFS did not read the mounted workspace")
                    workspace.transaction([{type: "write_text", path: "export/value.txt", text: "second"}])
                    check(TestResults.readMount(path, "second"), "Host VFS did not see the workspace edit")
                    check(await result(done => resources.unmountWorkspace(done)), "Workspace unmount did not succeed")
                    check(!TestResults.hasMount(path) && !await result(done => resources.unmountWorkspace(done)),
                        "Workspace mount survived explicit unmount")
                    check(path === await result(done => resources.mountWorkspace(done))
                        && TestResults.readMount(path, "second"), "Remount discarded the workspace")
                    TestResults.workspaceMount(path)
                }
                async function verifyPlayerData(result) {
                    TestResults.stage("offline player data")
                    const offline = worldData.player(offlinePlayer)
                    check(offline === worldData.player(offlinePlayer), "player data wrapper is not reused")
                    await result(done => offline.set("score", 19, done))
                    const first = {from: 0, to: 1, rename: {score: "stats/score"}}
                    let rejected = false
                    try {
                        await result(done => offline.migrate(3, [first], done))
                    } catch (error) {
                        rejected = String(error).includes("No saved data migration")
                    }
                    check(rejected && await result(done => offline.version(done)) === 0
                          && await result(done => offline.get("score", done)) === 19, "partial migration was committed")
                    const migration = await result(done => offline.migrate(3, [first, {
                        from: 1, to: 3, expect: [{key: "stats/score", value: 19}],
                        set: { "stats/active": true }
                    }], done))
                    check(migration.changed && migration.from === 0 && migration.version === 3, "migration result")
                    check(!(await result(done => offline.migrate(3, [], done))).changed, "same version migrated again")
                    check(await result(done => offline.get("score", done)) === null
                          && await result(done => offline.get("stats/score", done)) === 19
                          && await result(done => worldData.get("stats/score", done)) === null, "offline data isolation")
                    check(await result(done => offline.flush(done)), "could not flush player data")
                }
                function verifyEntity(snapshot) {
                    TestResults.stage("entity")
                    entities.spawn(snapshot.dimension, "minecraft:pig",
                        snapshot.x + 0.5, snapshot.y + 1, snapshot.z + 0.5, checked(spawned => {
                        check(spawned.id === "minecraft:pig", "spawn")
                        const actor = entities.get(spawned.dimension, spawned.entity)
                        actor.setName("scripted", checked(() => {
                            actor.hurt(2, player, checked(damaged => {
                                check(damaged, "vanilla damage")
                                entities.near(snapshot.dimension, "minecraft:pig", snapshot.x, snapshot.y, snapshot.z, 5, 8,
                                    checked(found => {
                                        check(found.some(entity => entity.entity === spawned.entity && entity.name === "scripted"
                                              && entity.health < entity.maxHealth), "entity query and damage")
                                        TestResults.target(spawned.entity)
                                        verifyWorldData()
                                    }))
                            }))
                        }))
                    }))
                }
                function verifyInventory(snapshot) {
                    items.type("minecraft:stick").give(player, 3, checked(count => {
                        check(count === 3, "item delivery")
                        slot.get(checked(stack => {
                            check(stack.id === "minecraft:stick" && stack.count === 3, "inventory read")
                            slot.setData({ owner: "script" }, checked(() => {
                                slot.setCount(2, checked(() => verifyEditedInventory(snapshot)))
                            }))
                        }))
                    }))
                }
                function verifyEditedInventory(snapshot) {
                    slot.getData(checked(data => {
                        check(data.owner === "script", "count edit preserved the item data")
                        items.inventory(player, checked(stacks => {
                            check(stacks[0].slot === 0 && stacks[0].count === 2, "inventory snapshot")
                            slot.set("minecraft:iron_pickaxe", 1, checked(() => {
                                slot.setDamage(7, checked(() => slot.get(checked(item => {
                                    check(item.damage === 7, "item durability")
                                    verifyEntity(snapshot)
                                }))))
                            }))
                        }))
                    }))
                }
                block.set("minecraft:lever", { powered: true }, checked(changed => {
                    check(changed, "block write")
                    block.get(checked(snapshot => {
                        check(snapshot.id === "minecraft:lever" && snapshot.properties.powered === "true", "block read")
                        block.getRedstone(checked(signal => {
                            check(signal === 15, "redstone level")
                            verifyInventory(snapshot)
                        }))
                    }))
                }))
                """.formatted(dimension, position.getX(), position.getY(), position.getZ(), player.getStringUUID(), offlinePlayer);

        helper.runAfterDelay(220, () -> {
            external.close();
            monitor.close();
            group.shutdown();
            helper.fail("Game API script did not finish during " + results.stage + ". Missing events: "
                    + results.missing + ". Script failure: " + results.failure);
        });

        try {
            JavetScriptEngine engine = LatticeJavet.ENGINE_TYPE.create(ScriptConsole.errorsToStderr());
            ScriptThread thread = group.createThread("game", engine);
            thread.recordCall(() -> {
                try {
                    ScriptGame game = runtime.attach("lattice:game-api-test", thread, engine);
                    engine.registerGlobal("Game", game);
                    engine.registerGlobal("TestResults", results);
                    ScriptValue value = engine.execute(script);
                    if (value != null) value.close();
                    game.activate();
                } catch (Exception error) {
                    results.failed(error.toString());
                }
            });
        } catch (Exception error) {
            external.close();
            monitor.close();
            group.shutdown();
            helper.fail("Could not start V8 game API test: " + error);
            return;
        }

        helper.startSequence().thenWaitUntil(() -> {
            runMockClient(helper, player, results);
            if (results.target != null && !results.eventsPosted) {
                results.eventsPosted = true;
                helper.assertTrue(!externalBus.post(new ExternalProbeEvent(player, 3)).isCanceled(),
                        "External event filter cancelled an unrelated event");
                helper.assertTrue(externalBus.post(new ExternalProbeEvent(player, 7)).isCanceled(),
                        "External event filter did not cancel the native event");
                Entity target = helper.getLevel().getEntity(UUID.fromString(results.target));
                helper.assertTrue(target != null, "Scripted pig is missing");
                helper.assertTrue(NeoForge.EVENT_BUS.post(new AttackEntityEvent(player, target)).isCanceled(),
                        "Script did not take over the attack");
                player.setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.STICK, 1));
                BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(position), Direction.UP, position, false);
                helper.assertTrue(NeoForge.EVENT_BUS.post(new PlayerInteractEvent.RightClickBlock(
                        player, InteractionHand.OFF_HAND, position, hit)).isCanceled(), "Script did not take over the off-hand use");
                helper.assertTrue(NeoForge.EVENT_BUS.post(new PlayerInteractEvent.LeftClickBlock(
                        player, position, Direction.UP, PlayerInteractEvent.LeftClickBlock.Action.START)).isCanceled(),
                        "Script did not take over the block attack");
                ItemEntity dropped = new ItemEntity(helper.getLevel(), position.getX(), position.getY(), position.getZ(),
                        new ItemStack(Items.STICK, 1));
                NeoForge.EVENT_BUS.post(new ItemEntityPickupEvent.Post(player, dropped, new ItemStack(Items.STICK, 3)));
                NeoForge.EVENT_BUS.post(new ItemTossEvent(dropped, player));
                IEventBus lifecycle = BusBuilder.builder().build();
                new ScriptGameEventBridge(Lattice.getBean(ScriptingSystem.class)).register(lifecycle);
                lifecycle.post(new LevelEvent.Load(helper.getLevel()));
                lifecycle.post(new LevelEvent.Save(helper.getLevel()));
                lifecycle.post(new LevelEvent.Unload(helper.getLevel()));
                lifecycle.post(new ChunkEvent.Load(helper.getLevel().getChunkAt(position), false));
                lifecycle.post(new ChunkEvent.Unload(helper.getLevel().getChunkAt(position)));
            }
            if (results.failure != null) {
                external.close();
                monitor.close();
                group.shutdown();
                helper.fail(results.failure);
            }
            helper.assertTrue(results.passed, "Waiting for script to exercise the API");
            helper.assertTrue(results.soundPacket && results.stopSoundPacket, "Waiting for sound play and stop packets");
            helper.assertTrue(results.broadcast && results.rpcResponse && results.rpcUnavailable, "Waiting for all network packets");
            helper.assertTrue(results.liveFormClosed, "Waiting for the server to close the submitted live form");
        }).thenExecute(() -> {
            external.close();
            monitor.close();
            helper.assertTrue(!externalBus.post(new ExternalProbeEvent(player, 7)).isCanceled(),
                    "Closed external event bridge remained registered");
            helper.assertTrue(helper.getLevel().getBlockState(position).is(Blocks.LEVER)
                            && helper.getLevel().getBlockState(position).getValue(LeverBlock.POWERED), "Script did not change the real block");
            server.overworld().getDataStorage().save();
            nether.setChunkForced(0, 0, false);
            group.shutdown();
            server.getPlayerList().remove(player);
        }).thenWaitUntil(() -> {
            checkSavedData(helper, server, "api-test/" + player.getStringUUID() + "/test", offlinePlayer);
            helper.assertTrue(results.workspaceMount != null && !results.hasMount(results.workspaceMount),
                    "Workspace mount survived script teardown");
        }).thenSucceed();
    }

    public static final class ExternalProbeEvent extends Event implements ICancellableEvent {
        private final ServerPlayer player;
        private final int signal;

        private ExternalProbeEvent(ServerPlayer player, int signal) {
            this.player = player;
            this.signal = signal;
        }
    }

    private static void runMockClient(GameTestHelper helper, ServerPlayer player, Results results) {
        EmbeddedChannel connection = (EmbeddedChannel) player.connection.getConnection().channel();
        connection.runPendingTasks();
        Object outgoing;
        while ((outgoing = connection.readOutbound()) != null) {
            if (outgoing instanceof ClientboundSoundPacket sound && sound.getSource() == SoundSource.VOICE) {
                helper.assertTrue(sound.getSound().value().getLocation().toString().equals("javet_content_test:bell")
                        && sound.getPitch() == 1.5F, "Incorrect positional sound packet");
                results.soundPacket = true;
            }
            if (outgoing instanceof ClientboundStopSoundPacket stop && stop.getSource() == SoundSource.VOICE) {
                helper.assertTrue(stop.getName().toString().equals("javet_content_test:bell"), "Incorrect stop sound packet");
                results.stopSoundPacket = true;
            }
            if (!(outgoing instanceof ClientboundCustomPayloadPacket packet)) continue;
            if (!packet.payload().type().id().getNamespace().equals(Lattice.MODID)) continue;
            CustomPacketPayload payload = roundTrip(packet.payload(), PacketFlow.CLIENTBOUND);
            if (payload instanceof ScriptGamePackets.Message message) {
                if (message.channel().equals("game-api-broadcast")) {
                    helper.assertTrue(message.encoded().contains("\"value\":42"), "Unexpected broadcast payload");
                    results.broadcast = true;
                    continue;
                }
                helper.assertTrue(message.channel().equals("game-api-test") && message.encoded().contains("\"hello\":4"),
                        "Unexpected script message: " + message);
                receive(player, new ScriptGamePackets.Message(message.packageName(), message.channel(), "{\"value\":{\"ready\":true}}"));
                receive(player, new ScriptGamePackets.Rpc(message.packageName(), "question_for_server", results.requestId,
                        ScriptGamePackets.RpcKind.REQUEST, "{\"value\":{\"count\":8}}"));
                receive(player, new ScriptGamePackets.Rpc(message.packageName(), "no_handler", results.unavailableId,
                        ScriptGamePackets.RpcKind.REQUEST, "{\"value\":null}"));
            } else if (payload instanceof ScriptGamePackets.Rpc rpc) {
                switch (rpc.kind()) {
                    case REQUEST -> {
                        helper.assertTrue(rpc.channel().equals("question_for_client") && rpc.body().contains("\"count\":11"),
                                "Unexpected clientbound RPC");
                        receive(player, new ScriptGamePackets.Rpc(rpc.packageName(), "wrong_channel", rpc.id(),
                                ScriptGamePackets.RpcKind.SUCCESS, "{\"value\":{\"answer\":0}}"));
                        receive(player, new ScriptGamePackets.Rpc(rpc.packageName(), rpc.channel(), rpc.id(),
                                ScriptGamePackets.RpcKind.SUCCESS, "{\"value\":{\"answer\":12}}"));
                    }
                    case SUCCESS -> {
                        helper.assertTrue(rpc.id().equals(results.requestId) && rpc.channel().equals("question_for_server")
                                && rpc.body().contains("\"answer\":9"), "Incorrect response to serverbound RPC");
                        results.rpcResponse = true;
                    }
                    case FAILURE -> {
                        helper.assertTrue(rpc.id().equals(results.unavailableId) && rpc.body().equals("No handler for script request"),
                                "Unknown RPC route was not rejected");
                        results.rpcUnavailable = true;
                    }
                }
            } else if (payload instanceof ScriptGamePackets.Form form && !form.definition().isEmpty()) {
                helper.assertTrue(form.definition().contains("Game API test"), "Unexpected form title");
                receive(player, new ScriptGamePackets.Reply(UUID.randomUUID(), true, "{}"));
                receive(player, new ScriptGamePackets.Reply(form.id(), false,
                        "{\"name\":\"Lattice\",\"alerts\":true,\"direction\":\"west\"}"));
            } else if (payload instanceof ScriptGamePackets.FormFrame form) {
                if (form.definition().isEmpty()) {
                    helper.assertTrue(form.revision() == 2, "Closed the wrong live form revision");
                    results.liveFormClosed = true;
                } else if (form.revision() == 1) {
                    helper.assertTrue(form.definition().contains("Live form revision one"), "Wrong initial live form");
                    receive(player, new ScriptGamePackets.FormInput(UUID.randomUUID(), 1,
                            ScriptGamePackets.FormInputKind.CANCEL, "", "{}"));
                    receive(player, new ScriptGamePackets.FormInput(form.id(), 1,
                            ScriptGamePackets.FormInputKind.ACTION, "disabled", "{\"name\":\"Lattice\"}"));
                    receive(player, new ScriptGamePackets.FormInput(form.id(), 1,
                            ScriptGamePackets.FormInputKind.CHANGE, "", "{\"name\":true}"));
                    receive(player, new ScriptGamePackets.FormInput(form.id(), 1,
                            ScriptGamePackets.FormInputKind.CHANGE, "", "{\"name\":\"Lattice\"}"));
                    receive(player, new ScriptGamePackets.FormInput(form.id(), 1,
                            ScriptGamePackets.FormInputKind.ACTION, "refresh", "{\"name\":\"Lattice\"}"));
                } else {
                    helper.assertTrue(form.revision() == 2 && form.definition().contains("Live form revision two"),
                            "Wrong updated form frame");
                    receive(player, new ScriptGamePackets.FormInput(form.id(), 1,
                            ScriptGamePackets.FormInputKind.SUBMIT, "", "{\"name\":\"Lattice\"}"));
                    receive(player, new ScriptGamePackets.FormInput(form.id(), 2,
                            ScriptGamePackets.FormInputKind.SUBMIT, "", "{\"confirmed\":true}"));
                }
            }
        }
    }

    private static void receive(ServerPlayer player, CustomPacketPayload payload) {
        NetworkRegistry.handleModdedPayload(player.connection,
                new ServerboundCustomPayloadPacket(roundTrip(payload, PacketFlow.SERVERBOUND)));
    }

    @SuppressWarnings("unchecked")
    private static CustomPacketPayload roundTrip(CustomPacketPayload payload, PacketFlow flow) {
        StreamCodec<FriendlyByteBuf, CustomPacketPayload> codec =
                (StreamCodec<FriendlyByteBuf, CustomPacketPayload>) NetworkRegistry.getCodec(payload.type().id(), ConnectionProtocol.PLAY, flow);
        FriendlyByteBuf buffer = new FriendlyByteBuf(Unpooled.buffer());
        try {
            codec.encode(buffer, payload);
            return codec.decode(buffer);
        } finally {
            buffer.release();
        }
    }

    private static void checkSavedData(GameTestHelper helper, MinecraftServer server, String key, UUID player) {
        Path directory = server.getWorldPath(LevelResource.ROOT).resolve("data");
        Path path = directory.resolve("lattice_script.dat");
        try {
            String value = NbtIo.readCompressed(path, NbtAccounter.unlimitedHeap())
                    .getCompound("data").getCompound("packages").getCompound("lattice:game-api-test").getString(key);
            helper.assertTrue(value.contains("\"count\":7") && value.contains("[true,null]"), "Incorrect script data in " + path);
            CompoundTag data = NbtIo.readCompressed(directory.resolve("lattice_script_player_" + player + ".dat"),
                    NbtAccounter.unlimitedHeap()).getCompound("data");
            helper.assertTrue(data.getCompound("versions").getInt("lattice:game-api-test") == 3
                            && data.getCompound("packages").getCompound("lattice:game-api-test").getString("stats/score").contains("19"),
                    "Offline player migration or flush did not survive a disk read");
        } catch (IOException error) {
            helper.fail("Waiting for the script world data file: " + error);
        }
    }

    public static final class Results {
        private final UUID requestId = UUID.randomUUID();
        private final UUID unavailableId = UUID.randomUUID();
        private volatile String failure;
        private volatile String stage = "setup";
        private volatile String missing = "all";
        private volatile boolean passed;
        private volatile String target;
        private volatile String workspaceMount;
        private boolean eventsPosted;
        private boolean soundPacket;
        private boolean stopSoundPacket;
        private boolean broadcast;
        private boolean rpcResponse;
        private boolean rpcUnavailable;
        private boolean liveFormClosed;

        @Api public void failed(String error) { failure = error; }
        @Api public void stage(String name) { stage = name; }
        @Api public void observed(String missing) { this.missing = missing; }
        @Api public void passed() { passed = true; }
        @Api public void target(String uuid) { target = uuid; }
        @Api public void workspaceMount(String path) { workspaceMount = path; }
        @Api public boolean hasMount(String path) {
            return Lattice.getBean(ResourceSystem.class).getUnifiedVfs().mounts().containsKey(VfsPath.of(path));
        }
        @Api public boolean readMount(String root, String expected) throws IOException {
            MountTableVfs vfs = Lattice.getBean(ResourceSystem.class).getUnifiedVfs();
            VfsPath path = VfsPath.of(root).resolve("export/value.txt");
            if (!expected.equals(vfs.readString(path))) return false;
            try {
                vfs.writeString(path, "unexpected write");
                return false;
            } catch (VfsReadOnlyException expectedFailure) {
                return true;
            }
        }
    }
}
