package ac.grim.grimac.platform.minestom.packet;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import ac.grim.grimac.minestom.GrimPlayer;
import ac.grim.grimac.minestom.PacketTransport;

import com.github.retrooper.packetevents.PacketEvents;
import com.github.retrooper.packetevents.event.PacketListenerAbstract;
import com.github.retrooper.packetevents.event.PacketReceiveEvent;
import com.github.retrooper.packetevents.event.PacketSendEvent;
import com.github.retrooper.packetevents.manager.server.ServerVersion;
import com.github.retrooper.packetevents.netty.buffer.ByteBufHelper;
import com.github.retrooper.packetevents.protocol.ConnectionState;
import com.github.retrooper.packetevents.protocol.PacketSide;
import com.github.retrooper.packetevents.protocol.entity.type.EntityTypes;
import com.github.retrooper.packetevents.protocol.item.type.ItemTypes;
import com.github.retrooper.packetevents.protocol.packettype.PacketType;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.player.User;
import com.github.retrooper.packetevents.protocol.world.dimension.DimensionTypes;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.wrapper.play.client.WrapperPlayClientTeleportConfirm;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerEntityPositionSync;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;

import net.minestom.server.MinecraftServer;
import net.minestom.server.coordinate.Pos;
import net.minestom.server.entity.EntityType;
import net.minestom.server.entity.GameMode;
import net.minestom.server.event.player.PlayerPacketOutEvent;
import net.minestom.server.instance.block.Block;
import net.minestom.server.item.Material;
import net.minestom.server.network.packet.PacketParser;
import net.minestom.server.network.packet.PacketVanilla;
import net.minestom.server.network.packet.client.play.ClientConfigurationAckPacket;
import net.minestom.server.network.packet.client.play.ClientPunchPacket;
import net.minestom.server.network.packet.client.play.ClientTeleportConfirmPacket;
import net.minestom.server.network.packet.server.BufferedPacket;
import net.minestom.server.network.packet.server.SendablePacket;
import net.minestom.server.network.packet.server.ServerPacket;
import net.minestom.server.network.packet.server.configuration.FinishConfigurationPacket;
import net.minestom.server.network.packet.server.play.EntityPositionSyncPacket;
import net.minestom.server.network.packet.server.play.JoinGamePacket;
import net.minestom.server.network.packet.server.play.data.PlayerSpawnInfo;
import net.minestom.server.network.packet.server.play.data.PositionPath;
import net.minestom.server.network.player.PlayerSocketConnection;
import net.minestom.server.registry.Registries;
import net.minestom.server.world.DimensionType;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Checks that PacketEvents reads the packets and blocks of the Minestom release we build against. */
class MinestomProtocolTest {
    private static MinestomPacketEvents api;
    private final List<String> calls = new ArrayList<>();
    private PlayerSocketConnection socket;
    private GrimPlayer player;
    private NativeMinestomConnection connection;

    @BeforeAll
    static void load() {
        MinecraftServer.init();
        api = new MinestomPacketEvents();
        PacketEvents.setAPI(api);
        api.load();
    }

    @BeforeEach
    void connect() {
        socket = mock(PlayerSocketConnection.class);
        when(socket.getProtocolVersion()).thenReturn(MinecraftServer.PROTOCOL_VERSION);
        when(socket.clientProtocol()).thenReturn(MinecraftServer.PROTOCOL_VERSION);
        when(socket.getServerState())
                .thenReturn(net.minestom.server.network.ConnectionState.PLAY);
        player = mock(GrimPlayer.class);
        when(player.getUuid()).thenReturn(UUID.randomUUID());
        when(player.getUsername()).thenReturn("Dev_1");
        connection = new NativeMinestomConnection(api, socket, player);
        connection.user.setConnectionState(ConnectionState.PLAY);
    }

    @Test
    void recognizesTheProtocol() {
        assertEquals(ServerVersion.V_26_4_1, api.getServerManager().getVersion());
        assertEquals(ClientVersion.V_26_4_1, connection.user.getClientVersion());
    }

    @Test
    void translatedPlayersKeepNativePacketDecodingAndLegacySimulation() {
        when(socket.clientProtocol()).thenReturn(47);
        var local = new NativeMinestomConnection(api, socket, player);
        assertEquals(47, local.user.getClientVersion().getProtocolVersion());
        assertEquals(MinecraftServer.PROTOCOL_VERSION, local.user.getPacketVersion().getProtocolVersion());
    }

