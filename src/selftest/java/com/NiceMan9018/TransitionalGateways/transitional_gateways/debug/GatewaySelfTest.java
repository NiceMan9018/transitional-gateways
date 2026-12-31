package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.NiceMan9018.AetherionCore.aetherion_core.chunk.TerrainRenderer;
import com.NiceMan9018.AetherionCore.aetherion_core.debug.TestPacks;
import com.NiceMan9018.AetherionCore.aetherion_core.nativepack.NativePack;
import com.NiceMan9018.AetherionCore.aetherion_core.nativepack.NativePacks;
import com.NiceMan9018.AetherionCore.aetherion_core.portal.PortalRenderer;
import com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager;
import com.NiceMan9018.AetherionCore.aetherion_core.shader.pipeline.PackPipelines;
import com.NiceMan9018.AetherionCore.aetherion_core.world.RenderWorldContext;
import com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.GatewayClient;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.FrameDetector;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.network.GatewayPayloads;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.EntityStreamer;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.EntityTravel;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.GatewayTravel;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.ViewStreamer;
import com.mojang.logging.LogUtils;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Cow;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.Minecart;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.slf4j.Logger;

/**
 * End-to-end check of the whole mod in a real client with its integrated server, enabled with
 * {@code -Dgateways.selftest=true} (the {@code clientSelfTest} run): builds a gateway in the
 * Overworld and one turned 90° in a room carved into the Nether, links them, and checks streaming,
 * drawing, block-change forwarding, walking through, the view back and breaking. Server work runs
 * on the server thread; the client polls for the outcome.
 */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.CLIENT)
public final class GatewaySelfTest {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final boolean ENABLED = Boolean.getBoolean("gateways.selftest");
    private static final int TIMEOUT = 1200;

    /** Render distance 12, the default limit of 8, one more streamed: 19 x 19 chunks. */
    private static final int FULL_VIEW = 11 * 11; // around the exit; beyond that only what shows through the opening is sent

    private enum Step { WAIT_WORLD, BUILD, STREAM, DRAWN, PACK, PACK_OFF, BLOCK_UPDATE, CROSSING, TRIDENTS, WALK, ARRIVED, LEFTOVERS, VIEW_BACK, RIDE, BREAK, SAME_DIMENSION, SKY_THROUGH, SKY_REAL, SEVERAL, SEVERAL_PACK, REAL_PACKS, MOBS, SEVERAL_WALK, SEVERAL_THERE, DONE }

    private static Step step = Step.WAIT_WORLD;
    private static int ticks;
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    @Nullable
    private static CompletableFuture<?> pending;

    // Layout, decided on the server thread in BUILD.
    private static volatile GatewayFrame frameA;
    private static volatile GatewayFrame frameB;
    private static final BlockPos MARKER = new BlockPos(4, 67, 0);
    private static long travelsAtStart;
    @Nullable
    private static net.minecraft.client.multiplayer.ClientLevel netherBefore;
    private static int promotionsBefore;
    private static boolean countingFar;
    /** Once more at the end, short of video memory: a pack with a pipeline for every view. */
    private static int lowMemoryPack = -1;
    private static int farReadyAt, farDrawnBefore, framesBefore;

    private static int farDrawn() {
        return PackPipelines.farWorldsDrawn + com.NiceMan9018.AetherionCore.aetherion_core.nativepack.NativePacks.farWorldsDrawn;
    }

    /** Real shader packs to try as well, and the one on now. */
    private static final List<String> realPacks = new ArrayList<>();
    private static int realPack;
    private static int packAt;
    private static final int MOBS_PER_ROOM = 66;
    private static double tickMillisBefore;
    private static final java.util.Set<UUID> mobsSeen = new java.util.HashSet<>();
    private static long streamNanosBefore;
    private static int framesAtPack;
    /** Where the player was, by their own client, in the last tick before the server took them across. */
    private static Vec3 walkedTo = Vec3.ZERO;
    private static float walkedYaw;
    private static int ticksPastSurface;
    // The change of worlds as the player sees it: no loading screen, and the first frame like the one before.
    private static int loadingScreens;
    private static int keptMeshesBefore;
    @Nullable
    private static com.mojang.blaze3d.platform.NativeImage lastFrame;
    @Nullable
    private static com.mojang.blaze3d.platform.NativeImage firstFrame;
    private static long lastFrameAt;
    private static double swapMillis;
    private static int lastSelected;
    private static Vec3 lastCamera = Vec3.ZERO;
    private static Vec3 firstCamera = Vec3.ZERO;
    private static int glErrorsAtPack;
    private static volatile Cow cow;
    private static volatile ItemEntity item;
    private static volatile ArmorStand stand;
    private static volatile int entitiesAddedAt;
    private static volatile GatewayFrame frameD;
    private static volatile Vec3 skyFrom;
    private static int skyAt;
    private static final GatewayFrame[] severalFrames = new GatewayFrame[3];
    @Nullable
    private static RenderWorldContext thirdRoom;
    private static int savedRenderDistance;
    private static final List<com.mojang.blaze3d.platform.NativeImage> skyPictures = new ArrayList<>();
    private static List<Entity> ghostsBefore = List.of();
    private static volatile Pig pig;
    private static volatile Minecart cart;
    private static volatile ArmorStand rider;
    private static volatile ItemEntity thrown;
    private static volatile Arrow arrow;
    private static volatile Arrow blockedArrow;
    private static volatile UUID plainTrident;
    private static volatile Vec3 startedAt = Vec3.ZERO;
    private static volatile UUID loyalTrident;
    private static final List<UUID> crossers = new ArrayList<>();
    private static long crossedAtStart;

    private GatewaySelfTest() {
    }

    /**
     * Under Aetherion's gbuffers test pack: the far side is drawn by the pack's gbuffers_terrain
     * (colortex5 marker 1) with the far side's own cameraPosition (colortex8), the dimension flag
     * marks it, and the player's side keeps the player's camera.
     */
    private static void verifyPack(Minecraft mc) {
        check("pack: portal drawn under the pack (last frame: " + PortalRenderer.portalsDrawn + ")",
                PortalRenderer.portalsDrawn == 1);
        check("pack: far entities drawn (" + farEntitiesDrawn() + ")", farEntitiesDrawn() >= 3);
        check("pack: geometry programs compiled " + PackPipelines.geometryFailures(), PackPipelines.geometryFailures().isEmpty());
        check("pack: no GL errors (" + (PackPipelines.glErrors - glErrorsAtPack) + ")", PackPipelines.glErrors == glErrorsAtPack);
        int[] flags = PackPipelines.readFlag();
        PackPipelines.TargetImage markers = PackPipelines.readTarget(5);
        PackPipelines.TargetImage cameras = PackPipelines.readTarget(8);
        if (flags == null || markers == null || cameras == null) {
            fail("pack: flag, colortex5 and colortex8 read back");
            return;
        }
        Vec3 eye = mc.gameRenderer.getMainCamera().getPosition();
        int flagged = 0, farTerrain = 0, farCamera = 0, nearTerrain = 0, nearCamera = 0;
        float[] m = markers.data();
        float[] c = cameras.data();
        for (int p = 0; p < flags.length && p * 4 < m.length; p++) {
            int i = p * 4;
            boolean terrain = m[i + 1] == 1.0F && c[i + 3] == 1.0F;
            boolean playersCamera = Math.abs(c[i] - eye.x) < 0.05 && Math.abs(c[i + 1] - eye.y) < 0.05
                    && Math.abs(c[i + 2] - eye.z) < 0.05;
            if (flags[p] != 0) {
                flagged++;
                if (terrain) {
                    farTerrain++;
                    farCamera += playersCamera ? 0 : 1;
                }
            } else if (terrain) {
                nearTerrain++;
                nearCamera += playersCamera ? 1 : 0;
            }
        }
        check("pack: dimension flag marks the far side (" + flagged + " pixels)", flagged > 1000);
        check("pack: far side drawn by gbuffers_terrain with its own camera (" + farCamera + " of " + farTerrain
                + " terrain pixels)", farTerrain > 500 && farCamera == farTerrain);
        check("pack: the player's side keeps the player's camera (" + nearCamera + " of " + nearTerrain + ")",
                nearTerrain > 500 && nearCamera == nearTerrain);
        Screenshot.grab(mc.gameDirectory, "gateways_pack.png", mc.getMainRenderTarget(), msg -> {
        });
    }

    @SubscribeEvent
    public static void onScreen(net.neoforged.neoforge.client.event.ScreenEvent.Opening event) {
        if (ENABLED && (step == Step.WALK || step == Step.ARRIVED || step == Step.SEVERAL_WALK)
                && event.getNewScreen() instanceof net.minecraft.client.gui.screens.ReceivingLevelScreen) {
            loadingScreens++;
        }
    }

