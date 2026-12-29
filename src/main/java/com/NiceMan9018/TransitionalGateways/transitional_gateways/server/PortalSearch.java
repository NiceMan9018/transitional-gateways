package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.NetherFrames;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

/**
 * Looks for lit portals around the place another one leads to, nearest first as vanilla does (same radius,
 * same index of portal blocks), but a few chunks a tick, and loading only chunks that have a portal.
 */
final class PortalSearch {
    private static final int CHUNKS_PER_TICK = 16;
    /** Portals looked at before giving up. */
    private static final int MAX_PORTALS = 8;

    private final ServerLevel level;
    private final BlockPos goal;
    private final int radius;
    private final Predicate<GatewayFrame> wanted;
    private final boolean nearestOnly;
    private final ArrayDeque<ChunkPos> chunks = new ArrayDeque<>();
    private final List<BlockPos> blocks = new ArrayList<>();
    private final List<GatewayFrame> seen = new ArrayList<>();
    private boolean sorted;
    private int next;
    @Nullable
    private GatewayFrame found;

    /** @param nearestOnly whether to stop at the nearest portal even if it is not {@code wanted} */
    PortalSearch(ServerLevel level, BlockPos goal, boolean nearestOnly, Predicate<GatewayFrame> wanted) {
        this.level = level;
        this.goal = goal;
        this.radius = level.dimension() == Level.NETHER ? 16 : 128;
        this.nearestOnly = nearestOnly;
        this.wanted = wanted;
        ChunkPos.rangeClosed(new ChunkPos(goal), radius / 16 + 1).forEach(chunks::add);
    }

    @Nullable
    GatewayFrame found() {
        return found;
    }

    /** @return true when done */
    boolean tick() {
        if (!chunks.isEmpty()) {
            PoiManager index = level.getPoiManager();
            for (int i = 0; i < CHUNKS_PER_TICK && !chunks.isEmpty(); i++) {
                index.getInChunk(type -> type.is(PoiTypes.NETHER_PORTAL), chunks.poll(), PoiManager.Occupancy.ANY)
                        .map(record -> record.getPos())
                        .filter(pos -> Math.abs(pos.getX() - goal.getX()) <= radius && Math.abs(pos.getZ() - goal.getZ()) <= radius)
                        .filter(level.getWorldBorder()::isWithinBounds)
                        .forEach(blocks::add);
            }
            return false;
        }
        if (!sorted) {
            blocks.sort(Comparator.<BlockPos>comparingDouble(pos -> pos.distSqr(goal)).thenComparingInt(BlockPos::getY));
            sorted = true;
        }
        while (next < blocks.size() && seen.size() < MAX_PORTALS) {
            BlockPos pos = blocks.get(next);
            if (seen.stream().anyMatch(frame -> frame.contains(pos))) {
                next++;
                continue;
            }
            if (!NetherPortals.load(level, pos, 2)) {
                return false;
            }
            next++;
            GatewayFrame frame = NetherFrames.detect(level, pos).orElse(null);
            if (frame == null) {
                continue; // the index was out of date, or not a whole portal
            }
            seen.add(frame);
            if (wanted.test(frame)) {
                found = frame;
                return true;
            }
            if (nearestOnly) {
                return true;
            }
        }
        return true;
    }
}
