package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

import com.NiceMan9018.AetherionCore.aetherion_core.api.AetherionApi;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.PortalShape;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.PortalTransform;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.SecondaryLevelSpec;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.ViewportDescriptor;
import com.NiceMan9018.AetherionCore.aetherion_core.api.viewport.ViewportHandle;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.GatewayConfig;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import javax.annotation.Nullable;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

/**
 * Opens an Aetherion viewport for each of the nearest gateways, with a feed and so a world of its own
 * (a client level keeps its chunks around one place only), keeps the portal facing whichever side the camera is on, and tells
 * the server which gateways it is drawing. Client main thread only.
 */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.CLIENT)
public final class GatewayClient {
    private static final Logger LOGGER = LogUtils.getLogger();
    /** Gateways within this distance of the camera are drawn (the server streams up to 64). */
    private static final double VIEW_DISTANCE = 48.0;
    /** Added to the distance of views that are not open yet, so that none opens and closes all the time. */
    private static final double HYSTERESIS = 6.0;
    /** A view whose world failed this often stays closed until rejoining. */
    private static final int MAX_FAILURES = 3;

    /** The far side can be shown when the chunks around it are there: they come nearest first. */
    private static final int READY_CHUNKS = 25;

    /** From this near, a third-person camera can be through the opening a moment later. */
    private static final double AROUND = 8.0;

    private static final class Open {
        final GatewayPayloads.GatewayInfo info;
        final NetworkFeed feed;
        final ViewportHandle handle;
        final int viewDistance;
        final int serial;
        /** See {@link GatewayPayloads.ViewRequest.Entry#from}. */
        final int from;

        boolean showing() {
            return handle.isOpen() && (from != 0 || feed.chunksReceived >= READY_CHUNKS) && handle.isReady();
        }

        PortalShape shape;
        final PortalUnfolding unfolding;
        /** The far world is seen from in between, or may be in a moment: all of it is wanted, not what shows through the opening. */
        boolean around;

        Open(GatewayPayloads.GatewayInfo info, NetworkFeed feed, ViewportHandle handle, PortalShape shape, int viewDistance, int serial) {
            this.feed = feed;
            this.serial = serial;
            this.viewDistance = viewDistance;
            this.from = handle.resumed() ? leftFrom : 0;
            this.info = info;
            this.handle = handle;
            this.shape = shape;
            this.unfolding = new PortalUnfolding(info.frame(), from != 0 || ClientPortals.isHidden(info.frame()));
            handle.glow(PortalUnfolding.color(info.frame()));
            handle.reveal(unfolding.open());
        }
    }

    private static final GatewayPayloads.ViewRequest NOTHING = new GatewayPayloads.ViewRequest(List.of(), 0);
    private static List<GatewayPayloads.GatewayInfo> known = List.of();
    private static final Map<UUID, Open> open = new LinkedHashMap<>();
    private static final Map<Integer, NetworkFeed> feeds = new HashMap<>();
    private static GatewayPayloads.ViewRequest requested = NOTHING;
    private static int serials;
    private static int chunksArrived;
    /** The view that became the player's world with the last respawn, until the server is told; then the last one told. */
    private static int promoted;
    private static int leftFrom;
    private static final Map<UUID, Integer> failures = new HashMap<>();

    private GatewayClient() {
    }

    static void onSync(GatewayPayloads.Sync sync) {
        known = sync.gateways();
    }

    @Nullable
    static NetworkFeed feed(int serial) {
        return feeds.get(serial);
    }

    /** The world shown through a gateway, or null while it is not. */
    @Nullable
    static net.minecraft.client.multiplayer.ClientLevel levelBehind(UUID gateway) {
        Open view = open.get(gateway);
        return view == null ? null : view.handle.level();
    }

    /** From the feed, while the player respawns into its world. */
    static void promoted(int serial) {
        promoted = serial;
    }

    /** To another place in this dimension. The view closes in any case: the server no longer serves it. */
    static void enter(UUID gateway) {
        Open view = open.get(gateway);
        if (view != null) {
            if (view.handle.isOpen()) {
                view.handle.enter();
            }
            close(view);
        }
    }

    /** The way back from where the player is being taken, until their level changes. */
    @Nullable
    private static GatewayPayloads.GatewayInfo back;
    @Nullable
    private static net.minecraft.client.multiplayer.ClientLevel leftLevel;
    private static boolean answered;

    static void leaving(GatewayPayloads.GatewayInfo way) {
        back = way;
        leftLevel = Minecraft.getInstance().level;
        answered = false;
    }

