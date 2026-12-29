package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.GatewayConfig;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.NetherFrames;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.DimensionType;
import org.slf4j.Logger;

/**
 * Turns Nether portals into gateways. A portal that is lit gets its other end at once: a free portal of the
 * same size where it leads, or else a new one, built in the background. Portals that were there before are
 * linked when a player comes near, if vanilla would take each to the other and they are the same size. While
 * a pair is linked, vanilla's own travel through its blocks is off ({@code NetherPortalBlockMixin}); all other
 * portals stay vanilla's. Server thread only.
 *
 * <p>Making the pair when the portal is lit, rather than on the first trip, follows Immersive Portals.
 */
public final class NetherPortals {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Portals this near a player are linked if they can be. */
    private static final int NEAR = 48;
    private static final int CHECK_TICKS = 20;
    /** How long until a portal that could not be linked is tried again. */
    private static final int RETRY_TICKS = 600;
    /** A portal whose other end takes longer than this stays vanilla's. */
    private static final int GIVE_UP_TICKS = 1200;
    private static final TicketType<ChunkPos> TICKET = TicketType.create(TransitionalGateways.MODID + ":portal",
            Comparator.comparingLong(ChunkPos::toLong), 100);

    private record Lit(ResourceKey<Level> dimension, BlockPos pos, boolean plain) {
    }

    private static final class Task {
        final GatewayFrame frame;
        final boolean lit;
        final ServerLevel source;
        final ServerLevel target;
        final BlockPos goal;
        PortalSearch search;
        /** The other end, while checking that it leads back here. */
        @Nullable
        GatewayFrame candidate;
        boolean building;
        int age;

        Task(MinecraftServer server, GatewayFrame frame, boolean lit) {
            this.frame = frame;
            this.lit = lit;
            this.source = server.getLevel(frame.dimension());
            this.target = server.getLevel(otherSide(frame.dimension()));
            this.goal = goal(source, target, frame);
            GatewayData data = GatewayData.get(server);
            this.search = new PortalSearch(target, goal, !lit, other -> linkable(data, frame, other));
        }
    }

    private static final List<Lit> justLit = new ArrayList<>();
    /** Portals in whose opening something has changed this tick. */
    private static final Set<GatewayFrame> touched = new LinkedHashSet<>();
    private static final Map<GatewayFrame, Task> tasks = new LinkedHashMap<>();
    private static final Map<GatewayFrame, Integer> retryAt = new HashMap<>();

    /** Counters for the self-test. */
    public static int built;
    public static int linked;

    private NetherPortals() {
    }

    static void reset() {
        justLit.clear();
        touched.clear();
        tasks.clear();
        retryAt.clear();
    }

    /** From the event before vanilla fills in the portal blocks. */
    static void onLit(ServerLevel level, BlockPos pos, boolean plain) {
        if (GatewayConfig.netherPortals() && travels(level.dimension())) {
            justLit.add(new Lit(level.dimension(), pos.immutable(), plain));
        }
    }

    /** Next tick, puts portal blocks where the opening is empty, or takes the rest away if the portal is broken. */
    static void fill(GatewayFrame frame) {
        touched.add(frame);
    }