    @Test
    void packetIdsMatch() {
        for (var state : ConnectionState.values()) {
            check(PacketSide.CLIENT, state, PacketVanilla.CLIENT_PACKET_PARSER);
            check(PacketSide.SERVER, state, PacketVanilla.SERVER_PACKET_PARSER);
        }
    }

    private static void check(PacketSide side, ConnectionState state, PacketParser<?> parser) {
        String name = state == ConnectionState.HANDSHAKING ? "HANDSHAKE" : state.name();
        var registry =
                parser.stateRegistry(net.minestom.server.network.ConnectionState.valueOf(name));
        int size = 0;
        for (var info : registry) {
            size++;
            var type = PacketType.getById(side, state, ClientVersion.V_26_4_1, info.id());
            assertNotNull(type, info.packetClass().getSimpleName());
        }
        assertNull(PacketType.getById(side, state, ClientVersion.V_26_4_1, size));
    }

    @Test
    void blockStatesMatch() {
        int states = 0;
        for (Block block : Block.values()) {
            for (Block state : block.possibleStates()) {
                var wrapped =
                        WrappedBlockState.getByGlobalId(ClientVersion.V_26_4_1, state.stateId());
                assertEquals(state.stateId(), wrapped.getGlobalId());
                assertEquals(
                        block.key().value(), wrapped.getType().getName().toLowerCase(), "" + state);
                states++;
            }
        }
        assertTrue(states > 20_000);
    }

    @Test
    void itemAndEntityIdsMatch() {
        for (Material item : Material.values())
            assertEquals(
                    item.key().asString(),
                    ItemTypes.getById(ClientVersion.V_26_4_1, item.id()).getName().toString());
        for (EntityType entity : EntityType.values())
            assertEquals(
                    entity.key().asString(),
                    EntityTypes.getById(ClientVersion.V_26_4_1, entity.id()).getName().toString());
    }

    @Test
    void readsRegistriesAndJoinGame() {
        when(socket.getServerState())
                .thenReturn(net.minestom.server.network.ConnectionState.CONFIGURATION);
        for (var packet : Registries.registryDataPackets(MinecraftServer.getRegistries(), false))
            send(
                    SendablePacket.extractServerPacket(
                            net.minestom.server.network.ConnectionState.CONFIGURATION, packet));
        send(new FinishConfigurationPacket());
        assertEquals(ConnectionState.PLAY, connection.user.getEncoderState());

        when(socket.getServerState())
                .thenReturn(net.minestom.server.network.ConnectionState.PLAY);
        var dimensions = MinecraftServer.getDimensionTypeRegistry();
        var spawn =
                new PlayerSpawnInfo(
                        dimensions.getId(DimensionType.THE_NETHER),
                        "minecraft:the_nether",
                        GameMode.SURVIVAL,
                        null,
                        false,
                        null,
                        0,
                        63);
        send(
                new JoinGamePacket(
                        42, false, List.of(), 1, 8, 8, false, true, false, spawn, true, false));
        assertEquals(42, connection.user.getEntityId());
        assertEquals(
                "minecraft:the_nether", connection.user.getDimensionType().getName().toString());
    }

    @Test
    void readsChunks() {
        var instance = MinecraftServer.getInstanceManager().createInstanceContainer();
        instance.loadChunk(0, 0).join();
        instance.setBlock(1, 2, 3, Block.OAK_STAIRS);
        var user = connection.user;
        user.setDimensionType(DimensionTypes.OVERWORLD);
        int[] id = new int[1];
        api.getEventManager()
                .registerListener(
                        new PacketListenerAbstract() {
                            @Override
                            public void onPacketSend(PacketSendEvent event) {
                                if (event.getPacketType() != PacketType.Play.Server.CHUNK_DATA) return;
                                var column = new WrapperPlayServerChunkData(event).getColumn();
                                id[0] = column.getChunks()[4].getBlockId(1, 2, 3);
                            }
                        });
        send(
                SendablePacket.extractServerPacket(
                        net.minestom.server.network.ConnectionState.PLAY,
                        instance.getChunk(0, 0).getFullDataPacket()));
        assertEquals(Block.OAK_STAIRS.stateId(), id[0]);
    }

    private void send(ServerPacket packet) {
        connection.send(new PlayerPacketOutEvent(player, packet));
        verify(socket, never()).disconnect();
    }

    @Test
    void routesPunchToBothListenerGroupsClientFirst() {
        listen(true);
        listen(false);
        var punch = new ClientPunchPacket();
        assertSame(punch, connection.read(punch));
        assertEquals(List.of("client PUNCH", "server PUNCH"), calls);
    }

