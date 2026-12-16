package test.lattice.slp.javet.gameTest;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

import java.util.UUID;

final class ScriptTestPlayer {
    private ScriptTestPlayer() {}

    static ServerPlayer join(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        GameProfile profile = new GameProfile(UUID.randomUUID(), "test-mock-player");
        ClientInformation information = ClientInformation.createDefault();
        CommonListenerCookie cookie = new CommonListenerCookie(profile, 0, information, false, ConnectionType.NEOFORGE);
        ServerPlayer player = new ServerPlayer(level.getServer(), level, profile, information) {
            @Override public boolean isSpectator() { return false; }
            @Override public boolean isCreative() { return true; }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        // Other installed mods can send mandatory packets during PlayerLoggedInEvent.
        NetworkRegistry.configureMockConnection(connection);
        level.getServer().getPlayerList().placeNewPlayer(connection, player, cookie);
        return player;
    }
}
