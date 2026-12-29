package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.mojang.logging.LogUtils;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import org.lwjgl.BufferUtils;
import org.lwjgl.opengl.GL11C;
import org.slf4j.Logger;

/** Watches every frame for a flash: a picture that jumps to something else and, within a quarter of a second, back. */
final class FlashProbe {
    private static final Logger LOGGER = LogUtils.getLogger();
    /**
     * Where colours are read. Spread unevenly: walking in moves the edges of a portal's frame over the screen, and in even
     * rows and columns one of them changed many spots at once.
     */
    private static final int SPOTS = 41;
    private static final int SPOT = 8;
    /** Walking in changes the spot in the middle by up to 8; the camera that jumped in for a tick (2026-12-28) by 23 and more. */
    private static final double JUMP = 15.0;
    private static final double BACK_MS = 250.0;
    private static final ByteBuffer pixels = BufferUtils.createByteBuffer(SPOT * SPOT * 4);

    /** @param x of the player: far off after a crossing, also within one dimension */
    private record Frame(double ms, float[] colours, double x, net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level> world) {
        boolean crossedSince(Frame before) {
            return world != before.world || Math.abs(x - before.x) > 100.0;
        }
    }

    private static final List<Frame> frames = new ArrayList<>();
    private static String name;
    private static int shots;
    /** How close to the eye the camera came since {@link #start}. */
    static double nearest;

    /** The largest change from one frame to the next in the middle of the screen, where the F5 camera has the player. */
    static double middle;
    private static double middleAt;
    /** How long that frame took: in a long one the player gets further. */
    private static double middleTook;
    private static float[] middleBefore;

    private FlashProbe() {
    }

    static void start(String what) {
        name = what;
        frames.clear();
        shots = 0;
        nearest = Double.MAX_VALUE;
        middle = 0.0;
        middleBefore = null;
    }

    static void frame(Minecraft mc) {
        if (name == null) {
            return;
        }
        nearest = Math.min(nearest, mc.gameRenderer.getMainCamera().getPosition()
                .distanceTo(mc.player.getEyePosition(mc.getTimer().getGameTimeDeltaPartialTick(true))));
        var main = mc.getMainRenderTarget();
        main.bindWrite(false);
        float[] colours = new float[SPOTS * 3];
        for (int i = 0; i < SPOTS; i++) {
            // The upper three quarters: the hand and the hotbar are below.
            int x = (int) (spread(i + 1, 2) * (main.width - SPOT));
            int y = main.height / 4 + (int) (spread(i + 1, 3) * (main.height * 3 / 4 - SPOT));
            GL11C.glReadPixels(x, y, SPOT, SPOT, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
            for (int p = 0; p < SPOT * SPOT * 4; p++) {
                if (p % 4 != 3) {
                    colours[i * 3 + p % 4] += (pixels.get(p) & 0xFF) / (float) (SPOT * SPOT);
                }
            }
        }
        float[] now = new float[3];
        GL11C.glReadPixels((main.width - SPOT) / 2, (main.height - SPOT) / 2, SPOT, SPOT, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, pixels);
        for (int p = 0; p < SPOT * SPOT * 4; p++) {
            if (p % 4 != 3) {
                now[p % 4] += (pixels.get(p) & 255) / (float) (SPOT * SPOT);
            }
        }
        if (middleBefore != null) {
            double jump = (Math.abs(now[0] - middleBefore[0]) + Math.abs(now[1] - middleBefore[1]) + Math.abs(now[2] - middleBefore[2])) / 3.0;
            if (jump > middle) {
                middle = jump;
                middleAt = frames.isEmpty() ? 0.0 : System.nanoTime() / 1.0e6 - frames.getFirst().ms;
                middleTook = frames.isEmpty() ? 0.0 : System.nanoTime() / 1.0e6 - frames.getLast().ms;
            }
            if (jump > JUMP && shots < 6) {
                Screenshot.grab(mc.gameDirectory, "flash_middle_" + name.replace(' ', '_') + "_" + shots++ + ".png", main, m -> {
                });
            }
        }
        middleBefore = now;
        frames.add(new Frame(System.nanoTime() / 1.0e6, colours, mc.player.getX(), mc.level.dimension()));
        int n = frames.size();
        if (n > 1 && shots < 6 && difference(frames.get(n - 2), frames.get(n - 1)) > JUMP) {
            Screenshot.grab(mc.gameDirectory, "flash_" + name.replace(' ', '_') + "_" + shots++ + ".png", main, m -> {
            });
        }
    }

    /** Halton's numbers from 0 to 1: evenly spread, but in no pattern. */
    private static double spread(int index, int base) {
        double result = 0.0;
        double share = 1.0;
        for (int i = index; i > 0; i /= base) {
            share /= base;
            result += share * (i % base);
        }
        return result;
    }

    /** @return how many frames showed something else than those before and after them */
    static int stop() {
        int flashed = 0;
        double largest = 0.0;
        double largestAt = 0.0;
        double crossedAt = 0.0;
        StringBuilder log = new StringBuilder();
        for (int i = 1; i < frames.size(); i++) {
            Frame before = frames.get(i - 1);
            double jump = difference(before, frames.get(i));
            if (jump > largest) {
                largest = jump;
                largestAt = frames.get(i).ms - frames.getFirst().ms;
            }
            if (frames.get(i).crossedSince(before)) {
                crossedAt = frames.get(i).ms - frames.getFirst().ms;
            }
            if (jump <= JUMP) {
                continue;
            }
            log.append(String.format(Locale.ROOT, " %.0f at %.0f ms;", jump, frames.get(i).ms - frames.getFirst().ms));
            for (int j = i + 1; j < frames.size() && frames.get(j).ms - frames.get(i).ms < BACK_MS; j++) {
                if (difference(before, frames.get(j)) < jump * 0.4) {
                    flashed += j - i;
                    log.append(String.format(Locale.ROOT, " back after %d frames, %.0f ms;", j - i, frames.get(j).ms - frames.get(i).ms));
                    i = j;
                    break;
                }
            }
        }
        LOGGER.info(String.format(Locale.ROOT, "[flash] %s: %d frames, %d flashed, largest jump %.0f at %.0f ms, arrived at %.0f ms, in the middle %.0f at %.0f ms in a frame of %.1f ms:%s", name, frames.size(),
                flashed, largest, largestAt, crossedAt, middle, middleAt, middleTook, log));
        name = null;
        return flashed;
    }

    /** Of the spot in the middle, sorted by how much each changed: a particle close by covers some, a flash changes most. */
    private static double difference(Frame a, Frame b) {
        double[] spots = new double[SPOTS];
        for (int i = 0; i < a.colours.length; i++) {
            spots[i / 3] += Math.abs(a.colours[i] - b.colours[i]) / 3.0;
        }
        java.util.Arrays.sort(spots);
        return spots[spots.length / 2];
    }
}
