package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.slf4j.Logger;

/**
 * What moves the picture and the hand in first person, frame by frame through a crossing: the sway of walking, the hand's lag
 * behind the view, the field of view, the eye's place. None of it may jump in the frame that changes the world.
 */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.CLIENT)
final class TwitchProbe {
    private static final Logger LOGGER = LogUtils.getLogger();
    static final String[] WHAT = {"sway sideways", "sway down", "hand lag yaw", "hand lag pitch", "field of view", "eye height", "body turn", "limbs", "way walked"};
    /** The smallest jump of each that counts: blocks, degrees. */
    private static final double[] LEAST = {0.004, 0.004, 0.5, 0.5, 0.7, 0.02, 4.0, 0.25, 0.05};
    private static final long AROUND_NANOS = 150_000_000L;

    private record Frame(long time, boolean near, double[] values) {
    }

    private static final List<Frame> frames = new ArrayList<>();
    private static boolean on;
    private static double fov;
    /** How far the player got in each tick, and how many of these were before the change. */
    private static final List<Double> steps = new ArrayList<>();
    private static int stepsBefore;
    /** Particles of the world left: in the last frame there, and in the first one after. */
    private static int sparksBefore, sparksAfter;
    private static long changed;
    private static net.minecraft.client.multiplayer.ClientLevel level;
    /** The middles of the end walked into and the one come out of, which face the same way. */
    private static Vec3 here, there;

    private TwitchProbe() {
    }

    static void begin(Vec3 from, Vec3 to) {
        here = from;
        there = to;
        frames.clear();
        steps.clear();
        stepsBefore = 0;
        mainLowest = offLowest = 1.0F;
        changed = 0L;
        level = Minecraft.getInstance().level;
        on = true;
    }

    private static long ticks = 1L;
    /** How far up the hands were at the lowest, 1 being all the way: they go down when the game takes the item for a new one. */
    private static float mainLowest, offLowest;

    private static float handHeight(Minecraft mc, String field) {
        try {
            java.lang.reflect.Field height = net.minecraft.client.renderer.ItemInHandRenderer.class.getDeclaredField(field);
            height.setAccessible(true);
            return height.getFloat(mc.gameRenderer.itemInHandRenderer);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @SubscribeEvent
    public static void onTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        ticks++;
        LocalPlayer player = Minecraft.getInstance().player;
        if (on && player != null) {
            mainLowest = Math.min(mainLowest, handHeight(Minecraft.getInstance(), "mainHandHeight"));
            offLowest = Math.min(offLowest, handHeight(Minecraft.getInstance(), "offHandHeight"));
            steps.add(Math.hypot(player.getX() - player.xo, player.getZ() - player.zo));
            if (changed == 0L) {
                stepsBefore = steps.size();
            }
        }
    }

    @SubscribeEvent
    public static void onFov(ViewportEvent.ComputeFov event) {
        if (on && event.usedConfiguredFov()) {
            fov = event.getFOV();
        }
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        if (!on || player == null || mc.level == null) {
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        Camera camera = mc.gameRenderer.getMainCamera();
        // Game time: how far things should have moved. A frame that takes long is another matter, which the test times itself.
        long now = (long) ((ticks + (double) partial) * 5.0e7);
        if (mc.level != level) {
            level = mc.level;
            changed = now;
            sparksAfter = com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager.get().secondaries().stream()
                    .filter(context -> context.detachedRenderer() != null && context.detachedRenderer().particles() != null)
                    .mapToInt(context -> context.detachedRenderer().particles().count()).max().orElse(0);
        } else if (changed == 0L) {
            sparksBefore = Integer.parseInt(mc.particleEngine.countParticles());
        }
        // As GameRenderer.bobView and ItemInHandRenderer have it.
        float walked = -(player.walkDist + (player.walkDist - player.walkDistO) * partial);
        float bob = Mth.lerp(partial, player.oBob, player.bob);
        Vec3 middle = changed == 0L ? here : there;
        frames.add(new Frame(now, false, new double[] {
                Mth.sin(walked * Mth.PI) * bob * 0.5F, -Math.abs(Mth.cos(walked * Mth.PI) * bob),
                Mth.wrapDegrees(player.getViewYRot(partial) - Mth.lerp(partial, player.yBobO, player.yBob)),
                player.getViewXRot(partial) - Mth.lerp(partial, player.xBobO, player.xBob),
                fov, camera.getPosition().y - middle.y,
                Mth.wrapDegrees(player.getViewYRot(partial) - Mth.rotLerp(partial, player.yBodyRotO, player.yBodyRot)),
                player.walkAnimation.position(partial), camera.getPosition().z - middle.z}));
    }

    static boolean crossed() {
        return changed != 0L;
    }

    /** @return what jumped around the change of worlds, empty if nothing did */
    static String end(String name) {
        on = false;
        StringBuilder jumped = new StringBuilder();
        StringBuilder all = new StringBuilder();
        for (int w = 0; w < WHAT.length; w++) {
            double near = 0.0;
            double usual = 0.0;
            for (int i = 1; i < frames.size(); i++) {
                Frame a = frames.get(i - 1);
                Frame b = frames.get(i);
                // Per 10 ms, so that a long frame is not a jump by itself.
                double step = Math.abs(b.values[w] - a.values[w]) / Math.max(1.0, (b.time - a.time) / 1.0e7);
                if (changed != 0L && b.time >= changed && b.time - changed < AROUND_NANOS) {
                    near = Math.max(near, step);
                } else {
                    usual = Math.max(usual, step);
                }
            }
            all.append(String.format(Locale.ROOT, " %s %.3f/%.3f;", WHAT[w], near, usual));
            if (near > LEAST[w] && near > usual * 1.6) {
                jumped.append(String.format(Locale.ROOT, " %s %.3f (else %.3f);", WHAT[w], near, usual));
            }
        }
        if (stepsBefore > 3 && steps.size() > stepsBefore + 4) {
            double usual = steps.get(stepsBefore - 2);
            all.append(String.format(Locale.ROOT, " steps %.3f, then", usual));
            double least = usual;
            double most = usual;
            for (double step : steps.subList(stepsBefore - 1, stepsBefore + 4)) {
                all.append(String.format(Locale.ROOT, " %.3f", step));
                least = Math.min(least, step);
                most = Math.max(most, step);
            }
            all.append(';');
            if (least < usual * 0.85 || most > usual * 1.15) {
                jumped.append(String.format(Locale.ROOT, " steps of %.3f to %.3f instead of %.3f;", least, most, usual));
            }
        }
        all.append(String.format(Locale.ROOT, " hands at the lowest %.2f, %.2f;", mainLowest, offLowest));
        if (mainLowest < 0.99F || offLowest < 0.99F) {
            jumped.append(String.format(Locale.ROOT, " hand went down to %.2f, other hand to %.2f;", mainLowest, offLowest));
        }
        all.append(" particles left behind ").append(sparksBefore).append(" -> ").append(sparksAfter);
        if (sparksBefore > 4 && sparksAfter < sparksBefore / 2) {
            jumped.append(" particles gone (").append(sparksBefore).append(" -> ").append(sparksAfter).append(");");
        }
        LOGGER.info("[twitch] {}: {} frames, largest step at the crossing/elsewhere:{}", name, frames.size(), all);
        return changed == 0L ? " no crossing seen" : jumped.toString();
    }
}