    @SubscribeEvent
    public static void onFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (ENABLED && ride != null && mc.player != null) {
            ride.frame(mc, event.getPartialTick().getGameTimeDeltaPartialTick(true));
        }
        if (!ENABLED || mc.level == null || firstFrame != null || step != Step.WALK && step != Step.ARRIVED) {
            return;
        }
        long now = System.nanoTime();
        if (mc.level.dimension() == Level.NETHER) {
            swapMillis = (now - lastFrameAt) / 1.0E6;
            firstFrame = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            firstCamera = mc.gameRenderer.getMainCamera().getPosition();
            check("seamless: the hotbar is there in the first frame", !mc.player.getInventory().isEmpty()
                    && mc.player.getInventory().selected == lastSelected);
        } else if (mc.player.getZ() > frameA.center().z - 0.5) {
            if (lastFrame != null) {
                lastFrame.close();
            }
            lastFrame = Screenshot.takeScreenshot(mc.getMainRenderTarget());
            lastCamera = mc.gameRenderer.getMainCamera().getPosition();
            lastSelected = mc.player.getInventory().selected;
        }
        lastFrameAt = System.nanoTime();
    }

    /** Before and after the change of worlds, kept to look at. */
    private static void checkSwapFrames(Minecraft mc) {
        if (lastFrame == null || firstFrame == null) {
            fail("seamless: frames on both sides of the change");
            return;
        }
        try {
            java.nio.file.Path folder = mc.gameDirectory.toPath().resolve("screenshots");
            lastFrame.writeToFile(folder.resolve("gateways_swap_before.png"));
            firstFrame.writeToFile(folder.resolve("gateways_swap_after.png"));
        } catch (java.io.IOException e) {
            LOGGER.warn("[gateways-selftest] pictures not saved", e);
        }
        double off = blurredDifference(lastFrame, firstFrame);
        check(String.format("seamless: the first frame looks like the last one (off by %.1f of 255, %.0f ms between them)", off, swapMillis), off < 12.0);
        double step = GatewayTransform.between(frameA, frameB).position(lastCamera).distanceTo(firstCamera);
        // Walking goes on between the two frames, by 0.25 blocks a tick.
        check(String.format("seamless: the camera moves on without a jump (%.2f blocks in %.0f ms)", step, swapMillis),
                step < 0.25 * swapMillis / 50.0 + 0.1);
        check(String.format("seamless: no hitch (%.0f ms from frame to frame)", swapMillis), swapMillis < 60.0); // 77 to 108 before, about 20 now
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        if (!ENABLED || step == Step.DONE) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (pending != null) {
            if (!pending.isDone()) {
                return;
            }
            try {
                pending.join();
            } catch (RuntimeException e) {
                LOGGER.error("[gateways-selftest] server step failed", e);
                fail("server step in " + step + " ran (" + e + ")");
                finish(mc);
                return;
            }
            pending = null;
        }
        ticks++;
        try {
            switch (step) {
                case WAIT_WORLD -> {
                    if (mc.level != null && mc.player != null && server != null && ticks > 60) {
                        codecChecks(mc);
                        TestLag.install(mc.getConnection().getConnection());
                        pending = server.submit(() -> build(server));
                        next(Step.BUILD);
                    }
                }
                case BUILD -> {
                    check("gateway pair linked", GatewayData.get(server).all().size() == 2);
                    check("Video Settings: Aetherion shows its page for portals with this mod",
                            com.NiceMan9018.AetherionCore.aetherion_core.client.gui.options.VideoOptionPages.portalsPossible.getAsBoolean());
                    mc.player.setYRot(0.0F);
                    mc.player.setXRot(0.0F);
                    next(Step.STREAM);
                }
                case STREAM -> {
                    RenderWorldContext nether = secondary(Level.NETHER);
                    int chunks = nether == null ? 0 : nether.level().getChunkSource().getLoadedChunksCount();
                    if (ticks % 40 == 0) {
                        LOGGER.info("[gateways-selftest] stream: tick {}, far chunks {}, player's {}", ticks, chunks,
                                mc.level.getChunkSource().getLoadedChunksCount());
                    }
                    if (GatewayClient.openViewports() == 1 && chunks >= FULL_VIEW) {
                        check("server streamed chunks", ViewStreamer.chunksSent >= FULL_VIEW);
                        check("client received chunks", GatewayClient.chunksReceived() >= FULL_VIEW);
                        check("streamed level has the far room", nether.level().getBlockState(new BlockPos(0, 63, 0))
                                .is(GatewayBlocks.GATEWAY_FRAME.get()));
                        pending = server.submit(() -> addEntities(server));
                        next(Step.DRAWN);
                    } else if (ticks > TIMEOUT) {
                        fail("far side streamed within " + TIMEOUT + " ticks (viewports " + GatewayClient.openViewports()
                                + ", chunks " + chunks + ", sent " + ViewStreamer.chunksSent + ")");
                        finish(mc);
                    }
                }
                case DRAWN -> {
                    if (ticks == 100) {
                        check("portal drawn (last frame: " + PortalRenderer.portalsDrawn + ")", PortalRenderer.portalsDrawn == 1);
                        check("no GL errors while drawing", PortalRenderer.glErrors == 0);
                        checkEntities();
                        Screenshot.grab(mc.gameDirectory, "gateways_view.png", mc.getMainRenderTarget(), m -> {
                        });
                        next(Step.PACK);
                    }
                }
                case PACK -> {
                    // Aetherion Phase 5.1: the gateway's far side under a shader pack that draws the world.
                    if (ticks == 1) {
                        try {
                            String name = TestPacks.installGbuffers();
                            framesAtPack = PackPipelines.framesRun;
                            glErrorsAtPack = PackPipelines.glErrors;
                            ShaderPackManager.select(name, message -> LOGGER.info("[gateways-selftest] {}", message));
                        } catch (java.io.IOException e) {
                            fail("Aetherion's test pack installed (" + e + ")");
                            next(Step.PACK_OFF);
                        }
                    } else if (ticks >= 120 && ShaderPackManager.current() != null && PackPipelines.framesRun >= framesAtPack + 60) {
                        verifyPack(mc);
                        ShaderPackManager.disable();
                        next(Step.PACK_OFF);
                    } else if (ticks > 400) {
                        fail("shader pack running within 400 ticks");
                        ShaderPackManager.disable();
                        next(Step.PACK_OFF);
                    }
                }
                case PACK_OFF -> {
                    // Late enough that a level without players would have stopped ticking its entities (300 ticks).
                    if (ticks >= 40 && server.getTickCount() - entitiesAddedAt >= 380) {
                        check("portal drawn again with the pack off (last frame: " + PortalRenderer.portalsDrawn + ")",
                                PortalRenderer.portalsDrawn == 1);
                        pending = server.submit(() -> {
                            server.getLevel(Level.NETHER).setBlock(MARKER, Blocks.DIAMOND_BLOCK.defaultBlockState(), Block.UPDATE_ALL);
                            cow.moveTo(4.5, 64.0, 1.2, 180.0F, 0.0F);
                            cow.hurt(cow.damageSources().generic(), 1.0F);
                            stand.discard();
                        });
                        next(Step.BLOCK_UPDATE);
                    }
                }
                case BLOCK_UPDATE -> {
                    RenderWorldContext nether = secondary(Level.NETHER);
                    Entity farCow = nether == null ? null : nether.level().getEntity(cow.getId());
                    if (nether != null && nether.level().getBlockState(MARKER).is(Blocks.DIAMOND_BLOCK)
                            && farCow != null && Math.abs(farCow.getZ() - 1.2) < 0.05) {
                        check("entities: a move reached the far side", true);
                        check("entities: a hit reached the far side (health " + ((LivingEntity) farCow).getHealth() + ")",
                                ((LivingEntity) farCow).getHealth() < ((LivingEntity) farCow).getMaxHealth());
                        check("entities: a removed one is gone there", nether.level().getEntity(stand.getId()) == null);
                        int age = server.getTickCount() - entitiesAddedAt;
                        check("entities: the empty far dimension keeps ticking them (" + cow.tickCount + " of " + age + " ticks)",
                                age > 320 && cow.tickCount > age - 40);
                        check("block change reached the far side within 40 ticks", ticks <= 40);
                        check("block update counted", GatewayClient.blockUpdatesReceived() > 0);
                        travelsAtStart = GatewayTravel.travels;
                        netherBefore = nether.level();
                        promotionsBefore = WorldContextManager.promotions;
                        keptMeshesBefore = TerrainRenderer.handOvers;
                        pending = server.submit(() -> sendAcross(server));
                        next(Step.CROSSING);
                    } else if (ticks > 200) {
                        fail("block change forwarded (sent " + ViewStreamer.blockUpdatesSent + ")");
                        travelsAtStart = GatewayTravel.travels;
                        next(Step.WALK);
                    }
                }
                case CROSSING -> {
                    // A push each tick, as a mob walking or a cart rolling; the item and the arrow fly by themselves.
                    if (ticks <= 40) {
                        server.execute(() -> {
                            if (server.getLevel(Level.NETHER).getEntity(pig.getUUID()) instanceof Pig arrived) {
                                arrived.setNoAi(true); // a new pig, with all its goals: it would stroll back
                            }
                            for (Entity entity : List.of(pig, cart)) {
                                if (!entity.isRemoved()) {
                                    entity.setDeltaMovement(0.0, entity.getDeltaMovement().y, 0.3);
                                }
                            }
                        });
                    } else if (ticks == 80) {
                        pending = server.submit(() -> checkCrossing(server));
                    } else if (ticks > 80) {
                        RenderWorldContext nether = secondary(Level.NETHER);
                        int seen = 0;
                        for (Entity entity : nether == null ? List.<Entity>of() : nether.level().entitiesForRendering()) {
                            seen += crossers.contains(entity.getUUID()) ? 1 : 0;
                        }
                        check("crossing: all of them are seen on the far side (" + seen + " of " + crossers.size() + ")", seen == crossers.size());
                        pending = server.submit(() -> {
                            // Out of the way: a cart in the opening pushes the player back.
                            for (UUID id : crossers) {
                                Entity entity = server.getLevel(Level.NETHER).getEntity(id);
                                if (entity != null) {
                                    entity.discard();
                                }
                            }
                        });
                        travelsAtStart = GatewayTravel.travels;
                        next(Step.TRIDENTS);
                    }
                }
                case TRIDENTS -> {
                    if (ticks == 5) {
                        pending = server.submit(() -> {
                            plainTrident = throwTrident(server, -0.2, 0);
                            loyalTrident = throwTrident(server, 0.3, 3);
                        });
                    } else if (ticks == 120) {
                        pending = server.submit(() -> {
                            ServerLevel nether = server.getLevel(Level.NETHER);
                            Entity far = nether.getEntity(plainTrident);
                            check("trident: flew on into the far wall (" + at(far) + ")", far != null && Math.abs(far.getX() - 6.0) < 0.3);
                            if (far != null) {
                                far.discard();
                            }
                            check("trident: the loyal one came back through (there " + at(nether.getEntity(loyalTrident)) + ", here "
                                    + at(server.overworld().getEntity(loyalTrident)) + ")", takeTridents(server) == 1);
                            // The wall from sendAcross: WALK sets the player's place, so with lag it would step into it.
                            fill(server.overworld(), frameA.min().offset(-1, 0, 2), frameA.min().offset(3, 5, 2), Blocks.AIR.defaultBlockState());
                        });
                    } else if (ticks > 120) {
                        travelsAtStart = GatewayTravel.travels;
                        next(Step.WALK);
                    }
                }
                case WALK -> {
                    // Step forward (+Z) a bit each tick, as walking would; the server sees the crossing.
                    if (mc.level.dimension() == Level.OVERWORLD) {
                        mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + 0.25);
                        if (mc.player.getZ() > frameA.center().z) {
                            mc.player.setYRot(mc.player.getYRot() + 2.0F); // turning meanwhile
                            if (++ticksPastSurface == 3) {
                                Screenshot.grab(mc.gameDirectory, "gateways_waiting.png", mc.getMainRenderTarget(), m -> {
                                });
                            }
                        }
                        walkedTo = mc.player.position();
                        walkedYaw = mc.player.getYRot();
                    }
                    if (GatewayTravel.travels > travelsAtStart && mc.level.dimension() == Level.NETHER) {
                        check("fast swap: the streamed Nether level became the player's world",
                                mc.level == netherBefore && WorldContextManager.promotions == promotionsBefore + 1);
                        GatewayTransform through = GatewayTransform.between(frameA, frameB);
                        double pulled = mc.player.position().distanceTo(through.position(walkedTo));
                        float turned = Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - through.yaw(walkedYaw)));
                        check(String.format("crossing carries on where the player is (off by %.2f blocks, %.1f degrees, after %d ticks past the surface)",
                                pulled, turned, ticksPastSurface), pulled < 0.4 && turned < 0.5F);
                        int kept = mc.level.getChunkSource().getLoadedChunksCount();
                        check("fast swap: chunks there on arrival (" + kept + ")", kept >= 49);
                        check("fast swap: the player's chunk is loaded on arrival",
                                mc.level.getChunkSource().hasChunk(mc.player.chunkPosition().x, mc.player.chunkPosition().z));
                        next(Step.ARRIVED);
                    } else if (ticks > 400) {
                        fail("walked through within 400 ticks (dimension " + mc.level.dimension().location()
                                + ", travels " + GatewayTravel.travels + ")");
                        finish(mc);
                    }
                }
                case ARRIVED -> {
                    if (ticks < 20 && firstFrame != null) {
                        mc.player.setYRot(-90.0F); // WALK turned a little
                    }
                    if (ticks == 20) {
                        check("seamless: no loading screen (" + loadingScreens + ")", loadingScreens == 0 && WorldContextManager.seamlessArrivals == 1);
                        check("seamless: the meshes were kept", TerrainRenderer.handOvers == keptMeshesBefore + 1);
                        checkSwapFrames(mc);
                        Vec3 expected = GatewayTransform.between(frameA, frameB).position(frameA.center());
                        Vec3 at = mc.player.position();
                        check("arrived beside the partner gateway (" + fmt(at) + ")",
                                Math.abs(at.x - expected.x) < 2.0 + 0.25 * ticksPastSurface && Math.abs(at.z - expected.z) < 2.0
                                        && at.y >= frameB.min().getY() - 0.5 && at.y < frameB.min().getY() + 2);
                        // Facing +Z went in; the partner's surface faces +X, so the player now faces +X (yaw −90).
                        float yaw = net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot());
                        check("facing carried through (yaw " + yaw + ")", Math.abs(yaw + 90.0F) < 5.0F);
                        // Turn round and step back to look at the gateway just come out of.
                        mc.player.setPos(at.x + 3.0, at.y, at.z);
                        mc.player.setYRot(90.0F);
                        mc.player.setXRot(0.0F);
                        next(Step.LEFTOVERS);
                    }
                }
                case LEFTOVERS -> {
                    if (ticks == 100) {
                        ghostsBefore = ghosts(server, mc);
                    } else if (ticks == 120) {
                        // One the server removed a moment ago is no ghost: it has to be there a second later too.
                        List<Entity> ghosts = ghosts(server, mc);
                        LOGGER.info("[gateways-selftest] ghosts {} then {}", ghostsBefore, ghosts);
                        ghosts.retainAll(ghostsBefore);
                        int cows = 0;
                        for (Entity entity : mc.level.entitiesForRendering()) {
                            cows += entity.getUUID().equals(cow.getUUID()) ? 1 : 0;
                        }
                        check("entities: after arriving the cow is there once (" + cows + ")", cows == 1);
                        check("entities: none left that the server does not have (" + ghosts + ")", ghosts.isEmpty());
                        check("entities: no view watches the Nether any more", !EntityStreamer.watches(cow));
                        next(Step.VIEW_BACK);
                    }
                }
                case VIEW_BACK -> {
                    RenderWorldContext overworld = secondary(Level.OVERWORLD);
                    boolean nether = secondary(Level.NETHER) != null;
                    int chunks = overworld == null ? 0 : overworld.level().getChunkSource().getLoadedChunksCount();
                    if (overworld != null && chunks >= FULL_VIEW && ticks > 60) {
                        check("old far side closed after arriving", !nether);
                        check("view back into the Overworld streamed", true);
                        Screenshot.grab(mc.gameDirectory, "gateways_view_back.png", mc.getMainRenderTarget(), m -> {
                        });
                        next(Step.RIDE);
                    } else if (ticks > TIMEOUT) {
                        fail("view back streamed within " + TIMEOUT + " ticks (overworld secondary " + (overworld != null)
                                + ", chunks " + chunks + ")");
                        next(Step.BREAK);
                    }
                }
                case RIDE -> {
                    // A boat, as its driver's client decides where it is.
                    if (ticks == 40) {
                        check("view back drawn (last frame: " + PortalRenderer.portalsDrawn + ")", PortalRenderer.portalsDrawn == 1);
                        pending = server.submit(() -> {
                            ServerLevel nether = server.getLevel(Level.NETHER);
                            nether.getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(-6, 63, -6, 7, 77, 7),
                                    entity -> !(entity instanceof ServerPlayer)).forEach(Entity::discard);
                            board(server, nether, new Vec3(3.0, 64.0, 0.5), 90.0F);
                            ride = new Ride(boarded, frameB, frameA);
                        });
                    } else if (ticks > 60 && ticks <= 100 && mc.level.dimension() == Level.NETHER && mc.player.getVehicle() != null) {
                        mc.player.getVehicle().setDeltaMovement(-0.25, 0.0, 0.0);
                    } else if (ticks == 160) {
                        Vec3 a = frameA.center();
                        checkRide(server, mc, "ride", Level.OVERWORLD, at -> at.z < a.z && at.z > a.z - 6.0 && Math.abs(at.x - a.x) < 1.0, 180.0F);
                        next(Step.BREAK);
                    }
                }
                case BREAK -> {
                    if (ticks == 37) {
                        pending = server.submit(() -> {
                            loyalTrident = throwTrident(server, 0.0, 3);
                        });
                    } else if (ticks == 40) {
                        BlockPos ring = frameB.min().below();
                        pending = server.submit(() -> {
                            ServerLevel nether = server.getLevel(Level.NETHER);
                            nether.setBlock(frameB.min(), Blocks.RAIL.defaultBlockState(), Block.UPDATE_ALL);
                            boolean rail = GatewayData.get(server).all().size() == 2 && nether.getBlockState(frameB.min()).is(Blocks.RAIL);
                            nether.setBlock(frameB.min(), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                            check("a rail can lie in the opening", rail && GatewayData.get(server).all().size() == 2);
                            nether.setBlock(ring, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        });
                    } else if (ticks == 80) {
                        pending = server.submit(() -> {
                            ServerLevel nether = server.getLevel(Level.NETHER);
                            List<ItemEntity> dropped = nether.getEntitiesOfClass(ItemEntity.class,
                                    new net.minecraft.world.phys.AABB(frameB.min()).inflate(16.0), entity -> entity.getItem().is(Items.TRIDENT));
                            check("trident: without a way back the loyal one drops as an item (" + dropped.size() + ", " + at(nether.getEntity(loyalTrident)) + ")",
                                    dropped.size() == 1 && nether.getEntity(loyalTrident) == null);
                            dropped.forEach(Entity::discard);
                        });
                    } else if (ticks > 80) {
                        CompletableFuture<Integer> count = server.submit(() -> GatewayData.get(server).all().size());
                        check("breaking a frame removes both ends", count.join() == 0);
                        pending = server.submit(() -> buildSameDimension(server));
                        next(Step.SAME_DIMENSION);
                    }
                }
                case SAME_DIMENSION -> {
                    if (ticks > 20 && ticks <= 60 && mc.player.getVehicle() != null && mc.player.getZ() > frameD.center().z + 1.6) {
                        mc.player.getVehicle().setDeltaMovement(0.0, 0.0, 0.25);
                    } else if (ticks == 120) {
                        Vec3 d = frameD.center();
                        checkRide(server, mc, "same dimension", Level.OVERWORLD, at -> at.x > d.x && at.x < d.x + 6.0 && Math.abs(at.z - d.z) < 1.0, -90.0F);
                        pending = server.submit(() -> {
                            check("same dimension: the loyal trident came back (" + at(server.overworld().getEntity(loyalTrident)) + ")", takeTridents(server) == 1);
                            Entity flown = server.overworld().getEntity(arrow.getUUID());
                            check("same dimension: the arrow went through and on into the wall there (" + at(flown) + ")",
                                    flown != null && Math.abs(flown.getX() - (d.x + 6.5)) < 0.4 && Math.abs(flown.getZ() - d.z) < 1.0);
                        });
                    } else if (ticks > 120) {
                        pending = server.submit(() -> {
                            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
                            Entity boat = player.getVehicle();
                            player.stopRiding();
                            if (boat != null) {
                                boat.discard();
                            }
                            BlockPos p = frameA.min().offset(1, 0, -5);
                            fill(server.overworld(), p.offset(3, 0, -2), p.offset(3, 5, 2), Blocks.AIR.defaultBlockState());
                            skyFrom = frameA.center().add(0.0, -frameA.height() / 2.0, -1.2);
                            player.teleportTo(server.overworld(), skyFrom.x, skyFrom.y, skyFrom.z, 0.0F, -20.0F);
                            server.overworld().setDayTime(1500);
                        });
                        mc.options.hideGui = true;
                        savedRenderDistance = mc.options.renderDistance().get();
                        mc.options.renderDistance().set(8); // the same fog with and without the gateway
                        next(Step.SKY_THROUGH);
                    }
                }
                case SKY_THROUGH -> {
                    // East, where the sun and the moon come up, through the gateway; then the same view without one.
                    RenderWorldContext far = secondary(Level.OVERWORLD);
                    int chunks = far == null ? 0 : far.level().getChunkSource().getLoadedChunksCount();
                    if (skyPictures.isEmpty()) {
                        if (ticks > 100 && chunks >= FULL_VIEW) {
                            check("sky: a view within one dimension is drawn", PortalRenderer.portalsDrawn == 1);
                            skyPicture(mc, "gateways_sky_day_through.png");
                            pending = server.submit(() -> server.overworld().setDayTime(14000));
                            skyAt = ticks + 60;
                        } else if (ticks > TIMEOUT) {
                            fail("sky: view within one dimension streamed (chunks " + chunks + ")");
                            finish(mc);
                        }
                    } else if (ticks >= skyAt) {
                        skyPicture(mc, "gateways_sky_night_through.png");
                        pending = server.submit(() -> {
                            Vec3 to = GatewayTransform.between(frameA, frameD).position(skyFrom);
                            // Leave the kept test world as it was found: no frames, no boats.
                            for (GatewayFrame frame : List.of(frameA, frameD)) {
                                frame.border().forEach(pos -> server.overworld().setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
                            }
                            server.getPlayerList().getPlayers().get(0).stopRiding();
                            server.overworld().getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(frameA.min()).inflate(32.0),
                                    entity -> !(entity instanceof ServerPlayer)).forEach(Entity::discard);
                            server.getPlayerList().getPlayers().get(0).teleportTo(server.overworld(), to.x, to.y, to.z, -90.0F, -20.0F);
                            server.overworld().setDayTime(14000);
                        });
                        next(Step.SKY_REAL);
                    }
                }
                case SKY_REAL -> {
                    if (ticks == 60) {
                        skyPicture(mc, "gateways_sky_night_real.png");
                        pending = server.submit(() -> server.overworld().setDayTime(1500));
                    } else if (ticks == 120) {
                        skyPicture(mc, "gateways_sky_day_real.png");
                        double day = difference(skyPictures.get(0), skyPictures.get(3));
                        double night = difference(skyPictures.get(1), skyPictures.get(2));
                        double control = difference(skyPictures.get(0), skyPictures.get(2));
                        check(String.format("sky: as without a gateway, by day (mean difference %.2f of 255), day against night %.1f", day, control),
                                day < 6.0 && control > 30.0);
                        check(String.format("sky: as without a gateway, by night (%.2f)", night), night < 6.0);
                        skyPictures.forEach(com.mojang.blaze3d.platform.NativeImage::close);
                        mc.options.renderDistance().set(savedRenderDistance);
                        pending = server.submit(() -> buildSeveral(server));
                        next(Step.SEVERAL);
                    }
                }
                case SEVERAL -> {
                    // Three gateways next to each other into the Nether, to rooms 400 blocks apart.
                    int full = 0;
                    for (RenderWorldContext context : WorldContextManager.get().secondaries()) {
                        full += context.level().getChunkSource().getLoadedChunksCount() >= FULL_VIEW ? 1 : 0;
                    }
                    if (ticks > 60 && full == 3) {
                        if (skyAt == 0) {
                            skyAt = ticks + 140;
                            LOGGER.info("[gateways-selftest] three views full after {} ticks", ticks);
                        } else if (ticks >= skyAt) {
                            checkSeveral(mc, "several");
                            try {
                                String name = TestPacks.installGbuffers();
                                framesAtPack = PackPipelines.framesRun;
                                ShaderPackManager.select(name, message -> LOGGER.info("[gateways-selftest] {}", message));
                            } catch (java.io.IOException e) {
                                fail("several: Aetherion's test pack installed (" + e + ")");
                            }
                            next(Step.SEVERAL_PACK);
                        }
                    } else if (ticks > TIMEOUT) {
                        fail("several: three views full within " + TIMEOUT + " ticks (" + full + ", open " + GatewayClient.openViewports() + ")");
                        finish(mc);
                    }
                }
                case SEVERAL_PACK -> {
                    if (ticks == 240) {
                        check("several: the test pack runs", ShaderPackManager.current() != null && PackPipelines.framesRun >= framesAtPack + 60);
                        checkSeveral(mc, "several under a pack");
                        ShaderPackManager.disable();
                    } else if (ticks == 280) {
                        installRealPacks(mc);
                        realPack = -1;
                        next(Step.REAL_PACKS);
                    }
                }
                case REAL_PACKS -> {
                    if (realPack >= 0 && ticks >= packAt + 200 && !countingFar && (ticks > packAt + 1800 || WorldContextManager.get().secondaries().stream()
                            .noneMatch(context -> PackPipelines.farPending(context.level())))) {
                        countingFar = true; // every view that gets the pack's look of its own has it now
                        farReadyAt = ticks;
                        farDrawnBefore = farDrawn();
                        framesBefore = packFrames();
                    }
                    if (realPack < 0 || countingFar && ticks == farReadyAt + 60) {
                        countingFar = false;
                        if (realPack >= 0) {
                            String name = "real pack " + realPack;
                            double own = (farDrawn() - farDrawnBefore) / (double) Math.max(1, packFrames() - framesBefore);
                            long free = com.NiceMan9018.AetherionCore.aetherion_core.shader.pipeline.VideoMemory.availableBytes();
                            LOGGER.info("[gateways-selftest] {}: ready after {} ticks, {} worlds a frame with their own look, {} MiB of video memory free",
                                    name, farReadyAt - packAt, String.format("%.2f", own), free >> 20);
                            if (realPack == lowMemoryPack) {
                                check(String.format("%s: short of video memory, one of the three has it (%.2f a frame)", name, own), own > 0.9 && own < 1.1);
                                com.NiceMan9018.AetherionCore.aetherion_core.shader.pipeline.VideoMemory.availableOverrideForTest = -1L;
                            } else {
                                check(String.format("%s: each of the three has its own dimension's look (%.2f a frame)", name, own), own > 2.9);
                            }
                            LOGGER.info("[gateways-selftest] {} is {}: {} fps", name, realPacks.get(realPack), mc.getFps());
                            check(name + ": runs", packRuns() && packFrames() >= framesAtPack + 60);
                            check(name + ": three gateways drawn (" + PortalRenderer.portalsDrawn + ")", PortalRenderer.portalsDrawn == 3);
                            check(name + ": programs compiled " + PackPipelines.geometryFailures(), PackPipelines.geometryFailures().isEmpty());
                            check(name + ": no GL errors", packErrors() == glErrorsAtPack && PortalRenderer.glErrors == 0);
                            Screenshot.grab(mc.gameDirectory, "gateways_real_pack_" + realPack + ".png", mc.getMainRenderTarget(), m -> {
                            });
                        }
                        if (++realPack < realPacks.size()) {
                            packAt = ticks;
                            if (realPack == lowMemoryPack) { // enough for one more pipeline, not for a further one of the same dimension
                                com.NiceMan9018.AetherionCore.aetherion_core.shader.pipeline.VideoMemory.availableOverrideForTest = 900L << 20;
                            }
                            framesAtPack = packFrames();
                            glErrorsAtPack = packErrors();
                            ShaderPackManager.select(realPacks.get(realPack), message -> LOGGER.info("[gateways-selftest] {}", message));
                        } else {
                            ShaderPackManager.disable();
                            next(Step.MOBS);
                        }
                    }
                }
                case MOBS -> {
                    if (ticks == 160) {
                        LOGGER.info("[gateways-selftest] mobs: {} fps before", mc.getFps());
                        tickMillisBefore = server.getAverageTickTimeNanos() / 1.0E6;
                        pending = server.submit(() -> {
                            removeMobs(server);
                            ServerLevel nether = server.getLevel(Level.NETHER);
                            for (int i = 0; i < 3 * MOBS_PER_ROOM; i++) {
                                Cow mob = net.minecraft.world.entity.EntityType.COW.create(nether);
                                mob.moveTo(400 * (i % 3) + 2.0 + i / 3 % 3, 64.0, -2.0 + i / 9 % 5, i * 37 % 360, 0.0F);
                                mob.setInvulnerable(true);
                                mob.addTag("gateways_selftest");
                                nether.addFreshEntity(mob);
                            }
                        });
                    } else if (ticks == 200) {
                        streamNanosBefore = ViewStreamer.nanos;
                    } else if (ticks == 280) {
                        // One on its way across may be on neither side for a moment: looked for twice.
                        mc.level.entitiesForRendering().forEach(GatewaySelfTest::sawMob);
                        WorldContextManager.get().secondaries().forEach(context -> context.level().entitiesForRendering().forEach(GatewaySelfTest::sawMob));
                    } else if (ticks == 300) {
                        mc.level.entitiesForRendering().forEach(GatewaySelfTest::sawMob);
                        WorldContextManager.get().secondaries().forEach(context -> context.level().entitiesForRendering().forEach(GatewaySelfTest::sawMob));
                        int seen = 0;
                        for (RenderWorldContext context : WorldContextManager.get().secondaries()) {
                            for (Entity entity : context.level().entitiesForRendering()) {
                                seen += entity instanceof Cow ? 1 : 0;
                            }
                        }
                        int here = 0; // the crowd pushes some of its own through the gateways
                        for (Entity entity : mc.level.entitiesForRendering()) {
                            here += entity instanceof Cow ? 1 : 0;
                        }
                        LOGGER.info(String.format("[gateways-selftest] mobs: %d fps with, server tick %.2f ms before and %.2f with, %.2f ms of it all streaming",
                                mc.getFps(), tickMillisBefore, server.getAverageTickTimeNanos() / 1.0E6, (ViewStreamer.nanos - streamNanosBefore) / 100 / 1.0E6));
                        check("mobs: none twice (" + seen + " there, " + here + " came through, " + mobsSeen.size() + " in all)",
                                seen > 0 && seen + here <= 3 * MOBS_PER_ROOM && mobsSeen.size() <= 3 * MOBS_PER_ROOM);
                        int lost = server.submit(() -> {
                            int onServer = 0;
                            int missing = 0;
                            for (ServerLevel level : server.getAllLevels()) {
                                for (Entity entity : level.getAllEntities()) {
                                    if (entity instanceof Cow) {
                                        onServer++;
                                        if (!mobsSeen.contains(entity.getUUID())) {
                                            missing += entity.tickCount > 10 ? 1 : 0; // one that has just crossed is on its way to the client
                                            LOGGER.warn("[gateways-selftest] mobs: the client lacks {} (age {}, alive {}, watched {}) in {}", entity, entity.tickCount,
                                                    entity.isAlive(), EntityStreamer.watches(entity), level.dimension().location());
                                        }
                                    }
                                }
                            }
                            LOGGER.info("[gateways-selftest] mobs: {} on the server", onServer);
                            return missing + Math.abs(3 * MOBS_PER_ROOM - onServer);
                        }).join();
                        check("mobs: the server has them all, and the client those not just crossing (" + lost + ")", lost == 0);
                        check("mobs: no GL errors", PortalRenderer.glErrors == 0);
                        check("chunks on their way stay within the limit (" + ViewStreamer.mostInFlight + ")",
                                ViewStreamer.mostInFlight > 0 && ViewStreamer.mostInFlight <= ViewStreamer.MAX_IN_FLIGHT);
                        Screenshot.grab(mc.gameDirectory, "gateways_mobs.png", mc.getMainRenderTarget(), m -> {
                        });
                        pending = server.submit(() -> removeMobs(server));
                    } else if (ticks == 340) {
                        // The last real pack stays on for the walk through.
                        if (!realPacks.isEmpty()) {
                            ShaderPackManager.select(realPacks.get(realPacks.size() - 1), message -> {
                            });
                        }
                    } else if (ticks == 440) {
                            pending = server.submit(() -> {
                                Vec3 c = severalFrames[2].center();
                                server.getPlayerList().getPlayers().get(0).teleportTo(server.overworld(), c.x, severalFrames[2].min().getY(),
                                        c.z - 1.5, 0.0F, 0.0F);
                            });
                            promotionsBefore = WorldContextManager.promotions;
                            next(Step.SEVERAL_WALK);
                    }
                }
                case SEVERAL_WALK -> {
                    if (ticks == 20) {
                        thirdRoom = secondaryNear(new BlockPos(800, 64, 0));
                    }
                    if (ticks > 20 && mc.level.dimension() == Level.OVERWORLD) {
                        mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + 0.25);
                    } else if (ticks > 20) {
                        check("several: the world behind the third gateway became the player's", thirdRoom != null
                                && mc.level == thirdRoom.level() && WorldContextManager.promotions == promotionsBefore + 1);
                        check("several: its chunks are there on arrival", mc.level.getBlockState(new BlockPos(806, 65, 0)).is(Blocks.SHROOMLIGHT));
                        next(Step.SEVERAL_THERE);
                    }
                    if (ticks > 200) {
                        fail("several: walked through the third gateway");
                        finish(mc);
                    }
                }
                case SEVERAL_THERE -> {
                    if (ticks == 60) {
                        ShaderPackManager.disable();
                        check("several: no loading screen there either (" + loadingScreens + ")", loadingScreens == 0);
                        check("several: arrived in the third room (" + fmt(mc.player.position()) + ")", mc.player.getX() > 799.0 && mc.player.getX() < 807.0);
                        check("several: only the view back is open (" + GatewayClient.openViewports() + ")", GatewayClient.openViewports() == 1
                                && WorldContextManager.get().secondaries().size() == 1);
                        pending = server.submit(() -> {
                            for (GatewayFrame frame : severalFrames) {
                                frame.border().forEach(pos -> server.overworld().setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL));
                            }
                            ServerPlayer player = server.getPlayerList().getPlayers().get(0);
                            BlockPos p = frameA.min().offset(1, 0, -5); // where the three were looked at from
                            player.teleportTo(server.overworld(), p.getX() + 0.5, p.getY(), p.getZ() - 1.5, 0.0F, 0.0F);
                        });
                    } else if (ticks == 200) {
                        LOGGER.info("[gateways-selftest] the same view without gateways: {} fps", mc.getFps());
                        try {
                            ShaderPackManager.select(TestPacks.installGbuffers(), message -> {
                            });
                        } catch (java.io.IOException e) {
                            fail("several: Aetherion's test pack installed (" + e + ")");
                        }
                    } else if (ticks > 440) {
                        LOGGER.info("[gateways-selftest] the same view under the pack without gateways: {} fps", mc.getFps());
                        ShaderPackManager.disable();
                        pending = server.submit(() -> server.getPlayerList().getPlayers().get(0).teleportTo(server.overworld(),
                                startedAt.x, startedAt.y, startedAt.z, 0.0F, 0.0F)); // the next run builds in the same place
                        pending.join();
                        check("several: everything closed with the last gateway (" + WorldContextManager.get().secondaries().size() + ")",
                                WorldContextManager.get().secondaries().isEmpty());
                        mc.options.hideGui = false;
                        next(Step.DONE);
                        finish(mc);
                    }
                }
                default -> {
                }
            }
        } catch (RuntimeException e) {
            LOGGER.error("[gateways-selftest] crashed in {}", step, e);
            fail("no exception in " + step + " (" + e + ")");
            finish(mc);
        }
    }

    // ------------------------------------------------------------------ server-side setup

    private static void build(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ServerLevel nether = server.getLevel(Level.NETHER);
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        if (System.getenv("GATEWAYS_TEST_SITE_Z") != null) {
            player.teleportTo(server.overworld(), player.getX(), player.getY(), Double.parseDouble(System.getenv("GATEWAYS_TEST_SITE_Z")), 0.0F, 0.0F);
        }
        startedAt = player.position();
        // Pairs left in the saved world by a run that broke off.
        List.copyOf(GatewayData.get(server).all()).forEach(GatewayData.get(server)::remove);
        player.setGameMode(GameType.CREATIVE);
        player.getInventory().setItem(0, new ItemStack(Items.OBSIDIAN)); // for the look at the hotbar
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState frameBlock = GatewayBlocks.GATEWAY_FRAME.get().defaultBlockState();

        // Overworld: a cleared pad with a 3×4 gateway 5 blocks in front of the player (facing +Z).
        BlockPos base = player.blockPosition();
        int y = overworld.getHeight(Heightmap.Types.MOTION_BLOCKING, base.getX(), base.getZ());
        BlockPos p = new BlockPos(base.getX(), y, base.getZ());
        fill(overworld, p.offset(-5, 0, -3), p.offset(5, 8, 11), air);
        fill(overworld, p.offset(-5, -1, -3), p.offset(5, -1, 11), Blocks.STONE.defaultBlockState());
        frameA = new GatewayFrame(Level.OVERWORLD, p.offset(-1, 0, 5), Direction.Axis.X, 3, 4);
        for (BlockPos pos : frameA.border()) {
            overworld.setBlock(pos, frameBlock, Block.UPDATE_CLIENTS);
        }
        player.teleportTo(overworld, p.getX() + 0.5, y, p.getZ() + 0.5, 0.0F, 0.0F);
        // The test world is kept between runs.
        overworld.getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(p).inflate(32.0),
                entity -> !(entity instanceof ServerPlayer)).forEach(Entity::discard);

        // Nether: an obsidian room around the origin with a gateway turned 90° (facing +X) and a
        // glowstone wall in view.
        nether.getChunk(0, 0);
        fill(nether, new BlockPos(-7, 63, -7), new BlockPos(7, 77, 7), Blocks.OBSIDIAN.defaultBlockState());
        fill(nether, new BlockPos(-6, 64, -6), new BlockPos(6, 76, 6), air);
        fill(nether, new BlockPos(-6, 63, -6), new BlockPos(6, 63, 6), Blocks.NETHER_BRICKS.defaultBlockState());
        fill(nether, new BlockPos(6, 64, -6), new BlockPos(6, 76, 6), Blocks.GLOWSTONE.defaultBlockState());
        frameB = new GatewayFrame(Level.NETHER, new BlockPos(0, 64, -1), Direction.Axis.Z, 3, 4);
        for (BlockPos pos : frameB.border()) {
            nether.setBlock(pos, frameBlock, Block.UPDATE_CLIENTS);
        }

        check("frame detector finds the Overworld opening", FrameDetector.detect(overworld, frameA.min().below()).map(frameA::equals).orElse(false));
        check("frame detector finds the turned Nether opening", FrameDetector.detect(nether, frameB.min().relative(Direction.NORTH)).map(frameB::equals).orElse(false));
        overworld.setBlock(p.offset(-4, 0, 0), frameBlock, Block.UPDATE_CLIENTS);
        check("a lone frame block is not a gateway", FrameDetector.detect(overworld, p.offset(-4, 0, 0)).isEmpty());
        GatewayData.get(server).link(frameA, frameB);
    }

    /** After streaming started, so that they arrive as newcomers: a cow, a dropped item and a dressed armor stand. */
    private static void addEntities(MinecraftServer server) {
        ServerLevel nether = server.getLevel(Level.NETHER);
        // The test world is kept between runs: remove what an earlier one left in the room.
        nether.getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(-6, 63, -6, 7, 77, 7),
                entity -> !(entity instanceof ServerPlayer)).forEach(Entity::discard);
        entitiesAddedAt = server.getTickCount();
        cow = new Cow(EntityType.COW, nether);
        cow.moveTo(4.5, 64.0, 2.0, 90.0F, 0.0F);
        cow.setNoAi(true);
        cow.setPersistenceRequired();
        nether.addFreshEntity(cow);
        item = new ItemEntity(nether, 3.5, 64.0, 0.5, new ItemStack(Items.DIAMOND, 5), 0.0, 0.0, 0.0);
        item.setNeverPickUp();
        item.setUnlimitedLifetime();
        nether.addFreshEntity(item);
        stand = new ArmorStand(nether, 4.5, 64.0, -1.0);
        stand.setYRot(90.0F);
        stand.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        nether.addFreshEntity(stand);
    }

    /** A pig, a cart with a rider, a thrown item and two arrows towards the Overworld gateway, a wall behind it. */
    private static void sendAcross(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        Vec3 c = frameA.center();
        double y = frameA.min().getY();
        crossedAtStart = EntityTravel.travels;
        fill(overworld, frameA.min().offset(-1, 0, 2), frameA.min().offset(3, 5, 2), Blocks.STONE.defaultBlockState());
        pig = new Pig(EntityType.PIG, overworld);
        pig.moveTo(c.x - 0.9, y, c.z - 2.0, 0.0F, 0.0F);
        pig.setPersistenceRequired();
        pig.goalSelector.removeAllGoals(goal -> true); // it would stroll back
        cart = new Minecart(overworld, c.x + 0.9, y, c.z - 2.0);
        rider = new ArmorStand(overworld, c.x + 0.9, y, c.z - 2.0);
        rider.setYRot(90.0F);
        thrown = new ItemEntity(overworld, c.x, y + 1.0, c.z - 1.5, new ItemStack(Items.EMERALD, 3), 0.0, 0.2, 0.35);
        thrown.setNeverPickUp();
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        arrow = new Arrow(overworld, c.x + 0.2, y + 2.6, c.z - 1.0, new ItemStack(Items.ARROW), null);
        arrow.setOwner(player);
        arrow.shoot(0.0, 0.0, 1.0, 3.0F, 0.0F);
        blockedArrow = new Arrow(overworld, c.x, y + frameA.height() + 0.5, c.z - 1.5, new ItemStack(Items.ARROW), null);
        blockedArrow.shoot(0.0, 0.0, 1.0, 3.0F, 0.0F);
        for (Entity entity : List.of(pig, cart, rider, thrown, arrow, blockedArrow)) {
            overworld.addFreshEntity(entity);
        }
        rider.startRiding(cart, true);
        crossers.clear();
        crossers.addAll(List.of(pig.getUUID(), cart.getUUID(), rider.getUUID(), thrown.getUUID(), arrow.getUUID()));
    }

    private static void checkCrossing(MinecraftServer server) {
        ServerLevel nether = server.getLevel(Level.NETHER);
        double x = frameB.center().x;
        Entity farPig = nether.getEntity(pig.getUUID());
        check("crossing: the pig walked through (" + at(farPig) + ")", farPig instanceof Pig && farPig.getX() > x);
        Entity farCart = nether.getEntity(cart.getUUID());
        Entity farRider = nether.getEntity(rider.getUUID());
        check("crossing: the cart arrived with its rider (" + at(farCart) + ")", farCart != null && farCart.getX() > x
                && farRider != null && farRider.getVehicle() == farCart);
        check("crossing: the item arrived whole (" + at(nether.getEntity(thrown.getUUID())) + ")",
                nether.getEntity(thrown.getUUID()) instanceof ItemEntity i && i.getX() > x && i.getItem().is(Items.EMERALD)
                        && i.getItem().getCount() == 3);
        Entity farArrow = nether.getEntity(arrow.getUUID());
        check("crossing: the arrow flew on into the far wall, not the one behind the gateway (" + at(farArrow) + ")",
                farArrow != null && Math.abs(farArrow.getX() - 6.0) < 0.3 && Math.abs(farArrow.getZ() - (frameB.center().z - 0.2)) < 0.2);
        check("crossing: it points the way it flew (yaw " + (farArrow == null ? "-" : farArrow.getYRot()) + ") and has its shooter",
                farArrow instanceof Arrow a && Math.abs(net.minecraft.util.Mth.wrapDegrees(a.getYRot() - 90.0F)) < 5.0F
                        && a.getOwner() instanceof ServerPlayer);
        ServerLevel overworld = server.overworld();
        check("crossing: an arrow into the frame stays (" + at(overworld.getEntity(blockedArrow.getUUID())) + ")",
                overworld.getEntity(blockedArrow.getUUID()) != null && nether.getEntity(blockedArrow.getUUID()) == null);
        int behind = 0;
        for (UUID id : crossers) {
            behind += overworld.getEntity(id) == null ? 0 : 1;
        }
        check("crossing: nobody is in both worlds (" + behind + ")", behind == 0);
        check("crossing: each went once (" + (EntityTravel.travels - crossedAtStart) + ")", EntityTravel.travels - crossedAtStart == 4);
    }

    /** The player's trident, from just before the Overworld gateway through the top of its opening. */
    private static UUID throwTrident(MinecraftServer server, double right, int loyalty) {
        ServerLevel overworld = server.overworld();
        ItemStack stack = new ItemStack(Items.TRIDENT);
        if (loyalty > 0) {
            stack.enchant(overworld.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT)
                    .getHolderOrThrow(net.minecraft.world.item.enchantment.Enchantments.LOYALTY), loyalty);
        }
        Vec3 c = frameA.center();
        var trident = new net.minecraft.world.entity.projectile.ThrownTrident(overworld, server.getPlayerList().getPlayers().get(0), stack);
        trident.setPos(c.x + right, frameA.min().getY() + 2.6, c.z - 1.0);
        trident.pickup = net.minecraft.world.entity.projectile.AbstractArrow.Pickup.ALLOWED;
        trident.shoot(0.0, 0.0, 1.0, 2.5F, 0.0F);
        overworld.addFreshEntity(trident);
        return trident.getUUID();
    }

    /** Takes the tridents out of the player's inventory and counts them. */
    private static int takeTridents(MinecraftServer server) {
        return server.getPlayerList().getPlayers().get(0).getInventory().clearOrCountMatchingItems(stack -> stack.is(Items.TRIDENT), -1,
                new net.minecraft.world.SimpleContainer(0));
    }

    private static String at(@Nullable Entity entity) {
        return entity == null ? "not there" : fmt(entity.position());
    }

    @Nullable
    private static volatile Ride ride;
    private static volatile int boarded;

    /** A boat ride through a gateway as the player sees it, frame by frame. */
    static final class Ride {
        final com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform way;
        @Nullable
        Vec3 last;
        boolean riding;
        boolean through;
        /** The farthest the camera moved from one frame to the next, the way through the gateway taken out. */
        double jump;
        double lowest = Double.MAX_VALUE;
        double highest = -Double.MAX_VALUE;
        double speedBefore;
        double speedAfter = -1.0;
        int noBoat;
        /** Of those, the ones without a boat to be seen around the player either. */
        int nothing;
        double nearest = Double.MAX_VALUE;
        boolean waited;
        @Nullable
        net.minecraft.world.entity.EntityType<?> type;

        final int id;

        Ride(int id, GatewayFrame from, GatewayFrame to) {
            this.id = id;
            way = com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform.between(from, to);
        }

        void frame(Minecraft mc, float partialTick) {
            Entity boat = mc.player.getVehicle();
            if (!riding && boat != null && boat.getId() == id) { // not still in the one of the test before
                riding = true;
                type = boat.getType();
            }
            if (!riding) {
                return;
            }
            Vec3 eye = mc.player.getEyePosition(partialTick);
            if (!through) {
                mc.player.setXRot(40.0F); // the boat is in the picture
                double distance = eye.subtract(way.from()).horizontalDistance();
                nearest = Math.min(nearest, distance);
                if (!waited && distance > nearest + 0.5) { // past the surface, the server has not answered yet
                    waited = true;
                    picture(mc, "waiting");
                }
            }
            if (last != null) {
                double step = eye.distanceTo(last);
                double stepThrough = eye.distanceTo(way.position(last));
                if (!through && stepThrough < step) {
                    through = true;
                    step = stepThrough;
                }
                jump = Math.max(jump, step);
            }
            last = eye;
            double height = eye.y - (through ? way.to().y : way.from().y);
            lowest = Math.min(lowest, height);
            highest = Math.max(highest, height);
            if (boat == null) {
                if (noBoat++ == 2) {
                    picture(mc, "boarding");
                }
                nothing += shown(mc.level, mc.player.getBoundingBox()) || !through && com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager.get()
                        .secondaries().stream().anyMatch(far -> shown(far.level(), mc.player.getBoundingBox().move(way.position(mc.player.position())
                                .subtract(mc.player.position())))) ? 0 : 1;
            } else if (!through) {
                speedBefore = boat.getDeltaMovement().horizontalDistance();
            } else if (speedAfter < 0.0) {
                speedAfter = boat.getDeltaMovement().horizontalDistance();
            }
        }

        private static void picture(Minecraft mc, String what) {
            Screenshot.grab(mc.gameDirectory, "gateways_boat_" + (step == Step.RIDE ? "far_" : "near_") + what + ".png", mc.getMainRenderTarget(), m -> {
            });
        }

        private boolean shown(net.minecraft.world.level.Level level, net.minecraft.world.phys.AABB around) {
            return !level.getEntities((Entity) null, around.inflate(0.5), e -> e.getType() == type).isEmpty();
        }

        /** From here on it counts: it has come to rest where it was put. */
        void settled() {
            jump = 0.0;
            lowest = Double.MAX_VALUE;
            highest = -Double.MAX_VALUE;
        }

        String seen() {
            return String.format("jump %.2f, up and down %.2f, speed %.2f then %.2f, %d frames out of the boat, %d without one", jump, highest - lowest,
                    speedBefore, speedAfter, noBoat, nothing);
        }

        /** As a passenger: no speed of one's own, and the old boat may go a frame early. */
        boolean smoothForPassenger() {
            return through && jump < 0.6 && highest - lowest < 0.3 && nothing <= 2;
        }

        boolean smooth() {
            return through && jump < 0.4 && highest - lowest < 0.3 && speedAfter > speedBefore * 0.5 && nothing == 0;
        }
    }

    private static void board(MinecraftServer server, ServerLevel level, Vec3 position, float yaw) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        Boat boat = new Boat(level, position.x, position.y, position.z);
        boat.setYRot(yaw);
        level.addFreshEntity(boat);
        player.teleportTo(level, position.x, position.y, position.z, yaw, 0.0F);
        player.startRiding(boat, true);
        boarded = boat.getId();
        crossedAtStart = EntityTravel.travels;
    }

    private static void checkRide(MinecraftServer server, Minecraft mc, String name, ResourceKey<Level> dimension,
                                  java.util.function.Predicate<Vec3> arrived, float yaw) {
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        Entity boat = server.submit(player::getVehicle).join();
        Entity seen = mc.player.getVehicle();
        check(name + ": the player arrived in the boat (server " + at(boat) + ", client " + at(seen) + ")",
                boat instanceof Boat && seen instanceof Boat && seen.getId() == boat.getId()
                        && mc.level.dimension() == dimension && player.level().dimension() == dimension && arrived.test(boat.position()));
        check(name + ": the boat goes on where it was (" + ride.seen() + ")", ride.smooth());
        ride = null;
        check(name + ": both sides agree where it is", boat != null && seen != null && boat.position().distanceTo(seen.position()) < 0.3);
        check(name + ": the player looks the way they went (" + mc.player.getYRot() + ")",
                Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - yaw)) < 5.0F);
        int boats = 0;
        for (Entity entity : mc.level.entitiesForRendering()) {
            boats += entity instanceof Boat ? 1 : 0;
        }
        long crossed = EntityTravel.travels - crossedAtStart;
        check(name + ": one boat there (" + boats + ")", boats == 1);
        check(name + ": boat went once (crossings " + crossed + ")", crossed == (name.equals("ride") ? 1 : 3)); // there with an arrow and a trident
    }

    /** The Overworld frame again, now linked to one on the same pad turned by 90 degrees; a boat ride and an arrow. */
    private static void buildSameDimension(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ServerPlayer player = server.getPlayerList().getPlayers().get(0);
        Entity old = player.getVehicle();
        player.stopRiding();
        if (old != null) {
            old.discard();
        }
        BlockPos p = frameA.min().offset(1, 0, -5);
        frameD = new GatewayFrame(Level.OVERWORLD, p.offset(-4, 0, -1), Direction.Axis.Z, 3, 4);
        overworld.setBlock(p.offset(-4, 0, 0), Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        for (BlockPos pos : frameD.border()) {
            overworld.setBlock(pos, GatewayBlocks.GATEWAY_FRAME.get().defaultBlockState(), Block.UPDATE_ALL);
        }
        fill(overworld, p.offset(3, 0, -2), p.offset(3, 5, 2), Blocks.STONE.defaultBlockState());
        GatewayData.get(server).link(frameA, frameD);
        Vec3 c = frameA.center();
        board(server, overworld, new Vec3(c.x, p.getY(), c.z - 2.5), 0.0F);
        ride = new Ride(boarded, frameA, frameD);
        arrow = new Arrow(overworld, c.x + 0.2, p.getY() + 2.6, c.z - 1.0, new ItemStack(Items.ARROW), null);
        arrow.shoot(0.0, 0.0, 1.0, 2.0F, 0.0F);
        overworld.addFreshEntity(arrow);
        loyalTrident = throwTrident(server, -0.3, 3);
    }

    /** Entities the client shows in the Nether that the server does not have there. */
    private static List<Entity> ghosts(MinecraftServer server, Minecraft mc) {
        List<Entity> shown = new ArrayList<>();
        mc.level.entitiesForRendering().forEach(shown::add);
        shown.remove(mc.player);
        return server.submit(() -> {
            shown.removeIf(entity -> server.getLevel(Level.NETHER).getEntity(entity.getId()) != null);
            return shown;
        }).join();
    }

    private static void buildSeveral(MinecraftServer server) {
        ServerLevel overworld = server.overworld();
        ServerLevel nether = server.getLevel(Level.NETHER);
        BlockPos p = frameA.min().offset(1, 0, -5);
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState frameBlock = GatewayBlocks.GATEWAY_FRAME.get().defaultBlockState();
        fill(overworld, p.offset(-8, 0, -3), p.offset(8, 6, 8), air);
        fill(overworld, p.offset(-8, -1, -3), p.offset(8, -1, 8), Blocks.STONE.defaultBlockState());
        BlockState[] walls = {Blocks.GLOWSTONE.defaultBlockState(), Blocks.SEA_LANTERN.defaultBlockState(), Blocks.SHROOMLIGHT.defaultBlockState()};
        for (int i = 0; i < 3; i++) {
            int x = 400 * i;
            fill(nether, new BlockPos(x - 4, 62, -4), new BlockPos(x + 7, 71, 4), walls[i]);
            fill(nether, new BlockPos(x - 3, 64, -3), new BlockPos(x + 5, 70, 3), air);
            GatewayFrame far = new GatewayFrame(Level.NETHER, new BlockPos(x, 64, -1), Direction.Axis.Z, 3, 4);
            far.border().forEach(pos -> nether.setBlock(pos, frameBlock, Block.UPDATE_CLIENTS));
            GatewayFrame near = new GatewayFrame(Level.OVERWORLD, p.offset(-6 + 5 * i, 0, 5), Direction.Axis.X, 3, 4);
            near.border().forEach(pos -> overworld.setBlock(pos, frameBlock, Block.UPDATE_CLIENTS));
            severalFrames[i] = near;
            GatewayData.get(server).link(near, far);
        }
        server.getPlayerList().getPlayers().get(0).teleportTo(overworld, p.getX() + 0.5, p.getY(), p.getZ() - 1.5, 0.0F, 0.0F);
        skyAt = 0;
    }

    private static void sawMob(Entity entity) {
        if (entity instanceof Cow) {
            mobsSeen.add(entity.getUUID());
        }
    }

    private static void removeMobs(MinecraftServer server) {
        List<Entity> mobs = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof Cow) {
                    mobs.add(entity);
                }
            }
        }
        mobs.forEach(Entity::discard);
    }

    private static void installRealPacks(Minecraft mc) {
        String from = System.getProperty("gateways.selftest.packs", "");
        if (from.isEmpty()) {
            return;
        }
        try (java.nio.file.DirectoryStream<java.nio.file.Path> packs = java.nio.file.Files.newDirectoryStream(java.nio.file.Path.of(from), "*.zip")) {
            java.nio.file.Path folder = mc.gameDirectory.toPath().resolve("shaderpacks");
            for (java.nio.file.Path pack : packs) {
                java.nio.file.Files.copy(pack, folder.resolve(pack.getFileName()), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                realPacks.addAll(NativePack.isPack(pack) ? NativePack.idsOf(pack) : List.of(pack.getFileName().toString()));
            }
            realPacks.stream().filter(pack -> !pack.contains("#")).findFirst().ifPresent(pack -> {
                lowMemoryPack = realPacks.size();
                realPacks.add(pack);
            });
            check("real packs found (" + realPacks.size() + ")", !realPacks.isEmpty());
        } catch (java.io.IOException e) {
            fail("real packs installed (" + e + ")");
        }
    }

    /** The chosen pack draws, whichever format it has: one that fails is switched off. */
    private static boolean packRuns() {
        return NativePacks.current() != null ? NativePacks.describe() != null : ShaderPackManager.current() != null;
    }

    private static int packFrames() {
        return PackPipelines.framesRun + NativePacks.framesRun;
    }

    private static int packErrors() {
        return PackPipelines.glErrors + NativePacks.glErrors;
    }

    private static void checkSeveral(Minecraft mc, String name) {
        check(name + ": three views open, a world each (" + GatewayClient.openViewports() + ")", GatewayClient.openViewports() == 3
                && WorldContextManager.get().secondaries().size() == 3);
        check(name + ": all three drawn (" + PortalRenderer.portalsDrawn + ")", PortalRenderer.portalsDrawn == 3);
        check(name + ": no GL errors", PortalRenderer.glErrors == 0);
        // The middle of each opening on screen: 7 blocks ahead, 5 to the left, 0 and 5 to the right.
        com.mojang.blaze3d.platform.NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget());
        double[] ratio = new double[3]; // red to blue: glowstone 2, sea lantern below 1.1, shroomlight above 2.4
        double scale = image.getHeight() / 2.0 / Math.tan(Math.toRadians(mc.options.fov().get() / 2.0));
        for (int i = 0; i < 3; i++) {
            // Facing +Z, +X is on the left.
            int x = (int) (image.getWidth() / 2.0 - (5 * i - 5) / 7.0 * scale);
            long red = 0, blue = 0;
            for (int dx = -12; dx < 12; dx++) {
                for (int dy = -12; dy < 12; dy++) {
                    int color = image.getPixelRGBA(x + dx, image.getHeight() / 2 + dy);
                    red += color & 0xFF;
                    blue += color >> 16 & 0xFF;
                }
            }
            ratio[i] = red / (double) Math.max(1, blue);
        }
        image.close();
        Screenshot.grab(mc.gameDirectory, name.replace(' ', '_') + ".png", mc.getMainRenderTarget(), m -> {
        });
        check(String.format(name + ": each shows its own room (red to blue %.2f, %.2f, %.2f)", ratio[0], ratio[1], ratio[2]),
                ratio[1] < 1.2 && ratio[0] > 1.4 && ratio[2] > ratio[0] + 0.3);
        System.gc();
        Runtime memory = Runtime.getRuntime();
        LOGGER.info("[gateways-selftest] {}: memory in use {} MiB, {} fps", name, (memory.totalMemory() - memory.freeMemory()) >> 20, mc.getFps());
    }

    /** The secondary Nether that has its chunks around this place. */
    @Nullable
    private static RenderWorldContext secondaryNear(BlockPos pos) {
        for (RenderWorldContext context : WorldContextManager.get().secondaries()) {
            if (context.level().dimension() == Level.NETHER && context.level().isLoaded(pos)) {
                return context;
            }
        }
        return null;
    }

    private static void skyPicture(Minecraft mc, String name) {
        skyPictures.add(Screenshot.takeScreenshot(mc.getMainRenderTarget()));
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), m -> {
        });
    }

    /** Mean difference per channel in the middle of the picture, all of it inside the opening. */
    /** As {@link #difference}, of areas of 32 pixels: a step forward moves the fine pattern of the wall, not its colour. */
    private static double blurredDifference(com.mojang.blaze3d.platform.NativeImage a, com.mojang.blaze3d.platform.NativeImage b) {
        double sum = 0.0;
        int count = 0;
        for (int x = 0; x + 32 <= Math.min(a.getWidth(), b.getWidth()); x += 32) {
            for (int y = 0; y + 32 <= Math.min(a.getHeight(), b.getHeight()); y += 32) {
                for (int shift = 0; shift < 24; shift += 8) {
                    long area = 0;
                    for (int i = 0; i < 1024; i++) {
                        area += (a.getPixelRGBA(x + i % 32, y + i / 32) >> shift & 255) - (b.getPixelRGBA(x + i % 32, y + i / 32) >> shift & 255);
                    }
                    sum += Math.abs(area / 1024.0);
                    count++;
                }
            }
        }
        return count == 0 ? 255.0 : sum / count;
    }

    private static double difference(com.mojang.blaze3d.platform.NativeImage a, com.mojang.blaze3d.platform.NativeImage b) {
        long sum = 0, count = 0;
        for (int y = a.getHeight() / 4; y < a.getHeight() * 3 / 4; y++) {
            for (int x = a.getWidth() * 3 / 8; x < a.getWidth() * 5 / 8; x++) {
                int p = a.getPixelRGBA(x, y), q = b.getPixelRGBA(x, y);
                for (int shift = 0; shift < 24; shift += 8) {
                    sum += Math.abs((p >> shift & 0xFF) - (q >> shift & 0xFF));
                    count++;
                }
            }
        }
        return (double) sum / count;
    }

    private static int farEntitiesDrawn() {
        RenderWorldContext nether = secondary(Level.NETHER);
        return nether == null || nether.portalRenderer() == null ? 0 : nether.portalRenderer().entitiesDrawn;
    }

    private static void checkEntities() {
        RenderWorldContext nether = secondary(Level.NETHER);
        Entity farItem = nether == null ? null : nether.level().getEntity(item.getId());
        Entity farStand = nether == null ? null : nether.level().getEntity(stand.getId());
        check("entities: the cow is on the far side", nether != null && nether.level().getEntity(cow.getId()) instanceof Cow);
        check("entities: the item is there with its stack", farItem instanceof ItemEntity i
                && i.getItem().is(Items.DIAMOND) && i.getItem().getCount() == 5);
        check("entities: the armor stand wears its helmet", farStand instanceof ArmorStand s
                && s.getItemBySlot(EquipmentSlot.HEAD).is(Items.GOLDEN_HELMET));
        check("entities: drawn through the portal (" + farEntitiesDrawn() + ")", farEntitiesDrawn() >= 3);
        check("entities: none of them in the player's world", Minecraft.getInstance().level.getEntity(cow.getId()) == null);
    }

    private static void fill(ServerLevel level, BlockPos a, BlockPos b, BlockState state) {
        for (BlockPos pos : BlockPos.betweenClosed(a, b)) {
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }
    }

    // ------------------------------------------------------------------ checks

    private static void codecChecks(Minecraft mc) {
        GatewayFrame frame = new GatewayFrame(Level.NETHER, new BlockPos(-3, 70, 12), Direction.Axis.Z, 2, 5);
        GatewayPayloads.Sync sync = new GatewayPayloads.Sync(List.of(new GatewayPayloads.GatewayInfo(UUID.randomUUID(), frame,
                new GatewayFrame(Level.OVERWORLD, new BlockPos(100, 64, -40), Direction.Axis.X, 2, 5),
                BuiltinDimensionTypes.NETHER, 42L, false)));
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), mc.level.registryAccess());
        GatewayPayloads.Sync.STREAM_CODEC.encode(buf, sync);
        check("sync payload round trip", GatewayPayloads.Sync.STREAM_CODEC.decode(buf).equals(sync));
        ItemEntity dropped = new ItemEntity(mc.level, 1.0, 2.0, 3.0, new ItemStack(Items.DIAMOND, 5));
        GatewayPayloads.ViewEntities entities = new GatewayPayloads.ViewEntities(5, List.of(
                new ClientboundTeleportEntityPacket(dropped),
                new ClientboundSetEntityDataPacket(dropped.getId(), dropped.getEntityData().getNonDefaultValues()),
                new ClientboundRemoveEntitiesPacket(7, 8)));
        RegistryFriendlyByteBuf entityBuf = new RegistryFriendlyByteBuf(Unpooled.buffer(), mc.level.registryAccess(),
                mc.getConnection().getConnectionType());
        GatewayPayloads.ViewEntities.STREAM_CODEC.encode(entityBuf, entities);
        GatewayPayloads.ViewEntities decoded = GatewayPayloads.ViewEntities.STREAM_CODEC.decode(entityBuf);
        check("entity payload round trip, as over a network", decoded.packets().size() == 3 && entityBuf.readableBytes() == 0
                && decoded.packets().get(0) instanceof ClientboundTeleportEntityPacket teleport && teleport.getZ() == 3.0
                && decoded.packets().get(1) instanceof ClientboundSetEntityDataPacket data && data.id() == dropped.getId()
                && decoded.packets().get(2) instanceof ClientboundRemoveEntitiesPacket remove && remove.getEntityIds().size() == 2);
        check("frame NBT round trip", GatewayFrame.load(frame.save()).map(frame::equals).orElse(false));
        // A point one block in front of A's surface lands one block in front of B's, turned.
        GatewayFrame a = new GatewayFrame(Level.OVERWORLD, new BlockPos(0, 64, 0), Direction.Axis.X, 3, 4);
        GatewayFrame b = new GatewayFrame(Level.NETHER, new BlockPos(10, 64, 10), Direction.Axis.Z, 3, 4);
        GatewayTransform t = GatewayTransform.between(a, b);
        Vec3 mapped = t.position(a.center().add(a.normal()));
        check("transform maps A's normal onto B's (" + fmt(mapped) + ")", mapped.distanceTo(b.center().add(b.normal())) < 1.0E-6);
        Vec3 probe = a.center().add(1.0, 0.5, 2.0);
        org.joml.Vector3d viaMatrix = t.matrix().transformPosition(new org.joml.Vector3d(probe.x, probe.y, probe.z));
        check("transform matrix agrees", new Vec3(viaMatrix.x, viaMatrix.y, viaMatrix.z).distanceTo(t.position(probe)) < 1.0E-6);
    }

    @Nullable
    private static RenderWorldContext secondary(ResourceKey<Level> dimension) {
        for (RenderWorldContext context : WorldContextManager.get().secondaries()) {
            if (context.level().dimension() == dimension) {
                return context;
            }
        }
        return null;
    }

    private static void next(Step next) {
        LOGGER.info("[gateways-selftest] {} -> {} after {} ticks", step, next, ticks);
        step = next;
        ticks = 0;
    }

    private static synchronized void check(String what, boolean ok) {
        checks++;
        LOGGER.info("[gateways-selftest] {} {}", ok ? "PASS" : "FAIL", what);
        if (!ok) {
            failures.add(what);
        }
    }

    private static synchronized void fail(String what) {
        check(what, false);
    }

    private static void finish(Minecraft mc) {
        step = Step.DONE;
        if (failures.isEmpty()) {
            LOGGER.info("[gateways-selftest] ALL {} CHECKS PASSED", checks);
        } else {
            LOGGER.error("[gateways-selftest] {} OF {} CHECKS FAILED: {}", failures.size(), checks, failures);
        }
        mc.stop();
    }

    private static String fmt(Vec3 v) {
        return String.format("%.2f, %.2f, %.2f", v.x, v.y, v.z);
    }
}
