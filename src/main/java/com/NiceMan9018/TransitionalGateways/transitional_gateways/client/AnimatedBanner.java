package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;

/**
 * The banner on this mod's page in NeoForge's mod list: a walk through four portals, beside the title. NeoForge itself
 * reads one still picture per mod ({@code logoFile}), which stays the one to show wherever this does not draw.
 * Both pictures are made from {@code art/gateways-banner-animated.pxo}.
 */
public final class AnimatedBanner {
    private static final ResourceLocation STORY = texture("banner_story");
    private static final int STORY_WIDTH = 128;
    private static final int STORY_COLUMNS = 16;
    private static final int STORY_FRAMES = 288;

    private static final ResourceLocation TITLE = texture("banner_title");
    private static final int TITLE_X = 120;
    private static final int TITLE_WIDTH = 256;
    private static final int TITLE_COLUMNS = 4;
    private static final int TITLE_FRAMES = 48;

    private static final int WIDTH = TITLE_X + TITLE_WIDTH;
    private static final int HEIGHT = 96;
    private static final long FRAME_MILLIS = 83L;

    /** Whether the mod list shows this mod's page. */
    public static boolean selected;
    /** When the page was opened: the story begins there. */
    private static long opened;

    private AnimatedBanner() {
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(TransitionalGateways.MODID, "textures/gui/" + name + ".png");
    }

    public static void select(boolean now) {
        if (now && !selected) {
            opened = Util.getMillis();
        }
        selected = now;
    }

    /** GUI pixels per pixel of the picture: whole screen pixels where the panel is wide enough, to keep the art even. */
    private static float scale(int width) {
        double guiScale = Minecraft.getInstance().getWindow().getGuiScale();
        double fitting = Math.min(1.0, (double) width / WIDTH) * guiScale;
        return (float) ((fitting >= 1.0 ? Math.floor(fitting) : fitting) / guiScale);
    }

    /** The height in GUI pixels that the banner takes in a panel with this much room. */
    public static int height(int width) {
        return (int) Math.ceil(HEIGHT * scale(width));
    }

    public static void draw(GuiGraphics graphics, int x, int y, int width) {
        int frame = (int) ((Util.getMillis() - opened) / FRAME_MILLIS % STORY_FRAMES);
        float scale = scale(width);
        PoseStack pose = graphics.pose();
        pose.pushPose();
        pose.translate(x, y, 0.0F);
        pose.scale(scale, scale, 1.0F);
        frame(graphics, TITLE, TITLE_X, frame % TITLE_FRAMES, TITLE_WIDTH, TITLE_COLUMNS, TITLE_FRAMES);
        frame(graphics, STORY, 0, frame, STORY_WIDTH, STORY_COLUMNS, STORY_FRAMES);
        pose.popPose();
    }

    private static void frame(GuiGraphics graphics, ResourceLocation sheet, int x, int frame, int width, int columns, int frames) {
        graphics.blit(sheet, x, 0, width, HEIGHT, frame % columns * width, frame / columns * HEIGHT, width, HEIGHT,
                width * columns, HEIGHT * (frames / columns));
    }
}
