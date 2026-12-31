package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.NiceMan9018.AetherionCore.aetherion_core.nativepack.NativePack;
import com.NiceMan9018.AetherionCore.aetherion_core.nativepack.NativePacks;
import com.NiceMan9018.AetherionCore.aetherion_core.portal.PortalRenderer;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.GatewayConfig;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.ClientPortals;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.client.GatewayClient;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.EndFrames;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.NetherFrames;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.GatewayTravel;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.NetherPortals;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import javax.annotation.Nullable;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.animal.Pig;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EndPortalFrameBlock;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import org.slf4j.Logger;

/** Nether portals as gateways, played through in a real world: {@code ./gradlew runPortalSelfTest}. */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.CLIENT)
public final class PortalSelfTest {
    private static final boolean ENABLED = Boolean.getBoolean("gateways.portaltest");
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int Y = 150;
    /** {@code runEndPortalSelfTest}: End portals instead of Nether portals. */
    private static final boolean END = Boolean.getBoolean("gateways.portaltest.end");
    /** -PpacksDir: instead of the script, a portal under each real shader pack there. */
    private static final String PACKS = System.getProperty("gateways.selftest.packs", "");

    /** Runs {@code start} on the server, waits for {@code until} (or the time to pass), then runs {@code then}. */
    private record Step(String name, Runnable start, BooleanSupplier until, int ticks, Runnable then) {
    }

    private static final List<Step> steps = new ArrayList<>();
    private static int at = -1;
    private static int ticks;
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static boolean done;

    private static MinecraftServer server;
    private static ServerLevel overworld;
    private static ServerLevel nether;
    private static BlockPos site;
    private static GatewayFrame a;
    @Nullable
    private static GatewayFrame b;
    private static long travels;
    private static int builtBefore;
    private static int loadingScreens;
    private static UUID pig;
    private static UUID item;
    private static double purpleBefore;
    private static GatewayFrame oldA;
    private static GatewayFrame oldB;
    private static GatewayFrame other;
    private static Vec3 home;
    private static ServerLevel homeLevel;

    private PortalSelfTest() {
    }

    @SubscribeEvent
    public static void onScreen(ScreenEvent.Opening event) {
        if (ENABLED && event.getNewScreen() instanceof ReceivingLevelScreen) {
            loadingScreens++;
        }
    }

