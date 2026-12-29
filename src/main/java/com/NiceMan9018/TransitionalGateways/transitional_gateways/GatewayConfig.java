package com.NiceMan9018.TransitionalGateways.transitional_gateways;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Server settings ({@code serverconfig/transitional_gateways-server.toml}); clients get them on joining. */
public final class GatewayConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue MAX_VIEW_DISTANCE = BUILDER
            .comment("How far players can see into the other side of a gateway, in chunks. The player's own render",
                    "distance limits it too. Every open view keeps the chunks loaded on the server that show through its opening.")
            .defineInRange("viewDistanceLimit", 16, 2, 31);
    /** Through a portal in the floor one sees down, not far. */
    private static final int FLAT_VIEW_DISTANCE = 8;
    private static final ModConfigSpec.IntValue MAX_VIEWS = BUILDER
            .comment("How many gateways a player can see through at once: the nearest ones. Each has the far side's",
                    "chunks for itself, also in the memory of the player's game.")
            .defineInRange("maxViews", 4, 1, GatewayPayloads.ViewRequest.MAX);
    private static final ModConfigSpec.BooleanValue NETHER_PORTALS = BUILDER
            .comment("Whether Nether portals can be seen and walked through. Lighting one then also makes its other end.",
                    "Sneak while lighting a portal to keep that one as in vanilla.")
            .define("seeThroughNetherPortals", true);
    private static final ModConfigSpec.BooleanValue END_PORTALS = BUILDER
            .comment("Whether End portals can be seen and fallen through. They then lead high above the End's main island, with",
                    "Slow Falling, instead of to the obsidian platform. Sneak while placing the last eye to keep that one as in vanilla.")
            .define("seeThroughEndPortals", true);
    public static final ModConfigSpec SPEC = BUILDER.build();

    private GatewayConfig() {
    }

    /** The distance a view gets when a player asks for {@code wanted} chunks. */
    public static int viewDistance(int wanted, boolean flat) {
        return Math.min(flat ? FLAT_VIEW_DISTANCE : Integer.MAX_VALUE, viewDistance(wanted));
    }

    private static int viewDistance(int wanted) {
        return Mth.clamp(wanted, 2, SPEC.isLoaded() ? MAX_VIEW_DISTANCE.get() : MAX_VIEW_DISTANCE.getDefault());
    }

    public static boolean netherPortals() {
        return SPEC.isLoaded() ? NETHER_PORTALS.get() : NETHER_PORTALS.getDefault();
    }

    /** For the self-test; not written to the file. */
    public static void netherPortals(boolean on) {
        NETHER_PORTALS.set(on);
    }

    public static boolean endPortals() {
        return SPEC.isLoaded() ? END_PORTALS.get() : END_PORTALS.getDefault();
    }

    /** For the self-test; not written to the file. */
    public static void endPortals(boolean on) {
        END_PORTALS.set(on);
    }

    public static int maxViews() {
        return SPEC.isLoaded() ? MAX_VIEWS.get() : MAX_VIEWS.getDefault();
    }

    /** Chunks are streamed one further than they are drawn: the outermost ones only complete their neighbours. */
    public static int streamRadius(int viewDistance) {
        return viewDistance + 1;
    }
}
