package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.NetherFrames;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;

/** Server-side driver: gateway sync, streaming, travel and breaking. */
@EventBusSubscriber(modid = TransitionalGateways.MODID)
public final class GatewayServerEvents {
    /** Gateways farther than this are not sent to the client at all. */
    private static final double SYNC_DISTANCE = 128.0;
    private static final Map<UUID, List<GatewayPayloads.GatewayInfo>> lastSync = new HashMap<>();

    private record Use(ServerLevel level, BlockPos pos, boolean sneaking, int tick) {
    }

    @Nullable
    private static Use lastUse;

    private GatewayServerEvents() {
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server.getTickCount() % 10 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                sync(player);
            }
        }
        NetherPortals.tick(server);
        EndPortals.tick(server);
        for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
            GatewayTravel.tick(player);
        }
        EntityTravel.tick(server);
        ViewStreamer.tick(server);
    }


    @SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        ViewStreamer.onServerStopped();
        lastUse = null;
        EntityTravel.reset();
        NetherPortals.reset();
        EndPortals.reset();
    }

    @SubscribeEvent
    public static void onEntityTick(net.neoforged.neoforge.event.tick.EntityTickEvent.Pre event) {
        if (event.getEntity() instanceof net.minecraft.world.entity.projectile.Projectile projectile
                && EntityTravel.beforeTick(projectile)) {
            event.setCanceled(true);
        }
    }

    /** Sneaking while lighting a portal keeps it a normal one; the fire itself does not know who lit it. */
    @SubscribeEvent
    public static void onUse(PlayerInteractEvent.RightClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            lastUse = new Use(player.serverLevel(), event.getPos(), player.isShiftKeyDown(), player.getServer().getTickCount());
        }
    }

    /** Nobody can aim at a linked portal's blocks, but tools that break several at once reach them. */
    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel() instanceof ServerLevel level && event.getState().is(Blocks.NETHER_PORTAL) && NetherPortals.handles(level, event.getPos())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onPortalLit(BlockEvent.PortalSpawnEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            Use use = lastUse;
            boolean plain = use != null && use.sneaking() && use.level() == level && use.pos().closerThan(event.getPos(), 2.0)
                    && use.tick() == level.getServer().getTickCount();
            NetherPortals.onLit(level, event.getPos(), plain);
        }
    }

    @SubscribeEvent
    public static void onChunkSent(net.neoforged.neoforge.event.level.ChunkWatchEvent.Sent event) {
        HeldChunks.onSent(event.getPlayer(), event.getPos());
    }

    @SubscribeEvent
    public static void onChunkDropped(net.neoforged.neoforge.event.level.ChunkWatchEvent.UnWatch event) {
        HeldChunks.onDropped(event.getPlayer(), event.getPos());
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ViewStreamer.onLogout(player);
            GatewayTravel.forget(player);
            lastSync.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            sync(player); // right away, so the client opens the gateway it just came through
        }
    }

    /** What a client is told of a gateway; null while it leads nowhere. */
    @javax.annotation.Nullable
    private static GatewayPayloads.GatewayInfo info(MinecraftServer server, GatewayData data, GatewayData.Gateway gateway) {
        GatewayData.Gateway partner = data.partnerOf(gateway);
        ServerLevel target = partner == null ? null : server.getLevel(partner.frame().dimension());
        return target == null ? null : target.dimensionTypeRegistration().unwrapKey().map(type -> new GatewayPayloads.GatewayInfo(
                gateway.id(), gateway.frame(), partner.frame(), type, BiomeManager.obfuscateSeed(target.getSeed()), target.isFlat())).orElse(null);
    }

    /** Right before the player is taken to {@code exit}: the way back, if there is one. */
    static void leaving(ServerPlayer player, GatewayData.Gateway exit) {
        GatewayPayloads.GatewayInfo back = info(player.getServer(), GatewayData.get(player.getServer()), exit);
        if (back != null && exit.frame().isEntrance()) {
            PacketDistributor.sendToPlayer(player, new GatewayPayloads.Leaving(back));
        }
    }

    /** Sends the gateways near the player when that set changed. */
    public static void sync(ServerPlayer player) {
        MinecraftServer server = player.getServer();
        GatewayData data = GatewayData.get(server);
        List<GatewayPayloads.GatewayInfo> list = new ArrayList<>();
        for (GatewayData.Gateway gateway : data.in(player.level().dimension())) {
            GatewayPayloads.GatewayInfo info = gateway.frame().center().distanceTo(player.position()) > SYNC_DISTANCE ? null
                    : info(server, data, gateway);
            if (info != null) {
                list.add(info);
            }
        }
        if (!list.equals(lastSync.get(player.getUUID()))) {
            lastSync.put(player.getUUID(), list);
            PacketDistributor.sendToPlayer(player, new GatewayPayloads.Sync(list));
        }
    }

    /**
     * From {@code ServerLevelMixin}, for every block change in a ticking chunk: forwards it to views
     * of this dimension, and breaks a gateway whose frame lost a block or whose opening got filled.
     */
    public static void onBlockChanged(ServerLevel level, BlockPos pos, BlockState oldState, BlockState newState) {
        ViewStreamer.onBlockChanged(level, pos);
        GatewayData data = GatewayData.get(level.getServer());
        if (newState.is(Blocks.END_PORTAL)) {
            Use use = lastUse; // the last eye, put in while sneaking, keeps the portal a normal one
            EndPortals.onPlaced(level, pos, use != null && use.sneaking() && use.level() == level
                    && use.pos().closerThan(pos, 8.0) && use.tick() == level.getServer().getTickCount());
        } else if (!newState.is(Blocks.NETHER_PORTAL)) {
            data.portalGone(level.dimension(), pos);
        }
        GatewayData.Gateway gateway = data.at(level.dimension(), pos);
        if (gateway == null) {
            return;
        }
        if (gateway.frame().kind() == GatewayFrame.Kind.END) {
            if (!newState.is(Blocks.END_PORTAL)) {
                data.remove(gateway);
            }
            return;
        }
        if (gateway.frame().nether()) {
            boolean inPortal = gateway.frame().contains(pos);
            if (inPortal && newState.isAir() && NetherFrames.fits(oldState)) {
                NetherPortals.fill(gateway.frame()); // what was put in is gone
                return;
            }
            boolean portalBroken = inPortal ? !newState.is(Blocks.NETHER_PORTAL) && !NetherFrames.fits(newState)
                    : !gateway.frame().isCorner(pos) && !newState.isPortalFrame(level, pos);
            if (portalBroken) {
                data.remove(gateway); // the partner stays lit, and is found again if this one is lit again
                NetherPortals.fill(gateway.frame());
            }
            return;
        }
        boolean inOpening = gateway.frame().interior().contains(pos);
        boolean broken = inOpening ? !newState.isAir() && !NetherFrames.fits(newState) : !newState.is(GatewayBlocks.GATEWAY_FRAME.get());
        if (broken) {
            data.remove(gateway);
            level.getServer().getPlayerList().getPlayers().forEach(p -> {
                if (p.level() == level && p.blockPosition().closerThan(pos, 16)) {
                    p.displayClientMessage(Component.translatable("message.transitional_gateways.broken"), true);
                }
            });
        }
    }
}
