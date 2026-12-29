package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.NiceMan9018.AetherionCore.aetherion_core.portal.PortalRenderer;
import com.NiceMan9018.AetherionCore.aetherion_core.world.RenderWorldContext;
import com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.GatewayClient;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

/** The game's half of {@link DedicatedServerTest}: joins the server and checks what it sees of the second player. */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.CLIENT)
public final class JoinSelfTest {
    private static final boolean ENABLED = Boolean.getBoolean("gateways.jointest");
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final String SERVER = "127.0.0.1:25565";
    private static final int TIMEOUT = 1200;

    /** What the server announced last, split at the spaces. */
    private static String[] task = {""};
    private static int ticks;
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static int loadingScreens;
    private static boolean done;

    private JoinSelfTest() {
    }

    @SubscribeEvent
    public static void onMessage(ClientChatReceivedEvent.System event) {
        String text = event.getMessage().getString();
        if (ENABLED && text.startsWith(DedicatedServerTest.PREFIX)) {
            task = text.substring(DedicatedServerTest.PREFIX.length()).split(" ");
            ticks = 0;
            loadingScreens = 0;
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        if (ENABLED) {
            TestLag.install(event.getConnection());
        }
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Opening event) {
        if (ENABLED && event.getNewScreen() instanceof ReceivingLevelScreen) {
            loadingScreens++;
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!ENABLED || done) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        ticks++;
        if (task[0].equals("connect")) {
            if (ticks == 20) {
                ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(SERVER),
                        new ServerData("test", SERVER, ServerData.Type.OTHER), false, null);
            }
        }
        if (task[0].equals("end")) {
            // The server closes when the last answer has reached it.
            if (mc.level == null || ticks > 100) {
                finish(mc);
            }
            return;
        }
        if (ticks > TIMEOUT) {
            check("step '" + task[0] + "' within " + TIMEOUT + " ticks (far chunks " + chunks() + ", second player there "
                    + (inFarWorld() != null) + ", here " + here(mc) + ")", false);
            finish(mc);
            return;
        }
        if (mc.level == null || mc.player == null) {
            return;
        }
        switch (task[0]) {
            case "see" -> {
                Player seen = inFarWorld();
                if (seen != null && chunks() >= 40 && ticks >= 60 && seen.getMainHandItem().is(Items.DIAMOND_SWORD) && farDrawn() > 0) {
                    check("a dedicated server streams the far side (" + chunks() + " chunks)", GatewayClient.openViewports() == 1);
                    check("second player: seen through the gateway as a player (" + seen.getName().getString() + ")",
                            seen.getName().getString().equals(DedicatedServerTest.SECOND));
                    check("second player: with helmet and sword", seen.getItemBySlot(EquipmentSlot.HEAD).is(Items.GOLDEN_HELMET));
                    check("second player: drawn, without GL errors (" + farDrawn() + " drawn)", PortalRenderer.glErrors == 0);
                    check("second player: not on this side (" + here(mc) + ")", here(mc) == 0);
                    picture(mc, "gateways_second_player.png");
                    var far = WorldContextManager.get().secondaries().iterator().next().detachedRenderer();
                    java.util.Set<String> kinds = new java.util.TreeSet<>();
                    far.particles().with(() -> mc.particleEngine.iterateParticles(p -> kinds.add(p.getClass().getSimpleName())));
                    check("effects come over the connection (" + kinds + ", " + far.cracks().size() + " cracked)", kinds.contains("TerrainParticle")
                            && kinds.contains("FlameParticle") && far.cracks().size() == 1);
                    answer(mc, "seen");
                }
            }
            case "strolled" -> {
                if (ticks == 40) {
                    Player seen = inFarWorld();
                    check("second player: walks along on the far side" + off(seen), near(seen, 0.15));
                    answer(mc, "ok");
                }
            }
            case "came" -> {
                if (ticks == 40) {
                    check("second player: gone from the far side", inFarWorld() == null);
                    check("second player: here, once (" + here(mc) + ")", here(mc) == 1);
                    check("second player: where the server has them" + off(find(mc.level)), near(find(mc.level), 0.15));
                    picture(mc, "gateways_second_player_here.png");
                    answer(mc, "ok");
                }
            }
            case "returned" -> {
                if (ticks == 40) {
                    check("second player: gone from this side (" + here(mc) + ")", here(mc) == 0);
                    check("second player: back on the far side" + off(inFarWorld()), near(inFarWorld(), 0.15));
                    answer(mc, "ok");
                }
            }
            case "go" -> {
                if (mc.level.dimension() == Level.OVERWORLD) {
                    mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + 0.2);
                    arrivedAt = -1;
                } else if (arrivedAt < 0) {
                    arrivedAt = ticks;
                } else if (ticks == arrivedAt + 60) {
                    check("walked through on the server without a loading screen (" + loadingScreens + ")",
                            mc.level.dimension() == Level.NETHER && loadingScreens == 0);
                    check("second player: met there, once (" + here(mc) + ")", here(mc) == 1);
                    check("the view back is open (" + GatewayClient.openViewports() + ")", GatewayClient.openViewports() == 1);
                    Vec3 at = mc.player.position();
                    answer(mc, String.format(Locale.ROOT, "there %.3f %.3f %.3f", at.x, at.y, at.z));
                }
            }
            case "left" -> {
                if (ticks == 40) {
                    check("second player: gone after leaving the server (" + here(mc) + ")", here(mc) == 0
                            && mc.getConnection().getOnlinePlayers().size() == 1);
                    answer(mc, "ok");
                }
            }
            case "ride" -> {
                // Paddling over ice, through the gateway and a little on.
                if (ride == null) {
                    var gateway = GatewayClient.known().stream().filter(g -> g.frame().dimension() == Level.NETHER).findFirst().orElse(null);
                    if (gateway != null) {
                        ride = new GatewaySelfTest.Ride(Integer.parseInt(task[2]), gateway.frame(), gateway.target());
                        rodeAt = -1;
                    }
                } else if (ride.riding) {
                    if (ticks < 40) {
                        ride.settled();
                        return;
                    }
                    if (rodeAt < 0 && ride.through && mc.player.getVehicle() != null) {
                        rodeAt = ticks;
                    }
                    mc.options.keyUp.setDown(steers(task[1]) && (rodeAt < 0 || ticks < rodeAt + 3));
                    if (rodeAt >= 0 && ticks == rodeAt + 60) {
                        check("ride, " + task[1] + ": goes on where it was (" + ride.seen() + ")", (steers(task[1]) ? ride.smooth() : ride.smoothForPassenger()) && loadingScreens == 0);
                        ride = null;
                        Vec3 at = mc.player.getRootVehicle().position();
                        answer(mc, String.format(Locale.ROOT, "rode %.3f %.3f %.3f", at.x, at.y, at.z));
                    }
                }
            }
            case "rejoin" -> {
                if (ticks == 40) {
                    mc.level.disconnect();
                    mc.disconnect();
                    check("leaving the server closes the far worlds (" + WorldContextManager.get().secondaries().size() + ")",
                            WorldContextManager.get().secondaries().isEmpty() && GatewayClient.openViewports() == 0);
                    mc.setScreen(new TitleScreen());
                    task = new String[] {"connect"};
                    ticks = 0;
                }
            }
            case "again" -> {
                if (GatewayClient.openViewports() == 1 && chunks() >= 40 && PortalRenderer.portalsDrawn == 1) {
                    check("after joining again the far side is there (" + chunks() + " chunks after " + ticks + " ticks)", true);
                    answer(mc, "ok");
                    task = new String[] {"end"};
                }
            }
            default -> {
            }
        }
    }

    /** Whether the player decides where this one goes. */
    private static boolean steers(String ride) {
        return !ride.startsWith("passenger") && !ride.startsWith("minecart");
    }

    private static int arrivedAt = -1;
    @Nullable
    private static GatewaySelfTest.Ride ride;
    private static int rodeAt;

    @SubscribeEvent
    public static void onFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (ENABLED && ride != null && mc.player != null) {
            ride.frame(mc, event.getPartialTick().getGameTimeDeltaPartialTick(true));
        }
    }

    private static void answer(Minecraft mc, String what) {
        mc.getConnection().sendChat(DedicatedServerTest.PREFIX + what);
        task = new String[] {"wait"};
        ticks = 0;
    }

    @Nullable
    private static RenderWorldContext far() {
        return WorldContextManager.get().secondaries().stream().findFirst().orElse(null);
    }

    private static int chunks() {
        RenderWorldContext far = far();
        return far == null ? 0 : far.level().getChunkSource().getLoadedChunksCount();
    }

    private static int farDrawn() {
        RenderWorldContext far = far();
        return far == null || far.portalRenderer() == null ? 0 : far.portalRenderer().entitiesDrawn;
    }

    @Nullable
    private static Player inFarWorld() {
        RenderWorldContext far = far();
        return far == null ? null : find(far.level());
    }

    @Nullable
    private static Player find(ClientLevel level) {
        for (var entity : level.entitiesForRendering()) {
            if (entity instanceof Player player && player.getName().getString().equals(DedicatedServerTest.SECOND)) {
                return player;
            }
        }
        return null;
    }

    private static int here(Minecraft mc) {
        int count = 0;
        if (mc.level != null) {
            for (var entity : mc.level.entitiesForRendering()) {
                count += entity instanceof Player && entity != mc.player ? 1 : 0;
            }
        }
        return count;
    }

    private static double distance(@Nullable Player player) {
        return player == null ? Double.NaN : player.position().distanceTo(
                new Vec3(Double.parseDouble(task[1]), Double.parseDouble(task[2]), Double.parseDouble(task[3])));
    }

    private static boolean near(@Nullable Player player, double limit) {
        return distance(player) < limit;
    }

    private static String off(@Nullable Player player) {
        return String.format(Locale.ROOT, " (%.3f blocks off)", distance(player));
    }

    private static void picture(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), message -> {
        });
    }

    private static void check(String what, boolean ok) {
        checks++;
        LOGGER.info("[gateways-jointest] {} {}", ok ? "PASS" : "FAIL", what);
        if (!ok) {
            failures.add(what);
        }
    }

    private static void finish(Minecraft mc) {
        done = true;
        LOGGER.info("[gateways-jointest] {}", failures.isEmpty() ? "ALL " + checks + " CHECKS PASSED"
                : failures.size() + " OF " + checks + " CHECKS FAILED: " + failures);
        mc.stop();
    }
}