    /** Before anything is drawn or ticked: if the player is in their new world, the one they left shows from the start. */
    private static void checkArrival() {
        Minecraft minecraft = Minecraft.getInstance();
        GatewayPayloads.GatewayInfo way = back;
        if (way == null || minecraft.level == null || minecraft.level == leftLevel) {
            return;
        }
        back = null;
        leftLevel = null;
        if (minecraft.level.dimension() != way.frame().dimension()) {
            return;
        }
        if (promoted != 0) {
            answerCrossing();
            answered = true;
        }
        if (!known.contains(way)) {
            known = List.of(way); // the server's list follows
        }
        ClientCrossing.onLevelChanged(way);
        ClientPortals.arrived(way.frame()); // before the views open: a hidden portal's view starts fully open
        arrived();
    }

    /** The server has taken the player through a gateway, and waits to hear what they have of both worlds. */
    static void answerCrossing() {
        if (answered) {
            answered = false; // already, when the level changed
            return;
        }
        PacketDistributor.sendToServer(new GatewayPayloads.Arrived(promoted));
        leftFrom = promoted;
        promoted = 0;
    }

    /** Those with their far side to see. */
    static List<GatewayPayloads.GatewayInfo> showing() {
        return open.isEmpty() ? List.of() : open.values().stream().filter(Open::showing).map(view -> view.info).toList();
    }

    static void chunkArrived() {
        chunksArrived++;
    }

    /** How far this one has opened, 0 to 1; -1 without a view. For the self-test. */
    public static float opened(GatewayFrame frame) {
        for (Open view : open.values()) {
            if (view.info.frame().equals(frame)) {
                return view.unfolding.open();
            }
        }
        return -1.0F;
    }

    public static int openViewports() {
        return open.size();
    }

    public static long chunksReceived() {
        return feeds.values().stream().mapToLong(f -> f.chunksReceived).sum();
    }

    public static long blockUpdatesReceived() {
        return feeds.values().stream().mapToLong(f -> f.blockUpdatesReceived).sum();
    }

