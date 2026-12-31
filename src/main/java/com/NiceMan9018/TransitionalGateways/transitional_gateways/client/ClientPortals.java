package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.AetherionCore.aetherion_core.api.AetherionApi;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.NetherFrames;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.Surfaces;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Portal;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;

/**
 * The purple of linked Nether portals and the stars of End portals: drawn until the far side has arrived, then left out, so that one can
 * see through. The portal blocks themselves stay. Client main thread only.
 */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.CLIENT)
public final class ClientPortals {
    /** After a change of place the view back opens a moment later; until then nothing changes. */
    private static final int ARRIVAL_TICKS = 40;

    private static Set<GatewayFrame> hidden = Set.of();
    /** Those with the far side in them. */
    private static Set<GatewayFrame> seen = Set.of();
    private static Set<ResourceKey<Level>> dimensions = Set.of();
    @Nullable
    private static Level lastLevel;
    private static int keep;

    private ClientPortals() {
    }

    static {
        NetherFrames.linkedOnClient = (level, pos) -> {
            for (GatewayPayloads.GatewayInfo info : GatewayClient.known()) {
                GatewayFrame frame = info.frame();
                if (frame.hasPortalBlocks() && frame.dimension() == level.dimension() && frame.contains(pos)) {
                    return true;
                }
            }
            return false;
        };
        Surfaces.onClient = level -> GatewayClient.known().stream().map(GatewayPayloads.GatewayInfo::frame)
                .filter(frame -> frame.dimension() == level.dimension() && (frame.nether() || seen.contains(frame))).toList();
    }

    /** @param open the gateways with an open view; ready once the far side has arrived */
    static void tick(Level level, List<GatewayPayloads.GatewayInfo> open, Set<GatewayFrame> ready) {
        if (level != lastLevel) {
            lastLevel = level;
            keep = ARRIVAL_TICKS;
        }
        seen = ready;
        Set<GatewayFrame> next = new HashSet<>();
        if (keep > 0) {
            keep--;
            next.addAll(hidden);
        }
        for (GatewayPayloads.GatewayInfo info : open) {
            if (info.frame().hasPortalBlocks()) {
                if (info.target().hasPortalBlocks()) {
                    next.add(info.target()); // the view looks out of it
                }
                if (ready.contains(info.frame()) || hidden.contains(info.frame())) {
                    next.add(info.frame());
                }
            }
        }
        apply(next);
    }

    /**
     * The player has arrived out of {@code exit}. Other portals here were left out as the far ends of views that are gone now:
     * they show their surface again, until views of their own open them.
     */
    static void arrived(GatewayFrame exit) {
        Set<GatewayFrame> next = new HashSet<>(hidden);
        next.removeIf(frame -> frame.dimension() == exit.dimension() && !frame.equals(exit));
        apply(next);
    }

    /** Before the far world is meshed for the first time. */
    static void opening(GatewayPayloads.GatewayInfo info) {
        if (info.target().hasPortalBlocks() && !hidden.contains(info.target())) {
            Set<GatewayFrame> next = new HashSet<>(hidden);
            next.add(info.target());
            apply(next);
        }
    }

    static void reset() {
        lastLevel = null;
        seen = Set.of();
        keep = 0;
        apply(Set.of());
    }

    public static boolean isHidden(GatewayFrame frame) {
        return hidden.contains(frame);
    }

    /** Whether this portal block is not drawn. */
    public static boolean isHidden(Level level, BlockPos pos) {
        for (GatewayFrame frame : hidden) {
            if (frame.dimension() == level.dimension() && frame.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    private static void apply(Set<GatewayFrame> next) {
        if (next.equals(hidden)) {
            return;
        }
        hidden = Set.copyOf(next);
        Set<ResourceKey<Level>> now = new HashSet<>();
        hidden.forEach(frame -> now.add(frame.dimension()));
        Set<ResourceKey<Level>> all = new HashSet<>(dimensions);
        all.addAll(now);
        dimensions = now;
        for (ResourceKey<Level> dimension : all) {
            LongOpenHashSet positions = new LongOpenHashSet();
            for (GatewayFrame frame : hidden) {
                if (frame.dimension() == dimension) {
                    for (BlockPos pos : frame.interior()) {
                        positions.add(pos.asLong());
                    }
                }
            }
            AetherionApi.hideBlocks(dimension, positions);
        }
    }

    /** No outline around a block that is not drawn: a hidden portal's, or one before the opening while the camera is through it. */
    @SubscribeEvent
    public static void onHighlight(RenderHighlightEvent.Block event) {
        Level level = Minecraft.getInstance().level;
        BlockPos pos = event.getTarget().getBlockPos();
        if (AetherionApi.isLeftOut(new net.minecraft.world.phys.AABB(pos))
                || level != null && level.getBlockState(pos).getBlock() instanceof Portal && isHidden(level, pos)) {
            event.setCanceled(true);
        }
    }
}
