package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPortals;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.GatewayClient;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.mojang.blaze3d.platform.NativeImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/** Watches a portal open, frame by frame: pictures on the way, and the colours in its middle and near its corners. */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.CLIENT)
final class OpeningProbe {
    static final boolean ENABLED = System.getenv("GATEWAYS_OPENING") != null;
    private static final float[] AT = {-0.5F, 0.0F, 0.12F, 0.45F, 0.8F, 1.0F};

    @Nullable
    private static GatewayFrame frame;
    private static String name = "";
    private static int next;
    private static int frames;
    private static float last;
    private static boolean steady;
    private static boolean hiddenEarly;
    /** Per picture: middle and near a corner. */
    private static final int[][] middle = new int[AT.length][];
    private static final int[][] corner = new int[AT.length][];
    private static final Matrix4f toClip = new Matrix4f();
    private static Vec3 eye = Vec3.ZERO;

    private OpeningProbe() {
    }

    static void start(GatewayFrame portal, String pictures) {
        name = pictures;
        next = 0;
        frames = 0;
        last = 0.0F;
        steady = true;
        hiddenEarly = false;
        frame = portal;
    }

    @SubscribeEvent
    public static void onLevel(RenderLevelStageEvent event) {
        if (frame != null && event.getStage() == RenderLevelStageEvent.Stage.AFTER_SKY) {
            toClip.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
            eye = event.getCamera().getPosition();
        }
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Post event) {
        GatewayFrame portal = frame;
        Minecraft mc = Minecraft.getInstance();
        if (portal == null || mc.level == null || next == AT.length) {
            return;
        }
        float open = GatewayClient.opened(portal);
        if (open < 0.0F) {
            // Lit, and no view yet: its own surface.
            return;
        }
        if (open > 0.0F && open < 1.0F) {
            frames++;
            hiddenEarly |= ClientPortals.isHidden(portal);
        }
        steady &= open >= last && open - last < 0.35F;
        last = open;
        if (next == 0 || open > AT[next] || open >= 1.0F && ClientPortals.isHidden(portal)) {
            picture(mc, portal);
            next++;
        }
    }

    private static void picture(Minecraft mc, GatewayFrame portal) {
        try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            Path folder = mc.gameDirectory.toPath().resolve("screenshots").resolve("opening");
            Files.createDirectories(folder);
            image.writeToFile(folder.resolve(name + "_" + next + ".png"));
            middle[next] = average(image, portal, 0.0);
            corner[next] = average(image, portal, 0.86);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int[] average(NativeImage image, GatewayFrame portal, double out) {
        Vec3 at = portal.center().add(portal.right().scale(out * portal.width() / 2.0)).add(portal.up().scale(out * portal.height() / 2.0)).subtract(eye);
        Vector4f clip = toClip.transform(new Vector4f((float) at.x, (float) at.y, (float) at.z, 1.0F));
        int x = (int) ((clip.x / clip.w * 0.5F + 0.5F) * image.getWidth());
        int y = (int) ((0.5F - clip.y / clip.w * 0.5F) * image.getHeight());
        long[] sum = new long[3];
        int count = 0;
        for (int i = Math.max(x - 5, 0); i <= Math.min(x + 5, image.getWidth() - 1); i++) {
            for (int j = Math.max(y - 5, 0); j <= Math.min(y + 5, image.getHeight() - 1); j++) {
                int color = image.getPixelRGBA(i, j);
                sum[0] += color & 255;
                sum[1] += color >> 8 & 255;
                sum[2] += color >> 16 & 255;
                count++;
            }
        }
        count = Math.max(count, 1);
        return new int[]{(int) (sum[0] / count), (int) (sum[1] / count), (int) (sum[2] / count)};
    }

    private static int off(int[] a, int[] b) {
        return Math.abs(a[0] - b[0]) + Math.abs(a[1] - b[1]) + Math.abs(a[2] - b[2]);
    }

    /** What was seen, and whether it is right. */
    static Map<String, Boolean> end() {
        frame = null;
        Map<String, Boolean> found = new LinkedHashMap<>();
        found.put("opened bit by bit (" + frames + " frames)", frames >= 12 && steady);
        found.put("the portal's own surface stayed until all was open", !hiddenEarly);
        boolean all = next == AT.length;
        found.put("pictures on the way (" + next + ")", all);
        if (all) {
            String colors = "";
            for (int i = 0; i < AT.length; i++) {
                colors += " " + java.util.Arrays.toString(middle[i]) + java.util.Arrays.toString(corner[i]);
            }
            // Half open the corner is still as it was, though the light of the other side changes it a little; the middle is as it will be soon after.
            int middleOff = off(middle[4], middle[5]);
            int cornerBefore = off(corner[3], corner[1]);
            int cornerAfter = off(corner[3], corner[5]);
            found.put("the middle shows the far side first (off by " + middleOff + "), half open the corner does not yet (off by " + cornerBefore
                    + ", from the end " + cornerAfter + "):" + colors, middleOff < 60 && (cornerBefore < 60 || cornerBefore < cornerAfter) && cornerAfter > 20);
        }
        return found;
    }
}