    private static void fillNow(MinecraftServer server, GatewayData data) {
        List<GatewayFrame> frames = List.copyOf(touched);
        touched.clear();
        for (GatewayFrame frame : frames) {
            ServerLevel level = server.getLevel(frame.dimension());
            if (level == null || !loaded(level, frame)) {
                continue;
            }
            GatewayData.Gateway gateway = data.at(frame.dimension(), frame.min());
            boolean linked = gateway != null && gateway.frame().equals(frame);
            if (!linked && NetherFrames.intact(level, frame)) {
                continue; // lit again, or the partner of the one that broke
            }
            for (BlockPos pos : frame.interior()) {
                BlockState state = level.getBlockState(pos);
                if (linked && state.isAir()) {
                    level.setBlock(pos, NetherFrames.portal(frame), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                } else if (!linked && state.is(Blocks.NETHER_PORTAL)) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            }
        }
    }

    /** Whether vanilla must leave whoever stands in this portal block alone. */
    public static boolean handles(ServerLevel level, BlockPos pos) {
        GatewayData.Gateway gateway = GatewayData.get(level.getServer()).at(level.dimension(), pos);
        if (gateway != null) {
            return gateway.frame().nether();
        }
        for (Task task : tasks.values()) {
            if (task.lit && task.frame.dimension() == level.dimension() && task.frame.contains(pos)) {
                return true; // its other end is on the way; vanilla would build a second one
            }
        }
        return false;
    }

    static void tick(MinecraftServer server) {
        GatewayData data = GatewayData.get(server);
        fillNow(server, data);
        if (!GatewayConfig.netherPortals()) {
            reset();
            if (server.getTickCount() % CHECK_TICKS == 0) {
                nether(data).forEach(data::remove);
            }
            return;
        }
        for (Lit lit : justLit) {
            ServerLevel level = server.getLevel(lit.dimension());
            GatewayFrame frame = level == null ? null : NetherFrames.detect(level, lit.pos()).orElse(null);
            if (frame == null) {
                continue;
            }
            if (lit.plain()) {
                data.keepPlain(frame);
            } else if (data.at(frame.dimension(), frame.min()) == null) {
                tasks.put(frame, new Task(server, frame, true)); // in place of a search from before
            }
        }
        justLit.clear();
        if (server.getTickCount() % CHECK_TICKS == 0) {
            for (GatewayData.Gateway gateway : nether(data)) {
                ServerLevel level = server.getLevel(gateway.frame().dimension());
                if (level != null && loaded(level, gateway.frame()) && !intact(level, gateway.frame())) {
                    data.remove(gateway); // changed where nobody was near enough for block updates
                }
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                discover(server, data, player);
            }
        }
        for (Iterator<Task> it = tasks.values().iterator(); it.hasNext(); ) {
            Task task = it.next();
            if (advance(data, task)) {
                it.remove();
            }
        }
    }

    /** Portals near the player that are not linked yet. */
    private static void discover(MinecraftServer server, GatewayData data, ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (!travels(level.dimension())) {
            return;
        }
        List<BlockPos> blocks = level.getPoiManager().getInSquare(type -> type.is(PoiTypes.NETHER_PORTAL),
                player.blockPosition(), NEAR, PoiManager.Occupancy.ANY).map(record -> record.getPos()).toList();
        List<GatewayFrame> seen = new ArrayList<>();
        for (BlockPos pos : blocks) {
            if (data.at(level.dimension(), pos) != null || seen.stream().anyMatch(frame -> frame.contains(pos))
                    || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
                continue;
            }
            GatewayFrame frame = NetherFrames.detect(level, pos).orElse(null);
            if (frame == null) {
                continue;
            }
            seen.add(frame);
            if (!data.isPlain(frame) && !tasks.containsKey(frame) && server.getTickCount() >= retryAt.getOrDefault(frame, 0)) {
                tasks.put(frame, new Task(server, frame, false));
            }
        }
    }

    /** @return true when finished, one way or the other */
    private static boolean advance(GatewayData data, Task task) {
        task.age++;
        if (data.at(task.frame.dimension(), task.frame.min()) != null) {
            return true; // linked from the other end meanwhile
        }
        if (loaded(task.source, task.frame) && !intact(task.source, task.frame)) {
            return true;
        }
        if (task.age > GIVE_UP_TICKS) {
            LOGGER.warn("No other end for the portal at {} in {} after {} ticks; it stays a normal one",
                    task.frame.min(), task.frame.dimension().location(), task.age);
            return failed(task);
        }
        if (task.building) {
            if (!load(task.target, task.goal, PortalBuilder.chunkRadius(task.frame))) {
                return false;
            }
            GatewayFrame other = PortalBuilder.build(task.target, task.goal, task.frame);
            if (other == null) {
                return failed(task);
            }
            built++;
            return link(data, task, other);
        }
        if (!task.search.tick()) {
            return false;
        }
        GatewayFrame found = task.search.found();
        if (task.candidate != null) { // that was the way back
            return found == null ? failed(task) : link(data, task, task.candidate);
        }
        if (task.lit) {
            if (found != null) {
                return link(data, task, found);
            }
            task.building = true;
            return false;
        }
        if (found == null) {
            return failed(task);
        }
        task.candidate = found;
        task.search = new PortalSearch(task.source, goal(task.target, task.source, found), true, task.frame::equals);
        return false;
    }

    private static boolean link(GatewayData data, Task task, GatewayFrame other) {
        if (!linkable(data, task.frame, other) || !intact(task.target, other)) {
            return failed(task);
        }
        data.link(task.frame, other);
        linked++;
        LOGGER.info("Linked the portal at {} in {} with the one at {} in {}", task.frame.min().toShortString(),
                task.frame.dimension().location(), other.min().toShortString(), other.dimension().location());
        return true;
    }

    private static boolean failed(Task task) {
        retryAt.values().removeIf(at -> at < task.source.getServer().getTickCount());
        retryAt.put(task.frame, task.source.getServer().getTickCount() + RETRY_TICKS);
        return true;
    }

    private static boolean linkable(GatewayData data, GatewayFrame frame, GatewayFrame other) {
        return frame.sameSize(other) && data.at(other.dimension(), other.min()) == null && !data.isPlain(other);
    }

    private static List<GatewayData.Gateway> nether(GatewayData data) {
        return data.all().stream().filter(gateway -> gateway.frame().nether()).toList();
    }

    private static boolean intact(ServerLevel level, GatewayFrame frame) {
        return NetherFrames.intact(level, frame);
    }

    private static boolean loaded(ServerLevel level, GatewayFrame frame) {
        BlockPos end = frame.axis() == net.minecraft.core.Direction.Axis.X
                ? frame.min().offset(frame.width(), 0, 0) : frame.min().offset(0, 0, frame.width());
        BlockPos start = frame.axis() == net.minecraft.core.Direction.Axis.X ? frame.min().west() : frame.min().north();
        for (int x = start.getX() >> 4; x <= end.getX() >> 4; x++) {
            for (int z = start.getZ() >> 4; z <= end.getZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Asks for the chunks around a place, without waiting. @return whether they are all there */
    static boolean load(ServerLevel level, BlockPos pos, int radius) {
        ChunkPos center = new ChunkPos(pos);
        level.getChunkSource().addRegionTicket(TICKET, center, radius, center);
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (level.getChunkSource().getChunkNow(center.x + dx, center.z + dz) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean travels(ResourceKey<Level> dimension) {
        return dimension == Level.OVERWORLD || dimension == Level.NETHER;
    }

    private static ResourceKey<Level> otherSide(ResourceKey<Level> dimension) {
        return dimension == Level.NETHER ? Level.OVERWORLD : Level.NETHER;
    }

    /** Where vanilla would look for the other end. */
    private static BlockPos goal(ServerLevel from, ServerLevel to, GatewayFrame frame) {
        double scale = DimensionType.getTeleportationScale(from.dimensionType(), to.dimensionType());
        return to.getWorldBorder().clampToBounds(frame.center().x * scale, frame.min().getY(), frame.center().z * scale);
    }
}