    @SubscribeEvent
    public static void onTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!ENABLED || done || mc.level == null || mc.player == null || mc.getSingleplayerServer() == null) {
            return;
        }
        ticks++;
        try {
            if (at < 0) {
                if (mc.player.isDeadOrDying()) { // left so by a run that broke off; the server sends the dead no chunks
                    if (ticks % 40 == 20) {
                        mc.player.respawn();
                    }
                    return;
                }
                if (ticks < 60 || mc.screen != null) {
                    return;
                }
                server = mc.getSingleplayerServer();
                overworld = server.overworld();
                nether = server.getLevel(Level.NETHER);
                TestLag.install(mc.getConnection().getConnection());
                if (SeamProbe.ENABLED) {
                    seamScript(mc);
                } else if (OpeningProbe.ENABLED) {
                    openingScript(mc);
                } else if (END) {
                    endScript(mc);
                } else if (PACKS.isEmpty()) {
                    script(mc);
                } else {
                    packScript(mc);
                }
                start(0);
                return;
            }
            if (!starting.isDone()) {
                ticks = 0;
                return;
            }
            starting.join();
            Step step = steps.get(at);
            boolean reached = step.until().getAsBoolean();
            if (!reached && ticks < step.ticks()) {
                return;
            }
            LOGGER.info("[gateways-portaltest] {}: {} after {} ticks", step.name(), reached ? "done" : "time is up", ticks);
            step.then().run();
            if (at + 1 == steps.size()) {
                finish(mc);
            } else {
                start(at + 1);
            }
        } catch (RuntimeException e) {
            LOGGER.error("[gateways-portaltest] crashed", e);
            check("no exception (" + e + ")", false);
            finish(mc);
        }
    }

    private static void start(int index) {
        at = index;
        ticks = 0;
        starting = server.submit(steps.get(index).start()); // not waited for: a busy server is not a slow frame
    }

    /** GATEWAYS_OPENING=1: only how portals open, without a pack and with each of -PpacksDir. */
    private static void openingScript(Minecraft mc) {
        BooleanSupplier wait = () -> false;
        List<String> packs = new ArrayList<>(List.of(""));
        if (!PACKS.isEmpty()) {
            packs.addAll(copyPacks(mc));
        }
        int far = 100_000 + new java.util.Random().nextInt(2000) * 10_000;
        step("home", () -> {
            home = player().position();
            homeLevel = player().serverLevel();
            player().setGameMode(GameType.CREATIVE);
            overworld.setWeatherParameters(100_000, 0, false, false);
        }, wait, 5, () -> {
        });
        for (int i = 0; i < packs.size(); i++) {
            String pack = packs.get(i);
            boolean night = i % 2 == 0;
            int x = far + i * 3000;
            for (boolean end : new boolean[]{false, true}) {
                String name = "opening " + i + (end ? " End" : " Nether");
                step(name + " site", () -> {
                    overworld.setDayTime(night ? 18000L : 6000L);
                    site = new BlockPos(end ? x + 600 : x, Y, 0);
                    fill(site.offset(-12, -1, -8), site.offset(14, -1, 16), Blocks.STONE);
                    fill(site.offset(-12, 0, -8), site.offset(14, 8, 16), Blocks.AIR);
                    if (end) {
                        endFrame(site);
                        fill(site.offset(1, 0, -4), site.offset(1, 2, -4), Blocks.STONE); // to look down from
                        player().teleportTo(overworld, site.getX() + 1.5, Y + 3.0, -3.5, 0.0F, 38.0F);
                    } else {
                        a = frame(overworld, site.offset(0, 0, 5), 2, 3, true);
                        player().teleportTo(overworld, site.getX() + 1.0, Y, 0.5, 0.0F, 0.0F);
                    }
                }, () -> mc.level.dimension() == Level.OVERWORLD && mc.level.getBlockState(site.offset(14, -1, 16)).is(Blocks.STONE), 400, () -> {
                    if (!end && !pack.isEmpty()) {
                        com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager.select(pack, m -> LOGGER.info("[gateways-portaltest] {}", m));
                    }
                });
                step(name + " settled", () -> {
                }, wait, pack.isEmpty() || end ? 50 : 200, () -> {
                    if (!end) {
                        OpeningProbe.start(a, name.replace(' ', '_'));
                    }
                });
                step(name + " light", () -> {
                    if (end) {
                        a = lastEye(site, false);
                        OpeningProbe.start(a, name.replace(' ', '_'));
                    } else {
                        light(a, false);
                    }
                }, () -> a != null && ClientPortals.isHidden(a), 1200, () -> {
                });
                step(name + " open", () -> {
                }, wait, 40, () -> {
                    OpeningProbe.end().forEach((what, ok) -> check(name + " " + pack + ": " + what, ok));
                    check(name + ": no GL errors", PortalRenderer.glErrors == 0 && ownPackWorks());
                });
            }
        }
        step("home", () -> player().teleportTo(homeLevel, home.x, home.y, home.z, 0.0F, 0.0F), wait, 20,
                () -> com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager.disable());
    }

    /** Natural land on both sides: through, turning round at once, back, and there and back without a stop. */
    private static void seamScript(Minecraft mc) {
        int far = 100_000 + new java.util.Random().nextInt(2000) * 10_000;
        BooleanSupplier wait = () -> false;
        step("land", () -> {
            home = player().position();
            homeLevel = player().serverLevel();
            player().setGameMode(GameType.CREATIVE);
            overworld.setWeatherParameters(100_000, 0, false, false);
            overworld.setDayTime(System.getenv("GATEWAYS_NIGHT") != null ? 18000L : 6000L);
            overworld.getChunk(far >> 4, 0);
            int y = overworld.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, far, 0) + 1;
            site = new BlockPos(far, y, 0);
            fill(site.offset(-2, -1, -3), site.offset(3, -1, 9), Blocks.STONE);
            fill(site.offset(-2, 0, -3), site.offset(3, 5, 9), Blocks.AIR);
            player().teleportTo(overworld, far + 1.0, y, 0.5, 0.0F, 0.0F);
        }, wait, 400, () -> {
        });
        step("light", () -> {
            if (SeamProbe.WITHIN) {
                nether = overworld; // whatever the far side is called here
                BlockPos to = new BlockPos(far + 5000, overworld.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, far + 5000, 0) + 1, 0);
                overworld.getChunk(to);
                to = to.atY(overworld.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, far + 5000, 0) + 1);
                fill(to.offset(-2, 0, -8), to.offset(3, 5, 8), Blocks.AIR);
                fill(to.offset(-2, -1, -8), to.offset(3, -1, 8), Blocks.STONE);
                a = new GatewayFrame(Level.OVERWORLD, site.offset(0, 0, 5), net.minecraft.core.Direction.Axis.X, 2, 3);
                b = new GatewayFrame(Level.OVERWORLD, to, net.minecraft.core.Direction.Axis.X, 2, 3);
                for (GatewayFrame frame : List.of(a, b)) {
                    frame.border().forEach(pos -> overworld.setBlockAndUpdate(pos,
                            com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks.GATEWAY_FRAME.get().defaultBlockState()));
                }
                GatewayData.get(server).link(a, b);
                return;
            }
            a = frame(overworld, site.offset(0, 0, 5), 2, 3, true);
            light(a, false);
        }, () -> partner(a) != null, 1200, () -> b = partner(a));
        step("open", () -> {
        }, wait, 400, () -> onServer(() -> {
            BlockPos p = b.min(); // room to walk, in whatever land it is
            fillIn(nether, p.offset(-1, 0, 1), p.offset(2, 3, 8), Blocks.AIR);
            fillIn(nether, p.offset(-1, -1, 1), p.offset(2, -1, 8), Blocks.NETHERRACK);
            if (SeamProbe.CAMERA) {
                // Close behind both: a camera that looks for obstacles in the wrong world bumps into these. Not at once: the test
                // moves the player through blocks, and until the server answers they can be a block behind the portal.
                fillIn(overworld, a.min().offset(-1, 0, 1), a.min().offset(2, 3, 1), Blocks.AIR);
                fillIn(overworld, a.min().offset(-1, 0, 2), a.min().offset(2, 3, 4), Blocks.STONE);
                fillIn(nether, p.offset(-1, 0, -1), p.offset(2, 3, -1), Blocks.AIR);
                fillIn(nether, p.offset(-1, 0, -4), p.offset(2, 3, -2), Blocks.NETHERRACK);
            }
        }));
        step("open 2", () -> {
        }, wait, 60, () -> {
        });
        if (Trips.COUNT > 0) {
            trips(mc);
            step("home", () -> player().teleportTo(homeLevel, home.x, home.y, home.z, 0.0F, 0.0F), wait, 40, () -> {
            });
            return;
        }
        if (SeamProbe.CAMERA) {
            cameraSteps(mc);
            step("home", () -> {
                overworld.destroyBlock(a.min().below(), false);
                player().teleportTo(homeLevel, home.x, home.y, home.z, 0.0F, 0.0F);
            }, wait, 40, () -> com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager.disable());
            return;
        }
        seamWalk(mc, "in", 0.2, Level.NETHER);
        step("turn round", () -> {
        }, wait, 6, () -> mc.player.setYRot(180.0F));
        step("look back", () -> {
        }, wait, 160, () -> seamFar("near, facing it", 1));
        // Land that is still being generated when they leave it, on both sides.
        step("farther", () -> {
        }, wait, 5, () -> {
            seamDistance = mc.options.renderDistance().get();
            mc.options.renderDistance().set(seamDistance + 5);
            mc.options.broadcastOptions(); // the server sends no farther than it is told
        });
        step("view again", () -> {
        }, () -> GatewayClient.openViewports() == 1 && GatewayClient.chunksReceived() > 60 && ticks > 10, 100, () -> {
        });
        seamCross(mc, "early back", -0.2, Level.OVERWORLD);
        step("early turn", () -> {
        }, wait, 12, () -> mc.player.setYRot(0.0F));
        seamCross(mc, "early in", 0.2, Level.NETHER);
        step("early turn 2", () -> {
        }, wait, 12, () -> mc.player.setYRot(180.0F));
        step("early whole", () -> {
        }, () -> ticks > 20 && seamMissing(mc) == 0, 900, () -> check("seam: left while it was being generated, the far side came whole (" + seamMissing(mc)
                + " chunks missing after " + ticks + " ticks)", seamMissing(mc) == 0));
        seamCross(mc, "early back 2", -0.2, Level.OVERWORLD);
        step("early whole 2", () -> {
        }, () -> ticks > 20 && seamMissing(mc) == 0, 900, () -> {
            check("seam: left while it was being generated, this side came whole (" + seamMissing(mc) + " chunks missing after " + ticks + " ticks)",
                    seamMissing(mc) == 0);
            mc.options.renderDistance().set(seamDistance);
            mc.options.broadcastOptions(); // the server sends no farther than it is told
            mc.player.setYRot(0.0F);
        });
        step("nearer", () -> {
        }, wait, 80, () -> {
        });
        seamCross(mc, "in 2", 0.2, Level.NETHER);
        step("turn round 2", () -> {
        }, wait, 6, () -> mc.player.setYRot(180.0F));
        step("look back 2", () -> {
        }, wait, 80, () -> {
        });
        seamWalk(mc, "back", -0.2, Level.OVERWORLD);
        step("stay", () -> {
        }, wait, 170, () -> {
            seamWhole();
            mc.player.setYRot(0.0F);
        });
        step("look", () -> {
        }, () -> {
            if (ticks > 40) {
                seamChange(); // from before the crossing until after the way back
            }
            return false;
        }, 60, () -> {
        });
        seamWalk(mc, "again", 0.2, Level.NETHER);
        step("turn at once", () -> {
        }, wait, 4, () -> mc.player.setYRot(180.0F));
        seamWalk(mc, "straight back", -0.2, Level.OVERWORLD);
        step("changes on arriving", () -> {
        }, () -> {
            seamChange();
            return false;
        }, 40, () -> {
        });
        step("stay 2", () -> {
        }, wait, 100, () -> seamCompare(mc));
        step("far off", () -> {
            BlockPos p = site.offset(0, 25, -25);
            fill(p.offset(-1, -1, -1), p.offset(1, -1, 1), Blocks.STONE);
            fill(p.offset(-1, 0, -1), p.offset(1, 3, 1), Blocks.AIR);
            player().teleportTo(overworld, p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0.0F, 40.0F);
        }, wait, 300, () -> seamFar("38 blocks off", 2));
        step("before it", () -> player().teleportTo(overworld, site.getX() + 1.0, site.getY(), site.getZ() + 2.5, 180.0F, 0.0F), wait, 300,
                () -> seamFar("near, turned away", 3));
        seamWalk(mc, "backwards", 0.2, Level.NETHER);
        step("stay 3", () -> {
        }, wait, 60, () -> {
        });
        step("home", () -> {
            overworld.destroyBlock(a.min().below(), false);
            player().teleportTo(homeLevel, home.x, home.y, home.z, 0.0F, 0.0F);
        }, wait, 40, () -> {
        });
    }

    /** Through and back, facing one way all the time, in first person and with both third-person cameras. */
    private static void cameraSteps(Minecraft mc) {
        BooleanSupplier wait = () -> false;
        List<String> looks = new ArrayList<>(List.of(""));
        if (!PACKS.isEmpty()) {
            looks = copyPacks(mc);
        }
        for (String pack : looks) {
            String prefix = pack.isEmpty() ? "" : "pack " + looks.indexOf(pack) + " ";
            step(prefix + "look", () -> {
            }, wait, 5, () -> {
                mc.player.setYRot(0.0F);
                if (!pack.isEmpty()) {
                    com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager.select(pack, m -> LOGGER.info("[gateways-portaltest] {}", m));
                }
            });
            step(prefix + "compiled", () -> {
            }, wait, pack.isEmpty() ? 20 : 400, () -> {
            });
            for (net.minecraft.client.CameraType camera : net.minecraft.client.CameraType.values()) {
                String name = prefix + switch (camera) {
                    case FIRST_PERSON -> "first person";
                    case THIRD_PERSON_BACK -> "from behind";
                    case THIRD_PERSON_FRONT -> "from the front";
                };
                step(name, () -> {
                }, wait, 30, () -> mc.options.setCameraType(camera));
                for (int round = 0; round < (camera.isFirstPerson() ? 3 : 1); round++) {
                    boolean first = camera.isFirstPerson() && round == 0;
                    if (first) {
                        glowPicture(mc, name, false);
                    }
                    cameraWalk(mc, name + " in " + round, 0.2, Level.NETHER, camera, (round - 1) * 1.0E-7);
                    if (first) {
                        glowPicture(mc, name, true);
                    }
                    cameraWalk(mc, name + " back " + round, -0.2, Level.OVERWORLD, camera, (round - 1) * 1.0E-7);
                }
            }
            step(prefix + "first person again", () -> {
            }, wait, 5, () -> mc.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
        }
    }

    private static float cameraYaw;
    /** GATEWAYS_PITCH: walks with the head tilted, which then goes through before the feet or after them. */
    private static final float WALK_PITCH = System.getenv("GATEWAYS_PITCH") == null ? 0.0F : Float.parseFloat(System.getenv("GATEWAYS_PITCH"));
    private static float cameraPitch = WALK_PITCH;

    /** A picture from six blocks before the portal: the light of the other world on the ground and the frame. */
    private static void glowPicture(Minecraft mc, String name, boolean far) {
        step(name + " glow start", () -> {
        }, () -> false, 1, () -> {
            GatewayFrame frame = far ? b : a;
            cameraYaw = far ? 180.0F : 0.0F;
            cameraPitch = 12.0F;
            mc.player.setPos(frame.center().x, mc.player.getY(), frame.center().z + (far ? 6.0 : -6.0));
        });
        step(name + " glow", () -> {
        }, () -> false, 30, () -> {
            Screenshot.grab(mc.gameDirectory, "camera_glow_" + name.replace(' ', '_') + (far ? "_there" : "_here") + ".png", mc.getMainRenderTarget(), m -> {
            });
            cameraYaw = 0.0F;
            cameraPitch = WALK_PITCH;
        });
    }

    /** From two blocks before the surface to one behind it. After ten steps they are on it, but for {@code off}: before it, or already past. */
    private static void cameraWalk(Minecraft mc, String name, double speed, net.minecraft.resources.ResourceKey<Level> to, net.minecraft.client.CameraType camera, double off) {
        double[] walked = {0.0};
        step(name + " start", () -> {
        }, () -> false, 20, () -> {
            GatewayFrame from = to == Level.NETHER ? a : b;
            mc.player.setPos(from.center().x, mc.player.getY(), from.center().z - Math.signum(speed) * (2.0 - off));
        });
        step(name + " ready", () -> {
        }, () -> false, 10, () -> {
            FlashProbe.start(name);
            walked[0] = 0.0;
        });
        step(name, () -> {
        }, () -> {
            if (walked[0] < 15.0) {
                walked[0]++;
                if (walked[0] >= 8.0 && walked[0] <= 13.0 && !name.contains(" 1") && !name.contains(" 2")) {
                    Screenshot.grab(mc.gameDirectory, "camera_mid_" + name.replace(' ', '_') + "_" + (int) walked[0] + ".png", mc.getMainRenderTarget(), m -> {
                    });
                }
                mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + speed);
            }
            return walked[0] >= 15.0 && seamAt(mc, to);
        }, 100, () -> check(name + ": there", seamAt(mc, to)));
        step(name + " after", () -> {
        }, () -> false, 10, () -> {
            int flashed = FlashProbe.stop();
            check(name + ": no flash (" + flashed + " frames)", flashed == 0);
            if (!camera.isFirstPerson()) {
                check(name + String.format(java.util.Locale.ROOT, ": the camera kept its distance (%.2f blocks at least)", FlashProbe.nearest), FlashProbe.nearest > 3.9);
            }
            // A block past the exit: a camera on the side they came from is still, or again, in the other world.
            boolean behind = camera == (speed > 0.0 ? net.minecraft.client.CameraType.THIRD_PERSON_BACK : net.minecraft.client.CameraType.THIRD_PERSON_FRONT);
            boolean through = PortalRenderer.viewerClip() != null;
            double distance = mc.gameRenderer.getMainCamera().getPosition().distanceTo(mc.player.getEyePosition());
            check(name + String.format(java.util.Locale.ROOT, ": the camera is %s (%.1f blocks off)", through ? "in the other world" : "here", distance), through == behind);
            check(name + ": no GL errors", PortalRenderer.glErrors == 0);
            Screenshot.grab(mc.gameDirectory, "camera_" + name.replace(' ', '_') + ".png", mc.getMainRenderTarget(), m -> {
            });
        });
    }

    private static SeamProbe.Far seamNear;
    private static final List<BlockPos> seamChanged = new ArrayList<>();

    /** One block in each world, near the portal and two chunks off, every tick while the player goes there and back. */
    private static void seamChange() {
        int i = seamChanged.size();
        BlockPos up = site.offset(i % 16 - 8, 40 + i / 16, i % 2 == 0 ? 3 : 35);
        BlockPos below = b.min().offset(i % 16 - 8, 30 + i / 16, i % 2 == 0 ? 3 : 35);
        seamChanged.add(up);
        onServer(() -> {
            overworld.setBlockAndUpdate(up, Blocks.GLOWSTONE.defaultBlockState());
            nether.setBlockAndUpdate(below, Blocks.GLOWSTONE.defaultBlockState());
        });
    }

    private static void seamCompare(Minecraft mc) {
        var far = com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager.get().secondaries().iterator().next().level();
        int here = 0;
        int there = 0;
        int light = 0;
        for (int i = 0; i < seamChanged.size(); i++) {
            BlockPos up = seamChanged.get(i);
            BlockPos below = b.min().offset(i % 16 - 8, 30 + i / 16, i % 2 == 0 ? 3 : 35);
            here += mc.level.getBlockState(up).is(Blocks.GLOWSTONE) ? 1 : 0;
            there += far.getBlockState(below).is(Blocks.GLOWSTONE) ? 1 : 0;
            int lit = mc.level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, up);
            light += lit == 15 ? 1 : 0;
            if (lit != 15) {
                LOGGER.info("[seam] dark: change {} at {}, light {}", i, up, lit);
            }
        }
        int all = seamChanged.size();
        check("seam: blocks changed during the crossings are right (" + here + " here, " + light + " lit, " + there + " behind the portal, of " + all
                + "; " + com.NiceMan9018.TransitionalGateways.transitional_gateways.server.HeldChunks.chunksSpared + " chunks not sent again)",
                all > 60 && here == all && there == all && light == all);
        seamChanged.clear();
    }

    /** What the world behind the portal takes, seen from here. */
    private static void seamFar(String where, int what) {
        SeamProbe.Far far = SeamProbe.far();
        LOGGER.info("[seam] {}: {}", where, far);
        if (what == 1) {
            seamNear = far;
        } else {
            check("seam: " + where + " the far world is cut to what shows (" + far + ", near it " + seamNear + ")", far != null && seamNear != null
                    && far.chunks() < seamNear.chunks() / 2 && far.dropped() > 0);
        }
    }

    /** Against what is there some seconds later. */
    private static void seamWhole() {
        int now = com.NiceMan9018.AetherionCore.aetherion_core.chunk.TerrainRenderer.primary().renderedSections();
        check("seam: the world was whole on arrival (" + SeamProbe.firstDrawn + " sections drawn at once, " + now + " later)",
                SeamProbe.firstDrawn >= now * 0.98);
    }

    /** On that side of the portal; both can be in one dimension. */
    private static boolean seamAt(Minecraft mc, net.minecraft.resources.ResourceKey<Level> side) {
        return SeamProbe.WITHIN ? Math.abs(mc.player.getX() - (side == Level.NETHER ? b : a).center().x) < 1000.0 : mc.level.dimension() == side;
    }

    private static int seamDistance;

    /** Chunks in range the player does not have. */
    private static int seamMissing(Minecraft mc) {
        int distance = mc.options.getEffectiveRenderDistance();
        int missing = 0;
        for (int x = -distance; x <= distance; x++) {
            for (int z = -distance; z <= distance; z++) {
                if (x * x + z * z <= distance * distance && !mc.level.getChunkSource().hasChunk(mc.player.chunkPosition().x + x, mc.player.chunkPosition().z + z)) {
                    missing++;
                }
            }
        }
        return missing;
    }

    /** Without looking at how it arrives. */
    private static void seamCross(Minecraft mc, String name, double speed, net.minecraft.resources.ResourceKey<Level> to) {
        step(name, () -> SeamProbe.arm(name.replace(' ', '_')), () -> {
            if (!seamAt(mc, to)) {
                mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + speed);
            }
            return seamAt(mc, to);
        }, 200, () -> check("seam: " + name + " after " + ticks + " ticks", seamAt(mc, to)));
    }

    private static void seamWalk(Minecraft mc, String name, double speed, net.minecraft.resources.ResourceKey<Level> to) {
        step(name, () -> SeamProbe.arm(name.replace(' ', '_')), () -> {
            if (!seamChanged.isEmpty()) {
                seamChange();
            }
            if (!seamAt(mc, to)) {
                mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + speed);
            }
            return seamAt(mc, to);
        }, 200, () -> check("seam: " + name + " after " + ticks + " ticks", seamAt(mc, to)));
        step(name + " arrived", () -> {
        }, () -> false, 4, () -> {
            if (!name.equals("backwards")) {
                check("seam: " + name + ", all of it drawn at once (" + SeamProbe.firstDrawn + " sections, " + SeamProbe.thenDrawn + " after 100 ms)",
                        SeamProbe.firstDrawn >= SeamProbe.thenDrawn * 0.97);
            }
            check("seam: " + name + ", the chunks are there at once (" + SeamProbe.firstThere + " of " + SeamProbe.firstInView + ")",
                name.equals("backwards") ? SeamProbe.firstThere >= 100 // those around the exit
                        : SeamProbe.firstThere == SeamProbe.firstInView);
        });
    }

    private static void script(Minecraft mc) {
        int far = 100_000 + new java.util.Random().nextInt(2000) * 10_000; // new land, also in the Nether, clear of earlier runs
        site = new BlockPos(far, Y, 0);
        BooleanSupplier wait = () -> false;

        step("site", () -> {
            // The world is shared with GatewaySelfTest, which builds where the player is.
            String place = System.getenv("GATEWAYS_TEST_HOME");
            String[] xyz = place == null ? null : place.split(",");
            home = xyz == null ? player().position()
                    : new Vec3(Double.parseDouble(xyz[0]), Double.parseDouble(xyz[1]), Double.parseDouble(xyz[2]));
            homeLevel = xyz == null ? player().serverLevel() : overworld;
            player().setGameMode(GameType.CREATIVE);
            fill(site.offset(-12, -1, -4), site.offset(12, -1, 24), Blocks.STONE);
            fill(site.offset(-12, 0, -4), site.offset(12, 12, 24), Blocks.AIR);
            biome(site, "plains");
            player().teleportTo(overworld, far + 1.0, Y, 0.5, 0.0F, 0.0F);
        }, () -> mc.level.getBlockState(site.offset(12, -1, 24)).is(Blocks.STONE)
                && mc.level.getBlockState(site.offset(-12, -1, -4)).is(Blocks.STONE), 600, () -> {
        });
        step("site drawn", () -> {
        }, wait, 60, () -> {
        });

        // A new portal: its other end is made as soon as it is lit.
        step("light", () -> {
            a = frame(overworld, site.offset(0, 0, 5), 2, 3, false);
            builtBefore = NetherPortals.built;
            light(a, false);
            check("lit: vanilla's portal blocks are in it", overworld.getBlockState(a.min()).is(Blocks.NETHER_PORTAL));
        }, () -> partner(a) != null, 1200, () -> {
            b = partner(a);
            check("lit: linked with a portal in the Nether after " + ticks + " ticks (" + b + ")", b != null && b.dimension() == Level.NETHER);
            check("lit: that one is new and the same size", b != null && b.sameSize(a) && NetherPortals.built == builtBefore + 1);
            check("lit: where vanilla looks for it", b != null && Math.abs(b.min().getX() - a.min().getX() / 8) <= 16
                    && Math.abs(b.min().getZ() - a.min().getZ() / 8) <= 16);
            onServer(() -> check("lit: a whole portal of normal blocks", NetherFrames.detect(nether, b.min()).map(b::equals).orElse(false)));
            purpleBefore = purple(mc, "portal_before.png");
        });
        step("see through", () -> {
        }, () -> ClientPortals.isHidden(a), 600, () -> check("view: opens (" + GatewayClient.openViewports() + ", "
                + GatewayClient.chunksReceived() + " chunks) after " + ticks + " ticks", ClientPortals.isHidden(a)));
        step("settle", () -> {
        }, wait, 100, () -> {
            double purple = purple(mc, "portal_through.png");
            check("view: drawn, without GL errors (" + PortalRenderer.portalsDrawn + ")", PortalRenderer.portalsDrawn == 1 && PortalRenderer.glErrors == 0);
            check(String.format("view: the purple is gone (%.2f before, %.2f now)", purpleBefore, purple), purpleBefore > 0.5 && purple < 0.1);
            check("view: the blocks are still there", mc.level.getBlockState(a.min()).is(Blocks.NETHER_PORTAL));
            fire();
        });
        step("far particles", () -> {
        }, wait, 80, () -> {
            particles("view", mc);
            purple(mc, "portal_fire.png");
        });
        effects("view", mc);

        step("pig and item", () -> {
            Pig walker = new Pig(EntityType.PIG, overworld);
            walker.moveTo(a.center().x - 0.4, Y, a.center().z - 0.7, 0.0F, 0.0F);
            walker.setPersistenceRequired();
            walker.setDeltaMovement(0.0, 0.1, 0.8);
            overworld.addFreshEntity(walker);
            pig = walker.getUUID();
            ItemEntity thrown = new ItemEntity(overworld, a.center().x + 0.4, Y + 1.0, a.center().z - 1.5, new ItemStack(Items.DIAMOND, 3), 0.0, 0.1, 0.4);
            thrown.setNeverPickUp();
            overworld.addFreshEntity(thrown);
            item = thrown.getUUID();
        }, wait, 20, () -> onServer(() -> {
            check("pig: walked through, once (" + place(pig) + ")", one(pig));
            check("item: flew through, once (" + place(item) + ")", one(item));
            for (UUID id : List.of(pig, item)) {
                Entity entity = nether.getEntity(id) != null ? nether.getEntity(id) : overworld.getEntity(id);
                if (entity != null) {
                    entity.discard();
                }
            }
        }));
        step("stand inside", () -> {
            travels = GatewayTravel.travels;
            player().teleportTo(overworld, a.center().x, Y, a.center().z - 0.2, 0.0F, 0.0F);
        }, wait, 60, () -> check("standing in the portal: nobody is sent (creative, where vanilla does at once)",
                mc.level.dimension() == Level.OVERWORLD && mc.player.spinningEffectIntensity == 0.0F));
        step("walk", () -> {
            player().teleportTo(overworld, a.center().x, Y, a.center().z - 2.0, 0.0F, 0.0F);
            loadingScreens = 0;
        }, () -> {
            if (ticks > 20 && mc.level.dimension() == Level.OVERWORLD) {
                mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + 0.2);
            }
            return mc.level.dimension() == Level.NETHER;
        }, 200, () -> {
            check("walk: in the Nether, without a loading screen", mc.level.dimension() == Level.NETHER && loadingScreens == 0);
            check("walk: out of the partner (" + mc.player.position() + ")", mc.player.position().distanceTo(b.center()) < 3.0);
        });
        step("stay", () -> {
        }, wait, 120, () -> {
            check("walk: went once and stays (" + (GatewayTravel.travels - travels) + ")",
                    mc.level.dimension() == Level.NETHER && GatewayTravel.travels == travels + 1);
            check("walk: the view back is open and clear", ClientPortals.isHidden(b) && GatewayClient.openViewports() == 1);
            mc.player.setYRot(180.0F);
            mc.player.setPos(b.center().x, mc.player.getY(), b.center().z + 1.9);
        });
        step("look back", () -> {
        }, wait, 40, () -> {
            double purple = purple(mc, "portal_back.png");
            check(String.format("view back: no purple (%.2f)", purple), purple < 0.1);
        });
        rain(mc, "view back", "portal_rain");
        step("clear again", () -> overworld.setWeatherParameters(100_000, 0, false, false), wait, 120, () -> {
        });
        step("walk back", () -> {
        }, () -> {
            if (mc.level.dimension() == Level.NETHER) {
                mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() - 0.2);
            }
            return mc.level.dimension() == Level.OVERWORLD;
        }, 200, () -> check("walk back: to the first portal", mc.level.dimension() == Level.OVERWORLD && mc.player.position().distanceTo(a.center()) < 3.0));

        // Aiming, and things put into the opening.
        step("aim", () -> {
            overworld.setBlockAndUpdate(a.min().offset(0, 1, 1), Blocks.STONE.defaultBlockState()); // right behind it, not to be seen
            player().teleportTo(overworld, a.min().getX() + 0.5, Y, a.center().z - 1.5, 0.0F, 0.0F);
        }, wait, 60, () -> {
            var hit = aim(mc, 0.0F);
            check("aim: neither the portal nor what is hidden behind it (" + describe(mc, hit) + ")", hit.getType() == HitResult.Type.MISS
                    && Math.abs(hit.getLocation().z - a.center().z) < 0.01);
            mc.gameMode.startDestroyBlock(a.min().above(), Direction.NORTH); // as if aimed at
            hit = aim(mc, 50.0F);
            check("aim: the lower edge of the frame, in front (" + describe(mc, hit) + ")", hit instanceof BlockHitResult block
                    && block.getType() == HitResult.Type.BLOCK && block.getBlockPos().equals(a.min().below()));
        });
        step("rail in it", () -> {
            check("aim: a portal block cannot be broken in creative", overworld.getBlockState(a.min().above()).is(Blocks.NETHER_PORTAL));
            ItemStack bucket = new ItemStack(Items.WATER_BUCKET);
            player().setXRot(0.0F);
            bucket.use(overworld, player(), InteractionHand.MAIN_HAND);
            check("aim: a bucket pours nothing behind it", overworld.getFluidState(a.min().offset(0, 1, 0)).isEmpty()
                    && overworld.getBlockState(a.min().offset(0, 1, 1)).is(Blocks.STONE) && partner(a) != null);
            overworld.setBlockAndUpdate(a.min().offset(0, 1, 1), Blocks.AIR.defaultBlockState());
            player().setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.RAIL, 64));
        }, wait, 20, () -> {
            var hit = aim(mc, 50.0F);
            if (hit instanceof BlockHitResult block) {
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, block);
            }
            check("rail: the player's own game puts it there at once, and keeps the portal", mc.level.getBlockState(a.min()).is(Blocks.RAIL)
                    && mc.level.getBlockState(a.min().above()).is(Blocks.NETHER_PORTAL) && mc.level.getBlockState(a.min().east()).is(Blocks.NETHER_PORTAL));
        });
        step("rail stays", () -> {
        }, wait, 40, () -> {
            onServer(() -> {
                check("rail: in the opening (" + overworld.getBlockState(a.min()) + ")", overworld.getBlockState(a.min()).is(Blocks.RAIL));
                check("rail: the pair is still linked, the rest full of portal blocks", b.equals(partner(a)) && inside(overworld, a, Blocks.NETHER_PORTAL) == 5);
            });
            check("rail: still seen through", ClientPortals.isHidden(a) && GatewayClient.openViewports() == 1);
            purple(mc, "portal_rail.png");
        });
        step("rail ride", () -> {
            for (int i = 1; i <= 4; i++) {
                overworld.setBlockAndUpdate(a.min().north(i), Blocks.RAIL.defaultBlockState());
            }
            for (int i = 0; i <= 5; i++) {
                if (i > 0) {
                    nether.setBlockAndUpdate(b.min().offset(0, -1, i), Blocks.STONE.defaultBlockState());
                    nether.setBlockAndUpdate(b.min().offset(0, 0, i), Blocks.AIR.defaultBlockState());
                    nether.setBlockAndUpdate(b.min().offset(0, 1, i), Blocks.AIR.defaultBlockState());
                }
                nether.setBlockAndUpdate(b.min().south(i), Blocks.RAIL.defaultBlockState());
            }
            player().teleportTo(overworld, a.min().getX() + 3.5, Y, a.center().z - 3.0, 0.0F, 0.0F); // off the track
            var cart = new net.minecraft.world.entity.vehicle.Minecart(overworld, a.min().getX() + 0.5, Y, a.min().getZ() - 2.5);
            cart.setDeltaMovement(0.0, 0.0, 0.4);
            overworld.addFreshEntity(cart);
            item = cart.getUUID();
        }, wait, 60, () -> onServer(() -> {
            Entity cart = nether.getEntity(item);
            check("rail: a minecart rides through on them (" + place(item) + ")", one(item) && cart.getZ() > b.center().z + 1.0
                    && Math.abs(cart.getX() - b.min().getX() - 0.5) < 0.1 && Math.abs(cart.getY() - b.min().getY()) < 0.2);
            if (cart != null) {
                cart.discard();
            }
            check("rail: in both ends, still linked", b.equals(partner(a)) && inside(nether, b, Blocks.NETHER_PORTAL) == 5);
            overworld.destroyBlock(a.min(), false);
            nether.destroyBlock(b.min(), false);
        }));
        step("rail gone", () -> {
        }, wait, 20, () -> onServer(() -> {
            check("rail: portal blocks again where it was, still linked", b.equals(partner(a))
                    && inside(overworld, a, Blocks.NETHER_PORTAL) == 6 && inside(nether, b, Blocks.NETHER_PORTAL) == 6);
            for (int i = 1; i <= 4; i++) {
                overworld.setBlockAndUpdate(a.min().north(i), Blocks.AIR.defaultBlockState());
            }
            // For "break": with things in it, on both sides of the last portal blocks, the rest must go out as well.
            overworld.setBlockAndUpdate(a.min().east(), Blocks.TORCH.defaultBlockState());
            overworld.setBlockAndUpdate(a.min().above(2), Blocks.CHAIN.defaultBlockState());
            check("torch and chain: still linked", b.equals(partner(a)));
            player().setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        }));

        // Breaking and lighting again.
        step("break", () -> {
            player().teleportTo(overworld, far + 1.0, Y, 0.5, 0.0F, 0.0F);
            overworld.destroyBlock(a.min().below(), false);
        }, wait, 60, () -> onServer(() -> {
            check("break: the link is gone, and the portal", partner(a) == null && overworld.getBlockState(a.min()).isAir()
                    && inside(overworld, a, Blocks.NETHER_PORTAL) == 0);
            overworld.setBlockAndUpdate(a.min().east(), Blocks.AIR.defaultBlockState());
            overworld.setBlockAndUpdate(a.min().above(2), Blocks.AIR.defaultBlockState());
            check("break: the other one is still lit", nether.getBlockState(b.min()).is(Blocks.NETHER_PORTAL));
        }));
        step("light again", () -> {
            overworld.setBlockAndUpdate(a.min().below(), Blocks.OBSIDIAN.defaultBlockState());
            builtBefore = NetherPortals.built;
            light(a, false);
        }, () -> partner(a) != null, 600, () -> check("light again: the same partner after " + ticks + " ticks, none built",
                b.equals(partner(a)) && NetherPortals.built == builtBefore));

        // Another size, next to it: the nearest free one does not fit, so it gets its own.
        step("bigger", () -> {
            other = frame(overworld, site.offset(5, 0, 8), 4, 5, true);
            light(other, false);
        }, () -> partner(other) != null, 1200, () -> {
            GatewayFrame there = partner(other);
            check("bigger: a partner its size after " + ticks + " ticks (" + there + ")", there != null && there.sameSize(other));
            check("bigger: the first pair is untouched", b.equals(partner(a)));
        });

        // No room at all on the other side: both ends get a platform of their own, the second not through the first.
        step("no room", () -> {
            site = site.offset(9000, 0, 0);
            fill(site.offset(-12, -1, -4), site.offset(12, -1, 24), Blocks.STONE);
            fill(site.offset(-12, 0, -4), site.offset(12, 12, 24), Blocks.AIR);
            BlockPos there = new BlockPos((far + 9000) / 8, 0, 0);
            fillIn(nether, there.offset(-20, 1, -20), there.offset(20, 126, 20), Blocks.NETHERRACK);
            player().teleportTo(overworld, site.getX() + 1.0, Y, 0.5, 0.0F, 0.0F);
            oldA = frame(overworld, site.offset(0, 0, 5), 2, 3, false);
            light(oldA, false);
            other = frame(overworld, site.offset(5, 0, 8), 4, 5, true);
            light(other, false);
        }, () -> partner(oldA) != null && partner(other) != null, 600, () -> onServer(() -> {
            GatewayFrame first = partner(oldA);
            GatewayFrame second = partner(other);
            check("no room: both have a whole partner (" + first + ", " + second + ")", first != null && second != null
                    && NetherFrames.detect(nether, first.min()).map(first::equals).orElse(false)
                    && NetherFrames.detect(nether, second.min()).map(second::equals).orElse(false));
            site = site.offset(-9000, 0, 0);
            player().teleportTo(overworld, site.getX() + 1.0, Y, 0.5, 0.0F, 0.0F);
        }));
        step("back at the site", () -> {
        }, () -> mc.level.getBlockState(site.below()).is(Blocks.STONE), 200, () -> {
        });

        // Sneaking keeps a portal as it is.
        step("sneak", () -> {
            other = frame(overworld, site.offset(-7, 0, 8), 2, 3, true);
            light(other, true);
        }, wait, 100, () -> onServer(() -> check("sneak: lit, but not linked", NetherFrames.detect(overworld, other.min()).isPresent()
                && partner(other) == null && GatewayData.get(server).isPlain(other))));

        // Portals from before the mod: 3000 blocks on, one pair that fits and one that does not.
        step("old portals", () -> {
            site = site.offset(3000, 0, 0);
            fill(site.offset(-12, -1, -4), site.offset(12, -1, 24), Blocks.STONE);
            fill(site.offset(-12, 0, -4), site.offset(12, 12, 24), Blocks.AIR);
            oldA = frame(overworld, site.offset(0, 0, 5), 2, 3, false);
            fillPortal(overworld, oldA);
            BlockPos there = new BlockPos((far + 3000) / 8, 100, 0);
            fillIn(nether, there.offset(-3, -1, -3), there.offset(4, 6, 4), Blocks.AIR);
            fillIn(nether, there.offset(-3, -1, -3), there.offset(4, -1, 4), Blocks.NETHERRACK);
            oldB = frame(nether, there, 2, 3, true);
            fillPortal(nether, oldB);
            builtBefore = NetherPortals.built;
            player().teleportTo(overworld, site.getX() + 1.0, Y, 0.5, 0.0F, 0.0F);
        }, () -> partner(oldA) != null, 800, () -> check("old portals: linked with each other after " + ticks + " ticks, none built",
                oldB.equals(partner(oldA)) && NetherPortals.built == builtBefore));
        step("old portals that do not fit", () -> {
            site = site.offset(3000, 0, 0);
            fill(site.offset(-12, -1, -4), site.offset(12, -1, 24), Blocks.STONE);
            fill(site.offset(-12, 0, -4), site.offset(12, 12, 24), Blocks.AIR);
            oldA = frame(overworld, site.offset(0, 0, 5), 3, 3, false);
            fillPortal(overworld, oldA);
            BlockPos there = new BlockPos((far + 6000) / 8, 100, 0);
            fillIn(nether, there.offset(-3, -1, -3), there.offset(4, 6, 4), Blocks.AIR);
            fillIn(nether, there.offset(-3, -1, -3), there.offset(4, -1, 4), Blocks.NETHERRACK);
            oldB = frame(nether, there, 2, 3, true);
            fillPortal(nether, oldB);
            player().teleportTo(overworld, site.getX() + 1.0, Y, 0.5, 0.0F, 0.0F);
        }, wait, 200, () -> check("old portals of different sizes: left alone, none built", partner(oldA) == null && NetherPortals.built == builtBefore));
        step("vanilla travel", () -> {
            travels = GatewayTravel.travels;
            player().teleportTo(overworld, oldA.center().x, Y, oldA.center().z, 0.0F, 0.0F);
        }, () -> mc.level.dimension() == Level.NETHER && mc.player.position().distanceTo(oldB.center()) < 4.0, 200, () -> check("old portals of different sizes: vanilla still takes the player ("
                + mc.player.position() + ")", mc.level.dimension() == Level.NETHER && GatewayTravel.travels == travels
                && mc.player.position().distanceTo(oldB.center()) < 4.0));

        step("setting off", () -> GatewayConfig.netherPortals(false), wait, 45, () -> onServer(() -> {
            check("setting off: no pairs left", GatewayData.get(server).all().stream().noneMatch(g -> g.frame().nether()));
        }));
        step("home", () -> player().teleportTo(homeLevel, home.x, home.y, home.z, 0.0F, 0.0F), wait, 40, () -> {
            check("home: alive and there", !mc.player.isDeadOrDying() && mc.player.position().distanceTo(home) < 8.0);
            GatewayConfig.netherPortals(true); // only here, where none of the portals above is near
        });
    }

    // ------------------------------------------------------------------ under real shader packs

    private static java.util.concurrent.CompletableFuture<Void> starting;
    private static volatile long lastFrame;
    /** Time of the frames since the last {@link #watchFrames}, in ms. */
    private static final List<Double> frames = new ArrayList<>();
    private static float[] seen;

    /** Straight ahead, whatever the mouse does meanwhile: with the player looking up, the F5 camera touches the ground and the frame. */
    @SubscribeEvent
    public static void beforeFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        net.minecraft.client.player.LocalPlayer player = Minecraft.getInstance().player;
        if (ENABLED && SeamProbe.CAMERA && player != null) {
            player.setYRot(cameraYaw);
            player.setXRot(cameraPitch);
            player.yRotO = cameraYaw;
            player.xRotO = cameraPitch;
        }
    }

    @SubscribeEvent
    public static void onFrame(net.neoforged.neoforge.client.event.RenderFrameEvent.Post event) {
        if (ENABLED && SeamProbe.ENABLED) {
            if (SeamProbe.CAMERA) {
                FlashProbe.frame(Minecraft.getInstance());
                return;
            }
            SeamProbe.frame(Minecraft.getInstance());
        }
        if (ENABLED && (END || !PACKS.isEmpty())) {
            long now = System.nanoTime();
            if (lastFrame != 0L) {
                frames.add((now - lastFrame) / 1.0e6);
                explainSlowFrame((now - lastFrame) / 1.0e6);
            }
            lastFrame = now;
        }
    }

    /** Frames longer than this are taken apart in the log. */
    private static final double SLOW_MS = Trips.COUNT > 0 ? 11.0 : 30.0;

    /** {@code GATEWAYS_TRIPS=8}: only so many walks through the first pack's portal and back, each one's slowest frames in the log. */
    private static final class Trips {
        static final int COUNT = System.getenv("GATEWAYS_TRIPS") == null ? 0 : Integer.parseInt(System.getenv("GATEWAYS_TRIPS"));
    }

    private static boolean turning;
    private static double turned;

    /** With the keys, as a player would: what comes from really walking is not there when the test moves them. */
    private static void gait(Minecraft mc, String gait) {
        mc.options.keyUp.setDown(!gait.isEmpty());
        mc.options.keySprint.setDown(gait.equals("sprinting"));
        mc.options.keyShift.setDown(gait.equals("sneaking"));
        turning = gait.equals("turning");
        turned = 0.0;
        boolean flying = gait.equals("flying");
        if (mc.player.getAbilities().flying != flying) {
            mc.player.getAbilities().flying = flying;
            mc.player.onUpdateAbilities();
        }
    }

    /** Between ticks, like the mouse: to and fro. */
    @SubscribeEvent
    public static void onTurn(net.neoforged.neoforge.client.event.RenderFrameEvent.Pre event) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (ENABLED && turning && player != null) {
            double to = 14.0 * Math.sin(System.nanoTime() / 1.0e9 * 5.0);
            player.turn((to - turned) / 0.15, (to - turned) * 0.4 / 0.15);
            turned = to;
        }
    }

    /** Aetherion takes them in only when asked, after a walk into another world. */
    private static boolean knowsCommands(Minecraft mc) {
        return mc.getConnection().getCommands().getRoot().getChild("gamemode") != null;
    }

    private static final String[] GAITS = {"walking", "sprinting", "turning", "sneaking", "flying"};

    private static void trips(Minecraft mc) {
        List<Double> worst = new ArrayList<>();
        step("trips, room", () -> {
            BlockPos p = b.min(); // to walk in, whatever land it is
            fillIn(nether, p.offset(-1, 0, -6), p.offset(2, 3, -1), Blocks.AIR);
            fillIn(nether, p.offset(-1, 0, 1), p.offset(2, 3, 8), Blocks.AIR);
            fillIn(nether, p.offset(-1, -1, -6), p.offset(2, -1, -1), Blocks.NETHERRACK);
            fillIn(nether, p.offset(-1, -1, 1), p.offset(2, -1, 8), Blocks.NETHERRACK);
        }, () -> false, 20, () -> {
        });
        for (int k = 0; k < Trips.COUNT * 2; k++) {
            boolean in = k % 2 == 0;
            int trip = k / 2;
            String gait = GAITS[k / 2 % GAITS.length];
            String name = "trip " + (k / 2 + 1) + (in ? " in " : " back ") + gait;
            step(name + ", before", () -> {
            }, () -> false, 20, () -> {
                gait(mc, "");
                mc.player.setPos((in ? a : b).center().x, (in ? a : b).min().getY(), (in ? a : b).center().z + (in ? -3.0 : 3.0));
                mc.player.setDeltaMovement(Vec3.ZERO);
                mc.player.setYRot(in ? 0.0F : 180.0F);
            });
            step(name + ", in front", () -> {
                // In time for the hand to be up again: a tool with a slow swing, a block, nothing.
                player().setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(
                        List.of(net.minecraft.world.item.Items.DIAMOND_PICKAXE, net.minecraft.world.item.Items.GRASS_BLOCK,
                                net.minecraft.world.item.Items.AIR).get(trip % 3)));
                player().setItemInHand(net.minecraft.world.InteractionHand.OFF_HAND, new net.minecraft.world.item.ItemStack(
                        trip % 2 == 0 ? net.minecraft.world.item.Items.SHIELD : net.minecraft.world.item.Items.AIR));
            }, () -> false, 20, () -> {
                watchFrames();
                gait(mc, gait);
                TwitchProbe.begin((in ? a : b).center(), (in ? b : a).center());
            });
            step(name, () -> {
            }, TwitchProbe::crossed, 200, () -> {
            });
            step(name + ", on", () -> {
            }, () -> false, 8, () -> {
                String jumped = TwitchProbe.end(name);
                check(name + ": camera and hand move on smoothly" + (jumped.isEmpty() ? "" : ", jumped:" + jumped), jumped.isEmpty());
                gait(mc, "");
            });
            step(name + ", arrived", () -> {
            }, () -> false, 12, () -> {
                worst.add(slowest(name));
                check(name + ": on the other side", mc.player.position().distanceTo((in ? b : a).center()) < 12.0
                        && mc.level.dimension() == (in ? b : a).dimension() && knowsCommands(mc));
            });
        }
        step("trips", () -> overworld.destroyBlock(a.min().below(), false), () -> false, 20, () -> {
            worst.sort(null);
            LOGGER.info(String.format("[gateways-portaltest] slowest frame of each walk: middle %.1f ms, longest %.1f ms, %s", worst.get(worst.size() / 2),
                    worst.get(worst.size() - 1), worst.stream().map(d -> String.format("%.0f", d)).toList()));
        });
    }
    /** What the render thread was doing during the current frame, a sample every 2 ms or so. */
    private static final List<StackTraceElement[]> samples = new ArrayList<>();
    private static long gcMillis;

    /** Watches what the render thread does, for {@link #explainSlowFrame}. */
    private static void startStallWatch() {
        Thread render = Thread.currentThread();
        Thread watch = new Thread(() -> {
            while (render.isAlive()) {
                try {
                    Thread.sleep(2L);
                } catch (InterruptedException e) {
                    return;
                }
                StackTraceElement[] stack = render.getStackTrace();
                synchronized (samples) {
                    if (samples.size() < 2000) {
                        samples.add(stack);
                    }
                }
            }
        }, "stall watch");
        watch.setDaemon(true);
        watch.start();
    }

    /** At the end of a frame: if it was slow, logs where its time went, by the innermost frames of the two mods and the game. */
    private static void explainSlowFrame(double millis) {
        long gc = 0L;
        for (var bean : java.lang.management.ManagementFactory.getGarbageCollectorMXBeans()) {
            gc += bean.getCollectionTime();
        }
        synchronized (samples) {
            if (millis > SLOW_MS && !samples.isEmpty()) {
                java.util.Map<String, Integer> places = new java.util.HashMap<>();
                for (StackTraceElement[] stack : samples) {
                    // The two mods' own frames say what for; without any, the game's do. The text patching's inner frames say nothing.
                    StringBuilder text = new StringBuilder();
                    for (String mods : new String[] {"com.NiceMan9018", "net.minecraft"}) {
                        int n = 0;
                        for (StackTraceElement at : stack) {
                            String type = at.getClassName();
                            if (text.length() < 400 && type.startsWith(mods) && !type.endsWith("GlslPatcher") && n++ < 6) {
                                text.append(" < ").append(type.substring(type.lastIndexOf('.') + 1)).append('.').append(at.getMethodName())
                                        .append(':').append(at.getLineNumber());
                            }
                        }
                        if (n > 0) {
                            break;
                        }
                    }
                    places.merge(text.toString(), 1, Integer::sum);
                }
                LOGGER.info(String.format("[gateways-portaltest] SLOW FRAME %.0f ms in \"%s\", %d samples, gc %d ms", millis,
                        at < steps.size() ? steps.get(at).name() : "", samples.size(), gc - gcMillis));
                places.entrySet().stream().sorted(java.util.Map.Entry.<String, Integer>comparingByValue().reversed()).limit(12)
                        .forEach(e -> LOGGER.info("[gateways-portaltest]   {} x {}", e.getValue(), e.getKey()));
            }
            samples.clear();
        }
        gcMillis = gc;
    }

    private static void watchFrames() {
        frames.clear();
        lastFrame = 0L;
    }

    private static double slowest(String what) {
        List<Double> sorted = new ArrayList<>(frames);
        sorted.sort(java.util.Comparator.reverseOrder());
        double sum = sorted.stream().mapToDouble(d -> d).sum();
        LOGGER.info(String.format("[gateways-portaltest] %s: %d MiB of video memory free, %d frames, %.0f fps, slowest %s ms", what,
                com.NiceMan9018.AetherionCore.aetherion_core.shader.pipeline.VideoMemory.availableBytes() >> 20, sorted.size(),
                sorted.size() * 1000.0 / Math.max(sum, 1.0),
                sorted.stream().limit(8).map(d -> String.format("%.0f", d)).toList()));
        return sorted.isEmpty() ? 0.0 : sorted.get(0);
    }

    /** Mean colour of the upper and the lower middle of the picture (r, g, b each), without hand and hotbar. */
    private static float[] colours(Minecraft mc, String name) {
        try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            java.nio.file.Path folder = mc.gameDirectory.toPath().resolve("screenshots");
            java.nio.file.Files.createDirectories(folder);
            image.writeToFile(folder.resolve(name + ".png"));
            float[] out = new float[6];
            for (int half = 0; half < 2; half++) {
                int from = image.getHeight() * (half == 0 ? 15 : 55) / 100;
                int to = image.getHeight() * (half == 0 ? 35 : 75) / 100;
                int n = 0;
                for (int x = image.getWidth() * 35 / 100; x < image.getWidth() * 60 / 100; x++) {
                    for (int y = from; y < to; y++) {
                        int c = image.getPixelRGBA(x, y);
                        for (int i = 0; i < 3; i++) {
                            out[half * 3 + i] += c >> 8 * i & 255;
                        }
                        n++;
                    }
                }
                for (int i = 0; i < 3; i++) {
                    out[half * 3 + i] /= n;
                }
            }
            return out;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void sameColours(String what, float[] now) {
        sameColours(what, now, 6);
    }

    /** @param values 6, or 3 for the upper half only */
    private static void sameColours(String what, float[] now, int values) {
        float worst = 0.0F;
        for (int i = 0; i < values; i++) {
            worst = Math.max(worst, Math.abs(now[i] - seen[i]));
        }
        check(what + String.format(": looks the same through the portal and there (off by %.0f; %s, %s)", worst,
                java.util.Arrays.toString(seen), java.util.Arrays.toString(now)), worst < 20.0F);
    }

    // ------------------------------------------------------------------ End portals

    private static ServerLevel end;
    private static Vec3 above;

    /** An End portal over a pit in a stone floor, all eyes but one in; {@code min} is its lowest portal block. */
    private static void endFrame(BlockPos min) {
        fill(min.offset(-12, -6, -12), min.offset(14, -1, 14), Blocks.STONE);
        fill(min.offset(-12, 0, -12), min.offset(14, 10, 14), Blocks.AIR);
        fill(min.offset(0, -4, 0), min.offset(2, -1, 2), Blocks.AIR);
        for (int i = 0; i < 3; i++) {
            eye(min.offset(i, 0, -1), Direction.SOUTH, true);
            eye(min.offset(i, 0, 3), Direction.NORTH, true);
            eye(min.offset(-1, 0, i), Direction.EAST, true);
            eye(min.offset(3, 0, i), Direction.WEST, i != 1);
        }
    }

    private static void eye(BlockPos pos, Direction facing, boolean eye) {
        overworld.setBlock(pos, Blocks.END_PORTAL_FRAME.defaultBlockState().setValue(EndPortalFrameBlock.FACING, facing)
                .setValue(EndPortalFrameBlock.HAS_EYE, eye), Block.UPDATE_CLIENTS);
    }

    private static GatewayFrame lastEye(BlockPos min, boolean sneaking) {
        ServerPlayer player = player();
        ItemStack eye = new ItemStack(Items.ENDER_EYE);
        BlockPos pos = min.offset(3, 0, 1);
        player.setShiftKeyDown(sneaking);
        player.setItemInHand(InteractionHand.MAIN_HAND, eye);
        player.gameMode.useItemOn(player, player.serverLevel(), eye, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(pos).add(0.0, 0.3, 0.0), Direction.UP, pos, false));
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(false);
        return EndFrames.detect(overworld, min).orElse(null);
    }

    /** It hits whoever floats down, which is its good right, but not what is tested. The fight makes a new one in a minute. */
    private static void noDragon() {
        List.copyOf(end.getDragons()).forEach(Entity::discard);
    }

    private static void hover(Minecraft mc, Vec3 at) {
        mc.player.getAbilities().flying = true;
        mc.player.onUpdateAbilities();
        mc.player.setDeltaMovement(Vec3.ZERO);
        mc.player.setPos(at);
        mc.player.setYRot(0.0F);
        mc.player.setXRot(90.0F);
    }

    private static void endScript(Minecraft mc) {
        BooleanSupplier wait = () -> false;
        end = server.getLevel(Level.END);
        int far = 100_000 + new java.util.Random().nextInt(2000) * 10_000;
        List<String> looks = new ArrayList<>(List.of(""));
        if (!PACKS.isEmpty()) {
            looks.addAll(copyPacks(mc));
            startStallWatch();
        }
        step("home", () -> {
            home = player().position();
            homeLevel = player().serverLevel();
            player().setGameMode(GameType.CREATIVE);
            overworld.setDayTime(6000);
            overworld.setWeatherParameters(100_000, 0, false, false);
        }, wait, 5, () -> {
        });
        for (int i = 0; i < looks.size(); i++) {
            String pack = looks.get(i);
            String name = pack.isEmpty() ? "no pack" : "pack " + i;
            String picture = "end" + i;
            int x = far + i * 3000;
            step(name + " site", () -> {
                site = new BlockPos(x, Y, 0);
                endFrame(site);
                player().teleportTo(overworld, x + 1.5, Y, -4.0, 0.0F, 40.0F);
            }, () -> mc.level.dimension() == Level.OVERWORLD && mc.level.getBlockState(site.offset(14, -1, 14)).is(Blocks.STONE), 600, () -> {
                if (!pack.isEmpty()) {
                    com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager.select(pack, m -> LOGGER.info("[gateways-portaltest] {}", m));
                }
            });
            step(name + " settled", () -> {
            }, wait, pack.isEmpty() ? 60 : 260, PortalSelfTest::watchFrames);
            step(name + " last eye", () -> a = lastEye(site, false), () -> a != null && ClientPortals.isHidden(a), 1200, () -> {
                check(name + ": lit, linked and seen through after " + ticks + " ticks", a != null && EndFrames.EXIT.equals(partner(a))
                        && ClientPortals.isHidden(a));
                check(name + ": the portal blocks are still there", mc.level.getBlockState(site).is(Blocks.END_PORTAL));
            });
            step(name + " from the edge", () -> {
            }, wait, 100, () -> {
                colours(mc, picture + "_1_from_the_edge");
                above = a.center().add(0.0, 0.3, 0.0);
                hover(mc, above);
            });
            step(name + " above", () -> {
            }, wait, 100, () -> {
                hover(mc, above);
                seen = colours(mc, picture + "_2_through");
                check(name + ": drawn, without GL errors (" + PortalRenderer.portalsDrawn + ")", PortalRenderer.portalsDrawn == 1 && PortalRenderer.glErrors == 0
                        && ownPackWorks());
                check(name + ": still in the Overworld", mc.level.dimension() == Level.OVERWORLD);
                watchFrames();
                loadingScreens = 0;
                travels = GatewayTravel.travels;
            });
            step(name + " go in", () -> {
            }, () -> {
                if (mc.level.dimension() == Level.OVERWORLD) {
                    mc.player.setPos(mc.player.getX(), mc.player.getY() - 0.2, mc.player.getZ());
                }
                return mc.level.dimension() == Level.END;
            }, 200, () -> {
                check(name + ": in the End, without a loading screen", mc.level.dimension() == Level.END && loadingScreens == 0);
                check(name + ": high above the island (" + mc.player.position() + ")", mc.player.position().distanceTo(EndFrames.EXIT.center()) < 3.0);
                hover(mc, EndFrames.EXIT.center().add(0.0, 0.3, 0.0));
            });
            // The dragon's fog is only for players who are in the fight; without it the two views are the same.
            step(name + " dragon's fog", () -> {
            }, () -> mc.gui.getBossOverlay().shouldCreateWorldFog(), 60, () -> mc.gui.getBossOverlay().reset());
            step(name + " there", () -> {
            }, wait, 60, () -> {
                hover(mc, EndFrames.EXIT.center().add(0.0, 0.3, 0.0));
                double slow = slowest(name + " going in");
                if (!PACKS.isEmpty()) {
                    check(String.format("%s: no lag spike going in (%.0f ms)", name, slow), slow < 100.0);
                }
                sameColours(name + " End", colours(mc, picture + "_3_there"));
                check(name + ": went once, and nothing leads back up there (" + (GatewayTravel.travels - travels) + ")",
                        GatewayTravel.travels == travels + 1 && GatewayClient.openViewports() == 0);
                check(name + ": no Slow Falling for someone who can fly", !mc.player.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING));
                mc.player.setXRot(20.0F);
            });
            step(name + " look around", () -> {
            }, wait, 20, () -> colours(mc, picture + "_4_view"));
        }
        step("packs off", () -> {
        }, wait, 5, com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager::disable);

        // Falling in as in survival.
        step("back at the portal", () -> player().teleportTo(overworld, site.getX() + 1.5, Y, -4.0, 0.0F, 40.0F),
                () -> mc.level.dimension() == Level.OVERWORLD && ClientPortals.isHidden(a), 600, () -> {
        });
        step("pig and item", () -> {
            noDragon();
            Pig walker = new Pig(EntityType.PIG, overworld);
            walker.moveTo(a.center().x - 0.6, Y + 2.0, a.center().z, 0.0F, 0.0F);
            walker.setPersistenceRequired();
            overworld.addFreshEntity(walker);
            pig = walker.getUUID();
            ItemEntity thrown = new ItemEntity(overworld, a.center().x + 0.9, Y + 2.0, a.center().z + 0.9, new ItemStack(Items.DIAMOND, 3), 0.0, 0.0, 0.0);
            thrown.setNeverPickUp();
            overworld.addFreshEntity(thrown);
            item = thrown.getUUID();
        }, wait, 40, () -> onServer(() -> {
            Entity fallen = end.getEntity(pig);
            check("pig: fell through, once", fallen != null && overworld.getEntity(pig) == null);
            check("pig: falls slowly", fallen instanceof Pig p && p.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING));
            check("item: fell through, once", end.getEntity(item) != null && overworld.getEntity(item) == null);
        }));
        step("boat", () -> {
            var boat = new net.minecraft.world.entity.vehicle.Boat(overworld, a.center().x, Y + 1.5, a.center().z);
            overworld.addFreshEntity(boat);
            Pig rider = new Pig(EntityType.PIG, overworld);
            rider.moveTo(boat.position());
            rider.setPersistenceRequired();
            overworld.addFreshEntity(rider);
            rider.startRiding(boat, true);
            item = rider.getUUID();
        }, wait, 40, () -> onServer(() -> {
            Entity rider = end.getEntity(item);
            check("boat: its rider came through, falls on its own and slowly", rider instanceof Pig p && !p.isPassenger()
                    && p.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING) && overworld.getEntity(item) == null);
        }));
        step("jump", () -> {
            noDragon();
            // Boats of earlier runs stay in the saved world and pile up under the way in, and an Enderman may hit whoever lands.
            java.util.stream.StreamSupport.stream(end.getAllEntities().spliterator(), false)
                    .filter(e -> e instanceof net.minecraft.world.entity.vehicle.Boat || e instanceof net.minecraft.world.entity.monster.EnderMan).toList().forEach(Entity::discard);
            player().setGameMode(GameType.SURVIVAL);
            player().setHealth(20.0F);
            player().teleportTo(overworld, a.center().x, Y + 3.0, a.center().z, 0.0F, 60.0F);
            loadingScreens = 0;
        }, () -> mc.level.dimension() == Level.END, 200, () -> check("jump: in the End, without a loading screen",
                mc.level.dimension() == Level.END && loadingScreens == 0));
        step("way down", () -> {
        }, () -> ticks > 20 && landed(mc), 400, () -> {
            check("way down: on the island, unhurt, after " + ticks + " ticks (" + mc.player.position() + ", health " + mc.player.getHealth() + ")",
                    mc.player.onGround() && mc.player.getHealth() >= 20.0F && mc.player.getY() < 80.0 && mc.player.getY() > 40.0);
            colours(mc, "end_landed");
        });
        step("others got down", () -> player().setGameMode(GameType.CREATIVE), wait, 5, () -> onServer(() -> {
            for (UUID id : List.of(pig, item)) {
                Entity entity = end.getEntity(id);
                check((id == pig ? "pig" : "boat's rider") + ": unhurt (" + (entity instanceof Pig p ? p.getHealth() + " at " + p.position() + ", last hurt by "
                        + p.getLastDamageSource() : "gone") + ")", entity instanceof Pig p && p.isAlive() && p.getHealth() == p.getMaxHealth());
                if (entity != null) {
                    entity.discard();
                }
            }
        }));

        // Vanilla's own.
        step("sneak", () -> {
            site = site.offset(300, 0, 0);
            player().teleportTo(overworld, site.getX() + 1.5, Y, -4.0, 0.0F, 40.0F);
            endFrame(site);
            other = lastEye(site, true);
        }, wait, 100, () -> onServer(() -> check("sneak: lit, but not linked", other != null && partner(other) == null
                && GatewayData.get(server).isPlain(other))));
        step("vanilla travel", () -> {
            travels = GatewayTravel.travels;
            player().teleportTo(overworld, other.center().x, Y + 1.0, other.center().z, 0.0F, 0.0F);
        }, () -> mc.level.dimension() == Level.END && mc.player.position().distanceTo(new Vec3(100.5, 49.0, 0.5)) < 4.0, 200,
                () -> check("sneak: vanilla takes the player to the platform (" + mc.player.position() + ")", mc.level.dimension() == Level.END
                && GatewayTravel.travels == travels && mc.player.position().distanceTo(new Vec3(100.5, 49.0, 0.5)) < 4.0));

        // One from before the mod: nobody put in an eye.
        step("old portal", () -> {
            site = site.offset(300, 0, 0);
            endFrame(site);
            GatewayConfig.endPortals(false);
            fill(site, site.offset(2, 0, 2), Blocks.END_PORTAL);
            GatewayConfig.endPortals(true);
            player().teleportTo(overworld, site.getX() + 1.5, Y, -4.0, 0.0F, 40.0F);
            a = EndFrames.detect(overworld, site).orElse(null);
        }, () -> a != null && partner(a) != null, 300, () -> check("old portal: linked after " + ticks + " ticks", a != null && EndFrames.EXIT.equals(partner(a))));
        step("break", () -> overworld.setBlockAndUpdate(site, Blocks.AIR.defaultBlockState()), wait, 40,
                () -> onServer(() -> check("break: the link is gone", GatewayData.get(server).at(Level.OVERWORLD, site.offset(1, 0, 1)) == null)));
        step("setting off", () -> GatewayConfig.endPortals(false), wait, 45, () -> onServer(() ->
                check("setting off: no pairs left", GatewayData.get(server).all().stream().allMatch(g -> g.frame().axis() != Direction.Axis.Y))));
        step("home", () -> player().teleportTo(homeLevel, home.x, home.y, home.z, 0.0F, 0.0F), wait, 40, () -> {
            check("home: alive and there", !mc.player.isDeadOrDying() && mc.player.position().distanceTo(home) < 8.0);
            GatewayConfig.endPortals(true);
        });
    }

    private static List<String> copyPacks(Minecraft mc) {
        List<String> packs = new ArrayList<>();
        try (java.nio.file.DirectoryStream<java.nio.file.Path> found = java.nio.file.Files.newDirectoryStream(java.nio.file.Path.of(PACKS), "*.zip")) {
            for (java.nio.file.Path pack : found) {
                java.nio.file.Files.copy(pack, mc.gameDirectory.toPath().resolve("shaderpacks").resolve(pack.getFileName()),
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                packs.addAll(NativePack.isPack(pack) ? NativePack.idsOf(pack) : List.of(pack.getFileName().toString()));
            }
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        check("real packs found (" + packs + ")", !packs.isEmpty());
        return packs;
    }

    /** No pack in Aetherion's own format is chosen, or it runs: one that fails is switched off. */
    private static boolean ownPackWorks() {
        return NativePacks.glErrors == 0 && (NativePacks.current() == null || NativePacks.describe() != null);
    }

    private static void packScript(Minecraft mc) {
        BooleanSupplier wait = () -> false;
        List<String> packs = Trips.COUNT > 0 ? copyPacks(mc).subList(0, 1) : copyPacks(mc);
        startStallWatch();
        String at = System.getenv("GATEWAYS_TEST_SITE"); // the same place as an earlier run
        String openView = System.getenv("GATEWAYS_TEST_OPEN"); // a plain behind the exit, with this render distance
        int distance = mc.options.renderDistance().get();
        if (openView != null) {
            mc.options.renderDistance().set(Integer.parseInt(openView));
        }
        int far = at != null ? Integer.parseInt(at) : 100_000 + new java.util.Random().nextInt(2000) * 10_000;
        step("home", () -> {
            home = player().position();
            homeLevel = player().serverLevel();
            player().setGameMode(GameType.CREATIVE);
            overworld.setDayTime(6000);
            overworld.setWeatherParameters(100_000, 0, false, false);
        }, wait, 5, () -> {
        });
        for (int i = 0; i < packs.size(); i++) {
            String pack = packs.get(i);
            String name = "pack " + i;
            int x = far + i * 3000;
            step(name + " site", () -> {
                site = new BlockPos(x, Y, 0);
                fill(site.offset(-24, -1, -24), site.offset(24, -1, 40), Blocks.GRASS_BLOCK);
                fill(site.offset(-24, 0, -24), site.offset(24, 12, 40), Blocks.AIR);
                biome(site, i(name).equals("1") ? "snowy_plains" : "plains");
                for (int k = 0; k < 40; k++) {
                    overworld.setBlock(site.offset(k * 7 % 13 - 6, 0, k * 5 % 23 + 7), Blocks.SHORT_GRASS.defaultBlockState(), Block.UPDATE_CLIENTS);
                    overworld.setBlock(site.offset(k * 7 % 13 - 6, 0, 2 - k * 5 % 17), Blocks.SHORT_GRASS.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
                player().teleportTo(overworld, x + 1.0, Y, 0.5, 0.0F, 0.0F);
            }, () -> mc.level.dimension() == Level.OVERWORLD && mc.level.getBlockState(site.offset(12, -1, 24)).is(Blocks.GRASS_BLOCK), 600, () ->
                    com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager.select(pack, m -> LOGGER.info("[gateways-portaltest] {}", m)));
            step(name + " loaded", () -> {
            }, wait, 200, PortalSelfTest::watchFrames);
            step(name + " settled", () -> {
            }, wait, 60, () -> slowest(name + " " + pack + " without a portal"));
            step(name + " light", () -> {
                watchFrames();
                a = frame(overworld, site.offset(0, 0, 5), 2, 3, false);
                light(a, false);
            }, () -> ClientPortals.isHidden(a), 1200, () -> {
                b = partner(a);
                check(name + ": the view opens after " + ticks + " ticks", b != null && ClientPortals.isHidden(a));
                // The two pictures are a step apart: a bright lava fall beside the portal would leave the measured part.
                onServer(() -> {
                    for (BlockPos pos : BlockPos.betweenClosed(b.min().offset(-12, -6, -4), b.min().offset(12, 12, 12))) {
                        if (nether.getFluidState(pos).is(net.minecraft.tags.FluidTags.LAVA)) {
                            nether.setBlock(pos, Blocks.NETHERRACK.defaultBlockState(), 2);
                        }
                    }
                    if (openView != null) { // a plain past the end of the view: nothing hides where its terrain stops
                        fillIn(nether, b.min().offset(-20, -1, 1), b.min().offset(21, -1, 200), Blocks.NETHERRACK);
                        fillIn(nether, b.min().offset(-20, 0, 1), b.min().offset(21, 14, 200), Blocks.AIR);
                    }
                });
            });
            step(name + " look in", () -> {
            }, wait, 100, () -> {
                slowest(name + " opening the view");
                colours(mc, "pack" + i(name) + "_1_from_afar");
                watchFrames();
                player().connection.teleport(a.center().x, Y, a.center().z - 0.4, 0.0F, 0.0F);
            });
            step(name + " in front", () -> {
            }, wait, 100, () -> {
                slowest(name + " in front of the portal");
                fire();
            });
            if (Trips.COUNT > 0) {
                trips(mc);
                break;
            }
            step(name + " far particles", () -> {
            }, wait, 80, () -> {
                particles(name, mc);
                colours(mc, "pack" + i(name) + "_2_nether_fire");
                noFire();
            });
            effects(name, mc);
            step(name + " fire out", () -> { // long enough for the smoke to go
            }, noSparks(mc, 160), 160, () -> {
                seen = colours(mc, "pack" + i(name) + "_2_nether_through");
                watchFrames();
            });
            step(name + " walk in", () -> {
            }, () -> cross(mc, Level.NETHER, 0.2), 200, () -> check(name + ": in the Nether", mc.level.dimension() == Level.NETHER));
            step(name + " arrived", () -> {
            }, noSparks(mc, 40), 40, () -> {
                double slow = slowest(name + " walking in");
                check(String.format("%s: no lag spike walking in (%.0f ms)", name, slow), slow < 100.0);
                check(name + ": the game knows the server's commands", knowsCommands(mc));
                sameColours(name + " Nether", colours(mc, "pack" + i(name) + "_3_nether_there"));
                watchFrames();
            });
            if (openView != null) { // once the chunks past the view's end are there too
                step(name + " all there", () -> {
                }, noSparks(mc, 300), 300, () -> sameColours(name + " Nether, all chunks", colours(mc, "pack" + i(name) + "_3_nether_all")));
            }
            step(name + " turn round", () -> {
            }, wait, 1, () -> {
                onServer(() -> { // the Nether's ground can be anything
                    fillIn(nether, b.min().offset(-1, -1, 1), b.min().offset(2, -1, 5), Blocks.NETHERRACK);
                    fillIn(nether, b.min().offset(-1, 0, 1), b.min().offset(2, 2, 5), Blocks.AIR);
                });
                mc.player.setYRot(180.0F);
                mc.player.setPos(b.center().x, mc.player.getY(), b.center().z + 1.9);
            });
            step(name + " look back", () -> {
            }, wait, 120, () -> {
                slowest(name + " looking back");
                colours(mc, "pack" + i(name) + "_4_back_from_afar");
            });
            step(name + " closer", () -> {
            }, wait, 1, () -> mc.player.setPos(b.center().x, b.min().getY(), b.center().z + 0.4));
            step(name + " in front, back", () -> {
            }, noSparks(mc, 60), 60, () -> {
                seen = colours(mc, "pack" + i(name) + "_5_overworld_through");
                watchFrames();
            });
            step(name + " walk back", () -> {
            }, () -> cross(mc, Level.OVERWORLD, -0.2), 200, () -> check(name + ": back in the Overworld (" + mc.player.position() + ", portal " + b.center() + ")", mc.level.dimension() == Level.OVERWORLD));
            step(name + " back", () -> {
            }, noSparks(mc, 40), 40, () -> {
                double slow = slowest(name + " walking back");
                check(String.format("%s: no lag spike walking back (%.0f ms)", name, slow), slow < 100.0);
                sameColours(name + " Overworld", colours(mc, "pack" + i(name) + "_6_overworld_there"));
                check(name + ": no GL errors, all programs compiled", PortalRenderer.glErrors == 0
                        && com.NiceMan9018.AetherionCore.aetherion_core.shader.pipeline.PackPipelines.glErrors == 0
                        && com.NiceMan9018.AetherionCore.aetherion_core.shader.pipeline.PackPipelines.geometryFailures().isEmpty() && ownPackWorks());
            });
            // Last, as packs keep the ground wet for long: the same spot in the rain, through the portal and there.
            step(name + " to the Nether", () -> player().teleportTo(nether, b.center().x, b.min().getY(), b.center().z + 0.4, 180.0F, 0.0F),
                    () -> mc.level.dimension() == Level.NETHER && ClientPortals.isHidden(b), 600, () -> {
            });
            rain(mc, name, "pack" + i(name) + "_7_rain_through");
            step(name + " into the rain", () -> {
            }, () -> cross(mc, Level.OVERWORLD, -0.2), 200, () -> {
            });
            step(name + " in the rain", () -> {
            }, noSparks(mc, 40), 40, () -> sameColours(name + " rain", // the shadows of Bliss's clouds move over the ground
                    colours(mc, "pack" + i(name) + "_8_rain_there"), 3));
            step(name + " clear again", () -> {
                overworld.setWeatherParameters(100_000, 0, false, false);
                // The world is shared with the other tests, which count its pairs.
                nether.destroyBlock(b.min().below(), false);
                overworld.destroyBlock(a.min().below(), false);
            }, wait, 110, () -> onServer(() -> check(name + ": no pair left behind", partner(a) == null && partner(b) == null)));
        }
        step("home", () -> player().teleportTo(homeLevel, home.x, home.y, home.z, 0.0F, 0.0F), wait, 40, () -> {
            com.NiceMan9018.AetherionCore.aetherion_core.shader.ShaderPackManager.disable();
            mc.options.renderDistance().set(distance);
        });
    }

    // ---- weather and particles on the far side

    private static long before;
    private static int ownParticles;

    private static void biome(BlockPos site, String biome) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withLevel(overworld).withSuppressedOutput(), String.format(
                "fillbiome %d %d %d %d %d %d minecraft:%s", site.getX() - 14, Y - 4, site.getZ() - 8, site.getX() + 14, Y + 16, site.getZ() + 22, biome));
    }

    /** Waits; at the end without particles on either side: the portals' sparks are not part of what is compared. */
    private static BooleanSupplier noSparks(Minecraft mc, int wait) {
        return () -> {
            if (ticks >= wait - 4) {
                mc.particleEngine.setLevel(mc.level);
                com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager.get().secondaries().forEach(far ->
                        far.detachedRenderer().particles().with(() -> mc.particleEngine.setLevel(far.level())));
            }
            return false;
        };
    }

    private static BlockPos hearth() {
        return b.min().offset(1, 0, 3);
    }

    /** A campfire behind the exit; from a server thread's point of view the far world is just a world. */
    private static void fire() {
        before = com.NiceMan9018.AetherionCore.aetherion_core.particle.ParticleCulling.farDrawn;
        ownParticles = 0;
        onServer(() -> {
            fillIn(nether, b.min().offset(-1, -1, 1), b.min().offset(2, -1, 5), Blocks.NETHERRACK);
            fillIn(nether, b.min().offset(-1, 0, 1), b.min().offset(2, 3, 5), Blocks.AIR);
            nether.setBlockAndUpdate(hearth(), Blocks.CAMPFIRE.defaultBlockState());
        });
    }

    private static void noFire() {
        onServer(() -> nether.setBlockAndUpdate(hearth(), Blocks.AIR.defaultBlockState()));
    }

    private static void particles(String name, Minecraft mc) {
        long drawn = com.NiceMan9018.AetherionCore.aetherion_core.particle.ParticleCulling.farDrawn - before;
        java.util.Map<BlockPos, Integer> elsewhere = new java.util.HashMap<>();
        mc.particleEngine.iterateParticles(p -> {
            if (p.getClass().getSimpleName().contains("Campfire")) {
                Vec3 at = p.getBoundingBox().getCenter();
                if (at.distanceTo(Vec3.atCenterOf(hearth())) < 40.0) {
                    ownParticles++; // others are from a village near the site
                } else {
                    elsewhere.merge(BlockPos.containing(at.x, 0.0, at.z), 1, Integer::sum);
                }
            }
        });
        check(name + ": the campfire's smoke on the far side is drawn (" + drawn + ")", drawn > 100);
        check(name + ": none of it in the player's own world (" + ownParticles + ")", ownParticles == 0);
        onServer(() -> elsewhere.keySet().stream().limit(3).forEach(pos -> {
            for (BlockPos p : BlockPos.betweenClosed(pos.offset(-3, 40, -3), pos.offset(3, 140, 3))) {
                if (overworld.getBlockState(p).getBlock() instanceof net.minecraft.world.level.block.CampfireBlock) {
                    LOGGER.info("[gateways-portaltest] {}: smoke in the Overworld at {} is from its own campfire at {}", name, pos, p);
                }
            }
        }));
        LOGGER.info("[gateways-portaltest] {}: other smoke in the Overworld: {}", name, elsewhere);
    }

    private static final java.util.Map<String, Integer> most = new java.util.TreeMap<>();
    private static float lid;
    @Nullable
    private static net.minecraft.world.entity.npc.Villager villager;

    /** What the server tells players near it: each must show on the far side, and nothing of it on this one. */
    private static void effects(String name, Minecraft mc) {
        step(name + " far effects", () -> {
            most.clear();
            lid = 0.0F;
            ownParticles = 0;
            before = com.NiceMan9018.AetherionCore.aetherion_core.portal.SecondaryWorldRenderer.cracksDrawn;
            onServer(() -> {
                BlockPos h = hearth();
                nether.setBlockAndUpdate(h, Blocks.AIR.defaultBlockState());
                nether.setBlockAndUpdate(h.offset(-1, 0, 0), Blocks.GLOWSTONE.defaultBlockState());
                nether.setBlockAndUpdate(h.offset(0, 0, 1), Blocks.STONE.defaultBlockState());
                nether.setBlockAndUpdate(h.offset(1, 0, 0), Blocks.CHEST.defaultBlockState());
                nether.setBlockAndUpdate(h.offset(-2, 0, 1), Blocks.PISTON.defaultBlockState()
                        .setValue(net.minecraft.world.level.block.DirectionalBlock.FACING, net.minecraft.core.Direction.UP));
                nether.setBlockAndUpdate(h.offset(-2, 1, 1), Blocks.GOLD_BLOCK.defaultBlockState());
                villager = new net.minecraft.world.entity.npc.Villager(EntityType.VILLAGER, nether);
                villager.moveTo(h.getX() + 0.5, h.getY(), h.getZ() + 0.5, 180.0F, 0.0F);
                villager.setNoAi(true);
                villager.setInvulnerable(true);
                nether.addFreshEntity(villager);
            });
        }, () -> {
            if (ticks == 20) {
                onServer(() -> {
                    BlockPos h = hearth();
                    nether.destroyBlock(h.offset(-1, 0, 0), false);
                    nether.destroyBlockProgress(-77, h.offset(0, 0, 1), 6);
                    nether.blockEvent(h.offset(1, 0, 0), Blocks.CHEST, 1, 1);
                    nether.setBlockAndUpdate(h.offset(-2, 0, 2), Blocks.REDSTONE_BLOCK.defaultBlockState());
                    nether.broadcastEntityEvent(villager, net.minecraft.world.entity.EntityEvent.LOVE_HEARTS);
                    nether.broadcastEntityEvent(villager, net.minecraft.world.entity.EntityEvent.TALISMAN_ACTIVATE);
                    nether.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, h.getX() + 0.5, h.getY() + 2.0, h.getZ() + 0.5, 20, 0.3, 0.3, 0.3, 0.0);
                    nether.levelEvent(net.minecraft.world.level.block.LevelEvent.PARTICLES_SPELL_POTION_SPLASH, h.above(), 0xFF2020);
                    nether.explode(null, h.getX() + 0.5, h.getY() + 2.5, h.getZ() + 1.5, 2.0F, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
                });
            }
            if (ticks == 27) {
                purple(mc, "portal_effects_" + name.replaceAll("[^A-Za-z0-9]", "") + ".png");
            }
            if (ticks == 60) {
                pushed(name + ": a piston pushes there as on the server");
                onServer(() -> nether.setBlockAndUpdate(hearth().offset(-2, 0, 2), Blocks.AIR.defaultBlockState()));
            }
            farWorld().ifPresent(far -> {
                java.util.Map<String, Integer> now = new java.util.HashMap<>();
                far.detachedRenderer().particles().with(() -> mc.particleEngine.iterateParticles(p -> now.merge(p.getClass().getSimpleName(), 1, Integer::sum)));
                now.forEach((type, count) -> most.merge(type, count, Math::max));
                if (far.level().getBlockEntity(hearth().offset(1, 0, 0)) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
                    lid = Math.max(lid, chest.getOpenNess(1.0F));
                }
            });
            mc.particleEngine.iterateParticles(p -> {
                if (p.getBoundingBox().getCenter().distanceTo(Vec3.atCenterOf(hearth())) < 12.0) {
                    ownParticles++;
                }
            });
            return false;
        }, 90, () -> {
            for (String type : List.of("TerrainParticle", "HeartParticle", "TotemParticle", "FlameParticle", "SpellParticle", "HugeExplosionParticle")) {
                check(name + ": on the far side: " + type + " (" + most.getOrDefault(type, 0) + ")", most.getOrDefault(type, 0) > 0);
            }
            long cracks = com.NiceMan9018.AetherionCore.aetherion_core.portal.SecondaryWorldRenderer.cracksDrawn - before;
            check(name + ": cracks in a block there (" + cracks + ")", cracks > 0);
            check(name + ": a chest opens there (" + lid + ")", lid > 0.9F);
            check(name + ": none of it in the player's own world, nor an error (" + ownParticles + ", " + PortalRenderer.glErrors + ")",
                    ownParticles == 0 && PortalRenderer.glErrors == 0);
            pushed(name + ": and pulls back");
            onServer(() -> {
                nether.destroyBlockProgress(-77, hearth().offset(0, 0, 1), -1);
                villager.discard();
                fillIn(nether, b.min().offset(-1, 0, 1), b.min().offset(2, 3, 5), Blocks.AIR);
            });
        });
        step(name + " cracks gone", () -> {
        }, () -> ticks > 10 && farWorld().map(far -> far.detachedRenderer().cracks().isEmpty()).orElse(false), 40, () ->
                check(name + ": the cracks go away", farWorld().map(far -> far.detachedRenderer().cracks().isEmpty()).orElse(false)));
    }

    private static java.util.Optional<? extends com.NiceMan9018.AetherionCore.aetherion_core.world.RenderWorldContext> farWorld() {
        return com.NiceMan9018.AetherionCore.aetherion_core.world.WorldContextManager.get().secondaries().stream()
                .filter(far -> far.level().dimension() == Level.NETHER).findFirst();
    }

    private static void pushed(String what) {
        List<String> there = new ArrayList<>();
        List<String> here = new ArrayList<>();
        farWorld().ifPresent(far -> {
            for (int y = 0; y < 3; y++) {
                here.add(far.level().getBlockState(hearth().offset(-2, y, 1)).toString());
            }
        });
        onServer(() -> {
            for (int y = 0; y < 3; y++) {
                there.add(nether.getBlockState(hearth().offset(-2, y, 1)).toString());
            }
            check(what + " (" + there + (there.equals(here) ? "" : ", but shown " + here) + ")", there.equals(here));
        });
    }

    /** Rain in the Overworld, seen from the Nether. */
    private static void rain(Minecraft mc, String name, String picture) {
        step(name + " rain", () -> {
            before = com.NiceMan9018.AetherionCore.aetherion_core.portal.PortalSky.weatherDraws;
            overworld.setWeatherParameters(0, 100_000, true, false);
        }, noSparks(mc, 160), 160, () -> {
            seen = colours(mc, picture);
            long drawn = com.NiceMan9018.AetherionCore.aetherion_core.portal.PortalSky.weatherDraws - before;
            check(name + ": rain on the far side is drawn (" + drawn + " times), none here", drawn > 20 && mc.level.getRainLevel(1.0F) == 0.0F
                    && PortalRenderer.glErrors == 0);
        });
    }

    private static String i(String name) {
        return name.substring(name.indexOf(' ') + 1);
    }

    private static boolean cross(Minecraft mc, net.minecraft.resources.ResourceKey<Level> to, double step) {
        if (mc.level.dimension() == to) {
            return true;
        }
        if (ticks > 10) {
            mc.player.setPos(mc.player.getX(), mc.player.getY(), mc.player.getZ() + step);
        }
        return false;
    }

    // ------------------------------------------------------------------ helpers

    private static double fallY = Double.NaN;
    private static int stillTicks;

    /** On the ground and no longer moving down: just after a jump into the End the flag alone is true too early. */
    private static boolean landed(Minecraft mc) {
        stillTicks = mc.player.onGround() && Math.abs(mc.player.getY() - fallY) < 0.001 ? stillTicks + 1 : 0;
        fallY = mc.player.getY();
        return stillTicks >= 10;
    }

    private static void step(String name, Runnable start, BooleanSupplier until, int ticks, Runnable then) {
        steps.add(new Step(name, start, until, ticks, then));
    }

    private static void onServer(Runnable task) {
        if (server.isSameThread()) {
            task.run(); // a step starts there already
        } else {
            server.submit(task).join();
        }
    }

    private static ServerPlayer player() {
        return server.getPlayerList().getPlayers().get(0);
    }

    @Nullable
    private static GatewayFrame partner(GatewayFrame frame) {
        if (!server.isSameThread()) {
            return server.submit(() -> partner(frame)).join(); // from a server task this would wait for itself
        }
        GatewayData data = GatewayData.get(server);
        GatewayData.Gateway gateway = data.at(frame.dimension(), frame.min());
        GatewayData.Gateway partner = gateway == null || !gateway.frame().equals(frame) ? null : data.partnerOf(gateway);
        return partner == null ? null : partner.frame();
    }

    /** What the crosshair is on, looking along Z. */
    private static HitResult aim(Minecraft mc, float down) {
        mc.player.setYRot(0.0F);
        mc.player.setXRot(down);
        mc.player.yRotO = 0.0F;
        mc.player.xRotO = down;
        mc.gameRenderer.pick(1.0F);
        return mc.hitResult;
    }

    private static String describe(Minecraft mc, HitResult hit) {
        return hit.getType() + " at " + hit.getLocation() + (hit instanceof BlockHitResult block ? ", " + mc.level.getBlockState(block.getBlockPos()) : "");
    }

    private static long inside(ServerLevel level, GatewayFrame frame, Block block) {
        return frame.interior().stream().filter(pos -> level.getBlockState(pos).is(block)).count();
    }

    private static boolean one(UUID id) {
        return overworld.getEntity(id) == null && nether.getEntity(id) != null;
    }

    private static String place(UUID id) {
        return "Overworld " + (overworld.getEntity(id) == null ? "-" : overworld.getEntity(id).position())
                + ", Nether " + (nether.getEntity(id) == null ? "-" : nether.getEntity(id).position());
    }

    private static void fill(BlockPos from, BlockPos to, Block block) {
        fillIn(overworld, from, to, block);
    }

    private static void fillIn(ServerLevel level, BlockPos from, BlockPos to, Block block) {
        for (BlockPos pos : BlockPos.betweenClosed(from, to)) {
            level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    /** An unlit obsidian frame along X. */
    private static GatewayFrame frame(ServerLevel level, BlockPos min, int width, int height, boolean corners) {
        GatewayFrame frame = new GatewayFrame(level.dimension(), min, Direction.Axis.X, width, height, GatewayFrame.Kind.NETHER);
        for (BlockPos pos : frame.border()) {
            if (corners || !frame.isCorner(pos)) {
                level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        return frame;
    }

    private static void fillPortal(ServerLevel level, GatewayFrame frame) {
        for (BlockPos pos : frame.interior()) {
            level.setBlock(pos, Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, Direction.Axis.X), 18);
        }
    }

    /** As a player does, with flint and steel on the lower edge. */
    private static void light(GatewayFrame frame, boolean sneaking) {
        ServerPlayer player = player();
        ItemStack flint = new ItemStack(Items.FLINT_AND_STEEL);
        BlockPos edge = frame.min().below();
        player.setShiftKeyDown(sneaking);
        player.setItemInHand(InteractionHand.MAIN_HAND, flint);
        player.gameMode.useItemOn(player, player.serverLevel(), flint, InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(edge).add(0.0, 0.5, 0.0), Direction.UP, edge, false));
        player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        player.setShiftKeyDown(false);
    }

    /** The share of purple pixels in the middle of the picture, where the portal is. */
    private static double purple(Minecraft mc, String name) {
        try (NativeImage image = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            java.nio.file.Path folder = mc.gameDirectory.toPath().resolve("screenshots");
            java.nio.file.Files.createDirectories(folder);
            image.writeToFile(folder.resolve(name));
            int purple = 0;
            int all = 0;
            for (int x = image.getWidth() * 47 / 100; x < image.getWidth() * 53 / 100; x++) {
                for (int y = image.getHeight() * 35 / 100; y < image.getHeight() * 47 / 100; y++) {
                    int color = image.getPixelRGBA(x, y);
                    int red = color & 255;
                    int green = color >> 8 & 255;
                    int blue = color >> 16 & 255;
                    all++;
                    if (blue > green + 40 && red > green + 15 && blue > red) {
                        purple++;
                    }
                }
            }
            return purple / (double) all;
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static synchronized void check(String what, boolean ok) {
        checks++;
        LOGGER.info("[gateways-portaltest] {} {}", ok ? "PASS" : "FAIL", what);
        if (!ok) {
            failures.add(what);
        }
    }

    private static void finish(Minecraft mc) {
        done = true;
        LOGGER.info("[gateways-portaltest] {}", failures.isEmpty() ? "ALL " + checks + " CHECKS PASSED"
                : failures.size() + " OF " + checks + " CHECKS FAILED: " + failures);
        mc.stop();
    }
}
