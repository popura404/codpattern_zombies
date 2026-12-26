package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketSendListener;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.RelativeMovement;
import net.minecraft.world.level.block.Blocks;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Server-only GameTest players. Never packaged with the mod. */
final class ZombiesTestPlayers {
    private ZombiesTestPlayers() {}

    @SuppressWarnings("unchecked")
    static void online(ServerPlayer player, boolean add) throws ReflectiveOperationException {
        var list = player.server.getPlayerList();
        for (var field : net.minecraft.server.players.PlayerList.class.getDeclaredFields()) {
            String type = field.getGenericType().getTypeName();
            if (!Map.class.isAssignableFrom(field.getType()) || !type.contains("UUID") || !type.contains("ServerPlayer"))
                continue;
            field.setAccessible(true);
            var players = (Map<UUID, ServerPlayer>) field.get(list);
            if (add) players.put(player.getUUID(), player);
            else players.remove(player.getUUID(), player);
            return;
        }
        throw new NoSuchFieldException("PlayerList UUID lookup");
    }

    static ServerPlayer player(GameTestHelper helper) {
        var level = helper.getLevel();
        var id = UUID.randomUUID();
        var player = new ServerPlayer(level.getServer(), level, new GameProfile(id, "z-" + id.toString().substring(0, 8)));
        connect(player);
        var spawn = helper.absolutePos(new BlockPos(1, 2, 1));
        level.setBlockAndUpdate(spawn.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(spawn, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(spawn.above(), Blocks.AIR.defaultBlockState());
        player.moveTo(spawn.getX() + .5, spawn.getY(), spawn.getZ() + .5, 0, 0);
        return player;
    }

    static void connect(ServerPlayer player) {
        player.connection = new ServerGamePacketListenerImpl(player.server, new Connection(PacketFlow.SERVERBOUND) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener callback) {}
            @Override public boolean isConnected() { return true; }
        }, player) {
            @Override public void send(Packet<?> packet) {}
            @Override public void send(Packet<?> packet, PacketSendListener callback) {}
            @Override public void teleport(double x, double y, double z, float yaw, float pitch) { player.moveTo(x,y,z,yaw,pitch); }
            @Override public void teleport(double x, double y, double z, float yaw, float pitch, Set<RelativeMovement> flags) {
                player.moveTo(x,y,z,yaw,pitch);
            }
        };
    }
}