    @Test
    void readsTeleportConfirmPosition() {
        double[] x = new double[1];
        api.getEventManager()
                .registerListener(
                        new PacketListenerAbstract() {
                            @Override
                            public void onPacketReceive(PacketReceiveEvent event) {
                                if (event.getPacketType() == PacketType.Play.Client.TELEPORT_CONFIRM)
                                    x[0] = new WrapperPlayClientTeleportConfirm(event).getX();
                            }
                        });
        var packet = new ClientTeleportConfirmPacket(7, new Pos(1.5, 64, -3, 90, 10));
        assertSame(packet, connection.read(packet));
        assertEquals(1.5, x[0]);
    }

    @Test
    void followsReconfiguration() {
        connection.read(new ClientConfigurationAckPacket());
        assertEquals(ConnectionState.CONFIGURATION, connection.user.getDecoderState());
        assertEquals(ConnectionState.CONFIGURATION, connection.user.getClientDecoderState());
    }

    @Test
    void routesSendsToBothListenerGroupsServerFirst() {
        listen(true);
        listen(false);
        float[] head = new float[1];
        api.getEventManager()
                .registerListener(
                        new PacketListenerAbstract() {
                            @Override
                            public void onPacketSend(PacketSendEvent event) {
                                if (event.getPacketType()
                                        != PacketType.Play.Server.ENTITY_POSITION_SYNC) return;
                                head[0] = new WrapperPlayServerEntityPositionSync(event).getYHeadRot();
                                event.getTasksAfterSend().add(() -> calls.add("sent"));
                            }
                        });
        var packet =
                new EntityPositionSyncPacket(
                        3, new PositionPath.Linear(new Pos(1, 2, 3)), 10, 20, 30, true);
        connection.send(new PlayerPacketOutEvent(player, packet));
        assertEquals(
                List.of("server ENTITY_POSITION_SYNC", "client ENTITY_POSITION_SYNC", "sent"),
                calls);
        assertEquals(30, head[0]);
        verify(socket).sendPacket(any(BufferedPacket.class));
        verify(socket, never()).disconnect();
    }

    @Test
    void translatedClientsReachClientListenersInTheirOwnProtocol() {
        socket = mock(PlayerSocketConnection.class, withSettings().extraInterfaces(PacketTransport.class));
        when(socket.getProtocolVersion()).thenReturn(ClientVersion.V_1_21_4.getProtocolVersion());
        when(socket.clientProtocol()).thenReturn(ClientVersion.V_1_21_4.getProtocolVersion());
        when(socket.getClientState())
                .thenReturn(net.minestom.server.network.ConnectionState.PLAY);
        when(socket.getServerState())
                .thenReturn(net.minestom.server.network.ConnectionState.PLAY);
        var translated =
                new TranslatedMinestomConnection(api, socket, player, (PacketTransport) socket);
        listen(true, translated.user);
        listen(false, translated.user);

        int swing = PacketType.Play.Client.ANIMATION.getId(ClientVersion.V_1_21_4);
        translated.receive(packet(swing, 0), true);
        translated.receive(packet(PacketType.Play.Client.PUNCH.getId(ClientVersion.V_26_4_1)), false);
        assertNotNull(
                translated.send(packet(PacketType.Play.Server.BUNDLE.getId(ClientVersion.V_26_4_1))));
        assertEquals(
                List.of("client ANIMATION", "server PUNCH", "server BUNDLE", "client BUNDLE"),
                calls);
        verify(socket, never()).disconnect();
    }

    private static ByteBuf packet(int... varInts) {
        ByteBuf buffer = Unpooled.buffer();
        for (int value : varInts) ByteBufHelper.writeVarInt(buffer, value);
        return buffer;
    }

    private void listen(boolean clientVersion) {
        listen(clientVersion, connection.user);
    }

    private void listen(boolean clientVersion, User user) {
        String group = clientVersion ? "client " : "server ";
        api.getEventManager()
                .registerListener(
                        new PacketListenerAbstract() {
                            @Override
                            public boolean isPreVia() {
                                return clientVersion;
                            }

                            @Override
                            public void onPacketReceive(PacketReceiveEvent event) {
                                if (event.getUser() == user)
                                    calls.add(group + event.getPacketType());
                            }

                            @Override
                            public void onPacketSend(PacketSendEvent event) {
                                if (event.getUser() == user)
                                    calls.add(group + event.getPacketType());
                            }
                        });
    }
}
