package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.NiceMan9018.AetherionCore.aetherion_core.chunk.TerrainRenderer;
import com.NiceMan9018.AetherionCore.aetherion_core.portal.PortalRenderer;
import com.NiceMan9018.AetherionCore.aetherion_core.world.RenderWorldContext;
import com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.GatewayClient;
import com.mojang.logging.LogUtils;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.ChunkPos;
import org.slf4j.Logger;

/**
 * What is on the screen in the seconds after a crossing: how much of the world is there and drawn, and how much of
 * the view back. Logged every {@link #EVERY_MS}, with pictures. For {@code PortalSelfTest} with GATEWAYS_SEAM set.
 */
final class SeamProbe {
    static final boolean ENABLED = System.getenv("GATEWAYS_SEAM") != null;
    /** GATEWAYS_SEAM=within: both ends in the Overworld. */
    static final boolean WITHIN = ENABLED && System.getenv("GATEWAYS_SEAM").contains("within");
    /** GATEWAYS_SEAM=camera, or camera-within: every frame of crossings, and the third-person camera. */
    static final boolean CAMERA = ENABLED && System.getenv("GATEWAYS_SEAM").startsWith("camera");
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int EVERY_MS = 100;
    private static String name = "";
    private static long start;
    private static int shots;
    private static ClientLevel last;
    private static double worst;
    private static long lastFrame;

    private SeamProbe() {
    }

    /** Of the first look after the last crossing: chunks there, chunks in view, sections drawn. */
    static int firstThere, firstInView, firstDrawn;
    /** 100 ms later. */
    static int thenDrawn;

    /** The far world: chunks, sections drawn, bytes of meshes, meshes given back; null when there is none. */
    record Far(int chunks, int drawn, long meshBytes, long dropped) {
    }

    static Far far() {
        for (RenderWorldContext context : WorldContextManager.get().secondaries()) {
            TerrainRenderer behind = context.portalRenderer() == null ? null : context.portalRenderer().terrain();
            if (behind != null) {
                return new Far(context.level().getChunkSource().getLoadedChunksCount(), behind.renderedSections(), behind.arenaUsedBytes(), behind.unseenDropped);
            }
        }
        return null;
    }

    static void arm(String what) {
        name = what;
    }

    static void frame(Minecraft mc) {
        long now = System.nanoTime();
        worst = Math.max(worst, (now - lastFrame) / 1.0e6);
        lastFrame = now;
        if (mc.level != last) {
            if (last != null && mc.level != null) {
                start = now;
                shots = 0;
                LOGGER.info("[seam] {}: now in {}", name, mc.level.dimension().location());
            }
            last = mc.level;
        }
        if (start == 0L || mc.level == null || mc.player == null) {
            return;
        }
        long ms = (now - start) / 1_000_000;
        if (ms < (long) shots * EVERY_MS || shots > 80) {
            return;
        }
        int distance = mc.options.getEffectiveRenderDistance();
        ChunkPos here = mc.player.chunkPosition();
        int inView = 0;
        int there = 0;
        for (int x = -distance; x <= distance; x++) {
            for (int z = -distance; z <= distance; z++) {
                if (x * x + z * z <= distance * distance) {
                    inView++;
                    there += mc.level.getChunkSource().hasChunk(here.x + x, here.z + z) ? 1 : 0;
                }
            }
        }
        TerrainRenderer terrain = TerrainRenderer.primary();
        if (shots == 0) {
            firstThere = there;
            firstInView = inView;
            firstDrawn = terrain == null ? 0 : terrain.renderedSections();
        }
        if (shots == 1) {
            thenDrawn = terrain == null ? 0 : terrain.renderedSections();
        }
        StringBuilder far = new StringBuilder();
        for (RenderWorldContext context : WorldContextManager.get().secondaries()) {
            TerrainRenderer behind = context.portalRenderer() == null ? null : context.portalRenderer().terrain();
            far.append(String.format(Locale.ROOT, " %s: %d chunks, %s;", context.level().dimension().location().getPath(),
                    context.level().getChunkSource().getLoadedChunksCount(), behind == null ? "no terrain" : behind.renderedSections() + " sections drawn, "
                            + behind.unbuiltVisible() + " unbuilt"));
        }
        LOGGER.info(String.format(Locale.ROOT, "[seam] %s +%4d ms: chunks %d/%d, drawn %d, %s, slowest frame %.0f | views %d, portals drawn %d:%s", name, ms, there, inView,
                terrain == null ? -1 : terrain.renderedSections(), terrain == null ? "" : terrain.idleDiagnostics(), worst,
                GatewayClient.openViewports(), PortalRenderer.portalsDrawn, far));
        worst = 0.0;
        if (shots <= 10 || shots % 5 == 0) {
            Screenshot.grab(mc.gameDirectory, String.format(Locale.ROOT, "seam_%s_%02d.png", name, shots), mc.getMainRenderTarget(), m -> {
            });
            lastFrame = System.nanoTime();
        }
        shots++;
    }
}