    public static List<GatewayPayloads.GatewayInfo> known() {
        return known;
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null) {
            closeAll();
            return;
        }
        checkArrival();
        if (chunksArrived > 0) {
            PacketDistributor.sendToServer(new GatewayPayloads.ChunksArrived(chunksArrived));
            chunksArrived = 0;
        }
        ClientCrossing.tick(minecraft.player, open.values().stream().map(view -> view.info).toList());
        updateViews(minecraft);
    }

    /** The player has just arrived somewhere: the view back opens now, or the next frames would show what is behind the portal here. */
    static void arrived() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.player == null || minecraft.getCameraEntity() == null) {
            return;
        }
        // Views open around the camera, which is still where it was in the last frame.
        minecraft.gameRenderer.getMainCamera().setup(minecraft.level, minecraft.getCameraEntity(), !minecraft.options.getCameraType().isFirstPerson(),
                minecraft.options.getCameraType().isMirrored(), minecraft.getTimer().getGameTimeDeltaPartialTick(true));
        updateViews(minecraft);
    }

    private static void updateViews(Minecraft minecraft) {
        Vec3 eye = minecraft.gameRenderer.getMainCamera().getPosition();
        ResourceKey<Level> here = minecraft.level.dimension();

        // The nearest gateways within range.
        Map<UUID, GatewayPayloads.GatewayInfo> wanted = new LinkedHashMap<>();
        List<GatewayPayloads.GatewayInfo> sorted = new ArrayList<>(known);
        sorted.sort(Comparator.comparingDouble(g -> distance(g, eye)));
        int maxViews = GatewayConfig.maxViews();
        for (GatewayPayloads.GatewayInfo info : sorted) {
            if (info.frame().dimension() == here && distance(info, eye) <= VIEW_DISTANCE
                    && wanted.size() < maxViews && failures.getOrDefault(info.id(), 0) < MAX_FAILURES) {
                wanted.put(info.id(), info);
            }
        }
        int viewDistance = minecraft.options.getEffectiveRenderDistance();

        // Close what is no longer wanted (or changed).
        for (Open view : List.copyOf(open.values())) {
            GatewayPayloads.GatewayInfo current = wanted.get(view.info.id());
            if (!view.handle.isOpen() && view.info.frame().dimension() == here) {
                failures.merge(view.info.id(), 1, Integer::sum); // Aetherion closed it, after logging why
            }
            if (current == null || !current.equals(view.info) || view.viewDistance != viewDistance || !view.handle.isOpen()) {
                close(view);
            }
        }
        // Open what is new.
        for (GatewayPayloads.GatewayInfo info : wanted.values()) {
            if (!open.containsKey(info.id())) {
                tryOpen(info, eye, viewDistance);
            }
        }

        ClientPortals.tick(minecraft.level, open.values().stream().map(view -> view.info).toList(),
                open.values().stream().filter(view -> view.showing() && view.unfolding.done()).map(view -> view.info.frame())
                        .collect(Collectors.toSet()));

        boolean detached = !minecraft.options.getCameraType().isFirstPerson();
        for (Open view : open.values()) {
            view.around = view.shape instanceof PortalShape.Around
                    || detached && view.info.frame().center().distanceTo(minecraft.player.getEyePosition()) < (view.around ? AROUND + 2.0 : AROUND);
        }
        GatewayPayloads.ViewRequest request = new GatewayPayloads.ViewRequest(open.values().stream()
                .map(view -> new GatewayPayloads.ViewRequest.Entry(view.info.id(), view.serial, view.from, view.around)).toList(), viewDistance);
        if (!request.equals(requested)) {
            requested = request;
            PacketDistributor.sendToServer(request);
        }
    }

    @SubscribeEvent
    public static void onFrame(RenderFrameEvent.Pre event) {
        checkArrival();
        ClientCrossing.frame();
        ClientCrossing.follow(open.values().stream().map(view -> view.info).toList());
    }

    /** From {@code CameraMixin}: what each gateway shows from where this frame's camera is. */
    public static void cameraPlaced(Camera camera, Entity entity, boolean detached, float partialTick) {
        boolean through = false;
        for (Open view : open.values()) {
            if (!view.handle.isOpen() || entity.level().dimension() != view.info.frame().dimension()) {
                continue;
            }
            boolean showing = view.showing();
            view.unfolding.advance(showing, view.handle.isBuilt(), camera.getPosition());
            boolean ready = showing && view.unfolding.done();
            PortalShape shape = CameraSide.shape(view.info, entity.getEyePosition(partialTick), camera.getPosition(), detached, ready && !through);
            if (shape instanceof PortalShape.Rect rect && rect.width() == view.info.frame().width() && rect.height() == view.info.frame().height()) {
                shape = view.unfolding.place(rect);
            } else {
                view.unfolding.finish(); // the camera is in the opening or through it
            }
            view.handle.reveal(view.unfolding.open());
            if (shape instanceof PortalShape.Around) {
                through = true;
            }
            view.handle.opening(shape(view.info.frame(), true), showing && view.unfolding.open() > 0.0F);
            if (!shape.equals(view.shape)) {
                view.shape = shape;
                view.handle.update(shape, transform(view.info));
            }
        }
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        closeAll();
        known = List.of();
        requested = NOTHING;
        failures.clear();
        promoted = leftFrom = 0;
        back = null;
        leftLevel = null;
        answered = false;
        ClientCrossing.reset();
        ClientPortals.reset();
        chunksArrived = 0;
    }

    private static void tryOpen(GatewayPayloads.GatewayInfo info, Vec3 eye, int viewDistance) {
        ResourceKey<Level> dimension = info.target().dimension();
        int serial = ++serials;
        NetworkFeed feed = new NetworkFeed(new SecondaryLevelSpec(info.targetType(), info.biomeZoomSeed(), info.targetFlat()), serial);
        ClientPortals.opening(info);
        PortalShape shape = shape(info.frame(), front(info.frame(), eye));
        try {
            ViewportHandle handle = AetherionApi.viewports().register(new ViewportDescriptor(dimension,
                    shape, transform(info), GatewayConfig.streamRadius(GatewayConfig.viewDistance(viewDistance,
                            info.frame().axis() == net.minecraft.core.Direction.Axis.Y)), 1.0F,
                    Set.of(ViewportDescriptor.Flag.ENTITIES)), feed);
            open.put(info.id(), new Open(info, feed, handle, shape, viewDistance, serial));
            feeds.put(serial, feed);
        } catch (RuntimeException e) {
            LOGGER.error("Could not open a view through gateway {} into {}; attempt {}",
                    info.id(), dimension.location(),
                    failures.merge(info.id(), 1, Integer::sum), e);
        }
    }

    private static void close(Open view) {
        open.remove(view.info.id());
        view.handle.close();
        feeds.remove(view.serial);
    }

    private static void closeAll() {
        for (Open view : List.copyOf(open.values())) {
            close(view);
        }
        feeds.clear();
        if (!requested.views().isEmpty() && Minecraft.getInstance().getConnection() != null) {
            PacketDistributor.sendToServer(NOTHING);
        }
        requested = NOTHING;
    }

    /** Open views count as a little nearer than they are. */
    private static double distance(GatewayPayloads.GatewayInfo info, Vec3 eye) {
        return info.frame().center().distanceTo(eye) + (open.containsKey(info.id()) ? 0.0 : HYSTERESIS);
    }

    private static boolean front(GatewayFrame frame, Vec3 eye) {
        return eye.subtract(frame.center()).dot(frame.normal()) >= 0.0;
    }

    /** The surface as Aetherion wants it: its normal points to the side the viewer is on. */
    static PortalShape.Rect shape(GatewayFrame frame, boolean front) {
        Vec3 normal = front ? frame.normal() : frame.normal().scale(-1.0);
        return new PortalShape.Rect(frame.center(), normal, frame.up(), frame.width(), frame.height());
    }

    static PortalTransform transform(GatewayPayloads.GatewayInfo info) {
        return PortalTransform.of(GatewayTransform.between(info.frame(), info.target()).matrix());
    }
}
