package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.PortalShape;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * How a Nether or End portal opens: its far side shows in a hole in the purple or the stars that grows from the middle. Meanwhile it is
 * drawn right before the portal blocks, whatever draws those (a shader pack too), so they are hidden where the hole is and
 * nowhere else. Once all is open the blocks go, and the surface moves back to its place in the middle of them.
 */
final class PortalUnfolding {
    private static final float SECONDS = 1.1F;
    /** For someone who is about to walk in. */
    private static final float HURRIED_SECONDS = 0.2F;
    private static final double HURRY = 1.6;
    /** So near there is no room before the blocks. */
    private static final double AT_ONCE = 0.4;
    /** The purple is given this long to go: the terrain has to be built anew without it. */
    private static final float BLOCKS_GO = 0.5F;
    private static final float MOVE_BACK = 0.3F;
    /** A far side that is not all built after this long opens as it is. */
    private static final float PATIENCE = 1.5F;
    /** A slow frame does not skip any of it. */
    private static final float LONGEST_STEP = 0.05F;
    /** A Nether portal's blocks reach an eighth of a block out of its surface. */
    private static final double BEFORE_NETHER = 0.14;
    /** An End portal's stars are right on it, seen from above. */
    private static final double BEFORE_END = 0.03;
    private static final double BELOW_END = 0.40;

    private final GatewayFrame frame;
    private float waited;
    private float progress;
    private float since;
    private long last = System.nanoTime();

    /** @param open from the start, as for the way back of someone who has just come through */
    PortalUnfolding(GatewayFrame frame, boolean open) {
        this.frame = frame;
        if (open || !frame.hasPortalBlocks()) {
            finish();
        }
    }

    /** Without the rest of it. */
    void finish() {
        progress = 1.0F;
        since = BLOCKS_GO + MOVE_BACK;
    }

    /** Once a frame. */
    void advance(boolean showing, boolean built, Vec3 camera) {
        long now = System.nanoTime();
        float step = Math.min((now - last) / 1.0E9F, LONGEST_STEP);
        last = now;
        if (!showing) {
            return;
        }
        Vec3 from = camera.subtract(frame.center());
        double off = Math.abs(from.dot(frame.normal()));
        boolean before = Math.abs(from.dot(frame.right())) < frame.width() / 2.0 + 0.5 && Math.abs(from.dot(frame.up())) < frame.height() / 2.0 + 0.5;
        if (before && off < AT_ONCE) {
            finish();
        } else if (progress >= 1.0F) {
            since += step;
        } else if (progress > 0.0F || built || (waited += step) > PATIENCE || before && off < HURRY) {
            progress = Math.min(progress + step / (before && off < HURRY ? HURRIED_SECONDS : SECONDS), 1.0F);
        }
    }

    /** 0 to 1: slow at first, and slowing down again towards the frame. */
    float open() {
        return progress * progress * (3.0F - 2.0F * progress);
    }

    /** All of the opening shows the far side: no need for the portal's blocks any more. */
    boolean done() {
        return progress >= 1.0F;
    }

    /** The surface as it is drawn now. */
    PortalShape.Rect place(PortalShape.Rect surface) {
        float back = Mth.clamp((since - BLOCKS_GO) / MOVE_BACK, 0.0F, 1.0F);
        if (back >= 1.0F) {
            return surface;
        }
        double before = frame.nether() ? BEFORE_NETHER : surface.normal().y > 0.0 ? BEFORE_END : BELOW_END;
        return new PortalShape.Rect(surface.center().add(surface.normal().scale(before * (1.0F - back))), surface.normal(), surface.up(),
                surface.width(), surface.height());
    }

    /** 0xRRGGBB; none for gateways, which have no colour of their own. */
    static int color(GatewayFrame frame) {
        return switch (frame.kind()) {
            case NETHER -> 0x9A3CFF;
            case END -> 0x38E0B8;
            default -> 0;
        };
    }
}
