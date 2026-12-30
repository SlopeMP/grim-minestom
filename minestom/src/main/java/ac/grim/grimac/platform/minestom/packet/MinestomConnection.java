package ac.grim.grimac.platform.minestom.packet;

import ac.grim.grimac.minestom.GrimPlayer;

import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.event.UserLoginEvent;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.player.UserProfile;
import com.github.retrooper.packetevents.util.PacketEventsImplHelper;

import io.netty.buffer.ByteBuf;

import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerPacketOutEvent;
import net.minestom.server.network.packet.client.ClientPacket;
import net.minestom.server.network.packet.server.BufferedPacket;
import net.minestom.server.network.player.PlayerSocketConnection;

import java.util.ArrayList;
import java.util.List;

abstract class MinestomConnection {
    final PlayerSocketConnection nativeConnection;
    final GrimPlayer player;
    final User user;
    final MinestomPacketEvents api;
    volatile boolean loggedIn;
    // Set only while handling the client's untranslated incoming bytes.
    boolean clientEncoding;

    MinestomConnection(
            MinestomPacketEvents api, PlayerSocketConnection connection, GrimPlayer player) {
        this.api = api;
        this.nativeConnection = connection;
        this.player = player;
        this.user =
                new User(
                        this,
                        ConnectionState.CONFIGURATION,
                        ClientVersion.getById(connection.clientProtocol()),
                        new UserProfile(player.getUuid(), player.getUsername())) {
                    @Override
                    public ClientVersion getPacketVersion() {
                        // ViaProxy translates both directions outside this adapter.
                        return ClientVersion.getById(connection.getProtocolVersion());
                    }
                };
    }

    void login(Player player) {
        if (loggedIn) return;
        loggedIn = true;
        api.getEventManager().callEvent(new UserLoginEvent(user, player));
    }

    /** Runs client-versioned listeners, then server ones, when both see the same protocol. */
    final void receiveListeners(ByteBuf packet) throws Exception {
        ConnectionState state = user.getDecoderState();
        PacketEventsImplHelper.handleServerBoundPacket(
                this, user, player, packet, true, state, true);
        PacketEventsImplHelper.handleServerBoundPacket(
                this, user, player, packet, true, state, false);
    }

    /**
     * Runs server listeners, then client-versioned ones, like PacketEvents without ViaVersion.
     * The packet is unreadable afterwards if it was cancelled.
     *
     * @return the tasks to run once the packet is written
     */
    final List<Runnable> sendListeners(ByteBuf packet) throws Exception {
        ConnectionState state = user.getEncoderState();
        List<Runnable> tasks = new ArrayList<>();
        for (boolean clientListeners : new boolean[] {false, true}) {
            PacketSendEvent event =
                    PacketEventsImplHelper.handleClientBoundPacket(
                            this, user, player, packet, true, state, clientListeners);
            if (event != null && event.hasTasksAfterSend()) tasks.addAll(event.getTasksAfterSend());
        }
        return tasks;
    }

    abstract void run(Runnable task);

    abstract void close();

    abstract ClientPacket read(ClientPacket packet);

    abstract void send(PlayerPacketOutEvent event);

    abstract void buffered(BufferedPacket packet);

    abstract void write(Object packet, boolean silent);

    abstract void receive(Object packet, boolean silent);

    final void fail(Exception error) {
        api.getLogManager()
                .warn("Minestom packet transport failed; closing the affected connection", error);
        nativeConnection.disconnect();
    }
}
