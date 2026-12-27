package ac.grim.grimac.platform.minestom.packet;

import ac.grim.grimac.minestom.GrimPlayer;
import ac.grim.grimac.minestom.PacketTransport;

import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.util.PacketEventsImplHelper;

import io.netty.buffer.ByteBuf;

import net.minestom.server.entity.Player;
import net.minestom.server.event.player.PlayerPacketOutEvent;
import net.minestom.server.network.packet.client.ClientPacket;
import net.minestom.server.network.packet.server.BufferedPacket;
import net.minestom.server.network.player.PlayerSocketConnection;

import java.util.List;

/** Checks raw packets supplied by an in-process protocol translator. */
final class TranslatedMinestomConnection extends MinestomConnection
        implements PacketTransport.Listener {
    private final PacketTransport transport;

    TranslatedMinestomConnection(
            MinestomPacketEvents api,
            PlayerSocketConnection connection,
            GrimPlayer player,
            PacketTransport transport) {
        super(api, connection, player);
        this.transport = transport;
    }

    void run(Runnable task) {
        transport.runOnEventLoop(
                () ->
                        inContext(
                                () -> {
                                    task.run();
                                    return null;
                                }));
    }

    private <T> T inContext(java.util.function.Supplier<T> action) {
        Thread thread = Thread.currentThread();
        ClassLoader previous = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(getClass().getClassLoader());
            return action.get();
        } finally {
            thread.setContextClassLoader(previous);
        }
    }

    @Override
    void login(Player player) {
        if (loggedIn) return;
        super.login(player);
        transport.installPacketListener(this);
    }

    void close() {
        transport.installPacketListener(null);
    }

    // Raw packets have already passed the checks before Minestom decoded/queued them.
    ClientPacket read(ClientPacket packet) {
        return packet;
    }

    void send(PlayerPacketOutEvent event) {}

    void buffered(BufferedPacket packet) {
        nativeConnection.sendPacket(packet);
    }

    void write(Object packet, boolean silent) {
        try {
            transport.sendRaw((ByteBuf) packet, silent);
        } catch (Exception error) {
            fail(error);
        }
    }

    void receive(Object packet, boolean silent) {
        try {
            transport.receiveRaw((ByteBuf) packet, silent);
        } catch (Exception error) {
            fail(error);
        }
    }

    @Override
    public void receive(ByteBuf packet, boolean beforeTranslation) {
        inContext(
                () -> {
                    handleReceive(packet, beforeTranslation);
                    return null;
                });
    }

    private void handleReceive(ByteBuf packet, boolean beforeTranslation) {
        user.setDecoderState(ConnectionState.valueOf(nativeConnection.getClientState().name()));
        try {
            if (beforeTranslation) {
                clientEncoding = true;
                try {
                    PacketEventsImplHelper.handleServerBoundPacket(
                            this, user, player, packet, false);
                } finally {
                    clientEncoding = false;
                }
            } else {
                PacketEventsImplHelper.handleServerBoundPacket(this, user, player, packet, true);
            }
        } catch (Exception error) {
            fail(error);
            packet.clear();
        }
    }

    @Override
    public Runnable send(ByteBuf packet) {
        return inContext(() -> handleSend(packet));
    }

    private Runnable handleSend(ByteBuf packet) {
        user.setEncoderState(ConnectionState.valueOf(nativeConnection.getServerState().name()));
        try {
            // The transport has no outgoing stage after translation, so client-versioned listeners
            // read the native packet too.
            List<Runnable> tasks = sendListeners(packet);
            if (!packet.isReadable()) return null;
            return () -> run(() -> tasks.forEach(Runnable::run));
        } catch (Exception error) {
            fail(error);
            packet.clear();
            return null;
        }
    }
}
