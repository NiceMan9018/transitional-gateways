package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.TransitionalGateways;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayTransform;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.server.GatewayTravel;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import io.netty.channel.embedded.EmbeddedChannel;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import org.slf4j.Logger;

/**
 * The server half of the test on a real dedicated server ({@code runServerSelfTest}, then
 * {@code runJoinSelfTest}). It builds two linked gateways and moves a second player about, scripted but
 * joined through {@code PlayerList} like any other. Each step is announced to the real client in a system
 * message, and that answers in chat when it has checked what it sees ({@link JoinSelfTest}).
 */
@EventBusSubscriber(modid = TransitionalGateways.MODID, value = Dist.DEDICATED_SERVER)
public final class DedicatedServerTest {
    static final String PREFIX = "gwtest ";
    static final String SECOND = "SecondPlayer";
    private static final boolean ENABLED = Boolean.getBoolean("gateways.servertest");
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int TIMEOUT = 1800;

    private enum Step { JOIN, SEE, STROLL, STROLLED, COME, CAME, RETURN, RETURNED, GO, LEFT, RIDE, REJOIN, AGAIN, DONE }

    private static Step step = Step.JOIN;
    private static int ticks;
    private static int checks;
    private static final List<String> failures = new ArrayList<>();
    private static GatewayFrame frameA;
    private static GatewayFrame frameB;
    private static Vec3 start;
    @Nullable
    private static ServerPlayer second;
    @Nullable
    private static EmbeddedChannel secondChannel;
    private static boolean secondSawTheFirst;
    @Nullable
    private static String answer;
    private static long travelsBefore;

    private DedicatedServerTest() {
    }

    @SubscribeEvent
    public static void onChat(ServerChatEvent event) {
        if (ENABLED && event.getRawText().startsWith(PREFIX)) {
            answer = event.getRawText().substring(PREFIX.length());
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Pre event) {
        if (!ENABLED || step == Step.DONE) {
            return;
        }
        MinecraftServer server = event.getServer();
        ServerPlayer first = server.getPlayerList().getPlayers().stream().filter(p -> p != second).findFirst().orElse(null);
        ticks++;
        if (step != Step.JOIN && ticks > TIMEOUT) {
            check("step " + step + " within " + TIMEOUT + " ticks", false);
            finish(server);
            return;
        }
        if (first == null) {
            if (step == Step.JOIN) {
                ticks = 0;
            } else if (step == Step.REJOIN) {
                next(Step.AGAIN);
            }
            return;
        }
        if (second != null) {
            // Its connection has no other end, so what a client would do for it is done here.
            second.doTick();
            second.connection.chunkSender.sendNextChunks(second);
            second.connection.chunkSender.onChunkBatchReceivedByClient(64.0F);
            readSecond(first);
        }
        String got = answer;
        answer = null;
        switch (step) {
            case JOIN -> {
                if (ticks == 60) {
                    int kept = GatewayData.get(server).all().size();
                    LOGGER.info("[gateways-servertest] {} gateways in the save", kept);
                    if (server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("gwtest").toFile().exists()) {
                        check("the gateways are still there after a restart (" + kept + ")", kept == 2);
                    }
                    build(server, first);
                    join(server);
                    announce(first, "see");
                    next(Step.SEE);
                }
            }
            case SEE -> {
                ServerLevel seen = server.getLevel(Level.NETHER);
                BlockPos there = frameB.min().offset(-2, 0, 0);
                if (ticks % 10 == 0) { // over a real connection, where they are encoded
                    seen.levelEvent(net.minecraft.world.level.block.LevelEvent.PARTICLES_DESTROY_BLOCK, there, Block.getId(Blocks.STONE.defaultBlockState()));
                    seen.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, there.getX(), there.getY() + 1.0, there.getZ(), 5, 0.2, 0.2, 0.2, 0.0);
                    seen.destroyBlockProgress(-77, there.below(), ticks % 100 / 10);
                    seen.blockEvent(there.below(), seen.getBlockState(there.below()).getBlock(), 0, 0);
                    seen.explode(null, there.getX(), there.getY() + 2.0, there.getZ(), 1.0F, Level.ExplosionInteraction.NONE);
                }
                if (got != null) {
                    next(Step.STROLL);
                }
            }
            case STROLL -> {
                walk(second, 0.0, 0.1);
                if (ticks == 20) {
                    announce(first, "strolled " + place(second));
                    next(Step.STROLLED);
                }
            }
            case STROLLED -> {
                if (got != null) {
                    travelsBefore = GatewayTravel.travels;
                    // In front of the gateway's opening, then through it.
                    second.teleportTo(second.serverLevel(), 3.5, 64.0, 0.5, 90.0F, 0.0F);
                    next(Step.COME);
                }
            }
            case COME -> {
                if (second.level().dimension() == Level.NETHER) {
                    if (ticks > 5) {
                        walk(second, -0.2, 0.0);
                    }
                } else {
                    check("second player: came through once (" + (GatewayTravel.travels - travelsBefore) + ")", GatewayTravel.travels == travelsBefore + 1);
                    announce(first, "came " + place(second));
                    next(Step.CAME);
                }
            }
            case CAME -> {
                if (got != null) {
                    check("second player: is told about the first", secondSawTheFirst);
                    next(Step.RETURN);
                }
            }
            case RETURN -> {
                if (second.level().dimension() == Level.OVERWORLD) {
                    // Away from the surface first, on whichever side they are, then back through it.
                    Vec3 c = frameA.center();
                    if (ticks == 1) {
                        second.teleportTo(second.serverLevel(), c.x, frameA.min().getY(), c.z - 1.5, 0.0F, 0.0F);
                    } else if (ticks > 30) {
                        walk(second, 0.0, 0.2);
                    }
                } else {
                    second.teleportTo(second.serverLevel(), 4.5, 64.0, 0.5, 90.0F, 0.0F);
                    announce(first, "returned " + place(second));
                    next(Step.RETURNED);
                }
            }
            case RETURNED -> {
                if (got != null) {
                    announce(first, "go");
                    next(Step.GO);
                }
            }
            case GO -> {
                if (got != null) {
                    String[] at = got.split(" ");
                    Vec3 seen = new Vec3(Double.parseDouble(at[1]), Double.parseDouble(at[2]), Double.parseDouble(at[3]));
                    check(String.format(Locale.ROOT, "first player: server and game agree on the place (%.2f blocks apart)", seen.distanceTo(first.position())),
                            first.level().dimension() == Level.NETHER && seen.distanceTo(first.position()) < 0.5);
                    server.getPlayerList().remove(second);
                    second = null;
                    announce(first, "left");
                    next(Step.LEFT);
                }
            }
            case LEFT -> {
                if (got != null) {
                    board(server, first);
                    next(Step.RIDE);
                }
            }
            case RIDE -> {
                if (ticks == 60 && first.getRootVehicle() instanceof net.minecraft.world.entity.vehicle.AbstractMinecart cart) {
                    cart.setDeltaMovement(-0.2, 0.0, 0.0); // a push; the powered rails do the rest
                }
                if (second != null) {
                    // The second player's client would steer it.
                    Entity steered = second.getRootVehicle();
                    boolean there = steered.level().dimension() == Level.OVERWORLD;
                    if (ticks > 60 && (!there || steered.getZ() > frameA.center().z - 2.0)) {
                        steered.setPos(steered.position().add(there ? 0.0 : -0.25, 0.0, there ? -0.25 : 0.0));
                    }
                }
                if (got != null) {
                    String[] at = got.split(" ");
                    Vec3 seen = new Vec3(Double.parseDouble(at[1]), Double.parseDouble(at[2]), Double.parseDouble(at[3]));
                    Entity boat = first.getRootVehicle();
                    check(String.format(Locale.ROOT, "ride, " + RIDES[rides] + ": server and game agree on the place (%.2f blocks apart)", seen.distanceTo(boat.position())),
                            boat != first && first.level().dimension() == Level.OVERWORLD
                                    && seen.distanceTo(boat.position()) < 0.5);
                    List<Entity> aboard = List.copyOf(boat.getPassengers());
                    if (RIDES[rides].equals("animal")) {
                        check("ride, animal: still aboard (" + aboard + ")", aboard.size() == 2 && aboard.get(0) == first);
                    }
                    boat.ejectPassengers();
                    boat.discard();
                    aboard.stream().filter(entity -> !(entity instanceof ServerPlayer)).forEach(Entity::discard);
                    if (second != null) {
                        server.getPlayerList().remove(second);
                        second = null;
                    }
                    if (++rides < RIDES.length) {
                        board(server, first);
                        next(Step.RIDE);
                        return;
                    }
                    first.teleportTo(server.overworld(), start.x, start.y, start.z, 0.0F, 0.0F);
                    announce(first, "rejoin");
                    next(Step.REJOIN);
                }
            }
            case AGAIN -> {
                if (ticks == 40) {
                    announce(first, "again");
                } else if (got != null && ticks > 40) {
                    finish(server);
                }
            }
            default -> {
            }
        }
    }

    private static final String[] RIDES = {"ice", "horse", "animal", "passenger", "minecart", "water", "passenger-portal", "minecart-portal"};
    private static int rides;

    /** Onto what is ridden next, before the way out of the Nether. */
    private static void board(MinecraftServer server, ServerPlayer first) {
        String kind = RIDES[rides];
        ServerLevel nether = server.getLevel(Level.NETHER);
        ServerLevel overworld = server.overworld();
        BlockPos p = frameA.min();
        BlockState floor = (kind.equals("horse") ? Blocks.STONE : Blocks.BLUE_ICE).defaultBlockState();
        fill(nether, new BlockPos(1, 63, -1), new BlockPos(5, 63, 1), floor);
        fill(nether, new BlockPos(-6, 63, -1), new BlockPos(-1, 63, 1), floor);
        fill(overworld, p.offset(-1, -1, -32), p.offset(3, -1, -1), floor); // far enough to come to rest on
        fill(overworld, p.offset(-1, 0, -32), p.offset(3, 5, -1), Blocks.AIR.defaultBlockState());
        double y = 64.0;
        boolean minecart = kind.startsWith("minecart");
        if (minecart) {
            BlockState air = Blocks.AIR.defaultBlockState();
            BlockState rail = Blocks.POWERED_RAIL.defaultBlockState();
            var shape = net.minecraft.world.level.block.PoweredRailBlock.SHAPE;
            var eastWest = net.minecraft.world.level.block.state.properties.RailShape.EAST_WEST;
            // None in the opening: it rolls through on its own. PortalSelfTest has them there.
            for (int[] x : new int[][] {{1, 5}, {-6, -1}}) {
                fill(nether, new BlockPos(x[0], 64, -2), new BlockPos(x[1], 64, 2), air);
                fill(nether, new BlockPos(x[0], 63, 0), new BlockPos(x[1], 63, 0), Blocks.REDSTONE_BLOCK.defaultBlockState());
                fill(nether, new BlockPos(x[0], 64, 0), new BlockPos(x[1], 64, 0), rail.setValue(shape, eastWest));
            }
            fill(overworld, p.offset(-1, 0, 1), p.offset(3, 0, 6), air); // the water ride's basin
            fill(overworld, p.offset(1, -1, -8), p.offset(1, -1, -1), Blocks.REDSTONE_BLOCK.defaultBlockState());
            fill(overworld, p.offset(1, 0, -8), p.offset(1, 0, -1), rail);
        }
        if (kind.equals("water")) {
            // Water cannot stand in a gateway's opening, but on both sides of a Nether portal.
            GatewayData.get(server).all().stream().toList().forEach(GatewayData.get(server)::remove);
            frameA = netherPortal(overworld, frameA);
            frameB = netherPortal(nether, frameB);
            GatewayData.get(server).link(frameA, frameB);
        }
        if (kind.equals("water") || kind.equals("passenger-portal")) {
            BlockState stone = Blocks.STONE.defaultBlockState();
            fill(nether, new BlockPos(1, 64, -2), new BlockPos(5, 64, 2), stone);
            fill(nether, new BlockPos(-6, 64, -2), new BlockPos(-1, 64, 2), stone);
            fill(overworld, p.offset(-1, 0, -8), p.offset(3, 0, -1), stone);
            fill(overworld, p.offset(-1, 0, 1), p.offset(3, 0, 6), stone);
            BlockState water = Blocks.WATER.defaultBlockState();
            fill(nether, new BlockPos(1, 64, -1), new BlockPos(5, 64, 1), water);
            fill(nether, new BlockPos(-6, 64, -1), new BlockPos(-1, 64, 1), water);
            fill(overworld, p.offset(0, 0, -7), p.offset(2, 0, -1), water);
            fill(overworld, p.offset(0, 0, 1), p.offset(2, 0, 5), water);
            y = 64.6;
        }
        first.teleportTo(nether, 3.5, y, 0.5, 90.0F, 0.0F);
        Entity ridden;
        if (kind.equals("horse")) {
            var horse = new net.minecraft.world.entity.animal.horse.Horse(net.minecraft.world.entity.EntityType.HORSE, nether);
            horse.setTamed(true);
            horse.equipSaddle(new ItemStack(Items.SADDLE), null);
            horse.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0.225);
            ridden = horse;
        } else if (minecart) {
            ridden = new net.minecraft.world.entity.vehicle.Minecart(nether, 3.5, y, 0.5);
        } else {
            ridden = new net.minecraft.world.entity.vehicle.Boat(nether, 3.5, y, 0.5);
        }
        ridden.moveTo(3.5, y, 0.5, 90.0F, 0.0F);
        nether.addFreshEntity(ridden);
        if (kind.startsWith("passenger")) {
            join(server);
            second.teleportTo(nether, 3.5, y, 0.5, 90.0F, 0.0F);
            second.startRiding(ridden, true);
        }
        first.startRiding(ridden, true);
        if (kind.equals("animal")) {
            var pig = new net.minecraft.world.entity.animal.Pig(net.minecraft.world.entity.EntityType.PIG, nether);
            pig.moveTo(ridden.position());
            nether.addFreshEntity(pig);
            pig.startRiding(ridden, true);
        }
        announce(first, "ride " + kind + " " + ridden.getId());
    }

    private static GatewayFrame netherPortal(ServerLevel level, GatewayFrame like) {
        GatewayFrame frame = new GatewayFrame(like.dimension(), like.min(), like.axis(), like.width(), like.height(), GatewayFrame.Kind.NETHER);
        frame.border().forEach(pos -> level.setBlock(pos, Blocks.OBSIDIAN.defaultBlockState(), Block.UPDATE_CLIENTS));
        frame.interior().forEach(pos -> level.setBlock(pos, Blocks.NETHER_PORTAL.defaultBlockState()
                .setValue(net.minecraft.world.level.block.NetherPortalBlock.AXIS, like.axis()), 18));
        return frame;
    }

    private static void next(Step next) {
        step = next;
        ticks = 0;
        answer = null;
    }

    private static void announce(ServerPlayer player, String what) {
        LOGGER.info("[gateways-servertest] {}", what);
        player.sendSystemMessage(Component.literal(PREFIX + what));
    }

    private static String place(ServerPlayer player) {
        return String.format(Locale.ROOT, "%.3f %.3f %.3f", player.getX(), player.getY(), player.getZ());
    }

    private static void walk(ServerPlayer player, double x, double z) {
        player.setPos(player.getX() + x, player.getY(), player.getZ() + z);
        player.serverLevel().getChunkSource().move(player);
    }

    private static void join(MinecraftServer server) {
        UUID id = UUID.nameUUIDFromBytes(SECOND.getBytes(StandardCharsets.UTF_8));
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(id, SECOND), false);
        ServerPlayer player = new ServerPlayer(server, server.overworld(), cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        secondChannel = new EmbeddedChannel(connection);
        NetworkRegistry.configureMockConnection(connection);
        server.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.setGameMode(GameType.CREATIVE);
        player.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.GOLDEN_HELMET));
        player.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.DIAMOND_SWORD));
        player.teleportTo(server.getLevel(Level.NETHER), 4.5, 64.0, -0.5, 90.0F, 0.0F);
        second = player;
    }

    private static void readSecond(ServerPlayer first) {
        for (Object message = secondChannel.outboundMessages().poll(); message != null; message = secondChannel.outboundMessages().poll()) {
            if (message instanceof ClientboundBundlePacket bundle) {
                bundle.subPackets().forEach(packet -> secondSawTheFirst |= packet instanceof ClientboundAddEntityPacket add && add.getId() == first.getId());
            }
            secondSawTheFirst |= message instanceof ClientboundAddEntityPacket add && add.getId() == first.getId();
        }
    }

    /** The same site as in {@code GatewaySelfTest}, at the origin. */
    private static void build(MinecraftServer server, ServerPlayer first) {
        ServerLevel overworld = server.overworld();
        ServerLevel nether = server.getLevel(Level.NETHER);
        first.setGameMode(GameType.CREATIVE);
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState frame = GatewayBlocks.GATEWAY_FRAME.get().defaultBlockState();
        overworld.getChunk(0, 0);
        BlockPos p = new BlockPos(0, overworld.getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0), 0);
        List.copyOf(GatewayData.get(server).all()).forEach(GatewayData.get(server)::remove);
        fill(overworld, p.offset(-5, 0, -3), p.offset(5, 8, 11), air);
        fill(overworld, p.offset(-5, -1, -3), p.offset(5, -1, 11), Blocks.STONE.defaultBlockState());
        fill(nether, new BlockPos(-7, 63, -7), new BlockPos(7, 77, 7), Blocks.OBSIDIAN.defaultBlockState());
        fill(nether, new BlockPos(-6, 64, -6), new BlockPos(6, 76, 6), air);
        fill(nether, new BlockPos(6, 64, -6), new BlockPos(6, 76, 6), Blocks.GLOWSTONE.defaultBlockState());
        frameA = new GatewayFrame(Level.OVERWORLD, p.offset(-1, 0, 5), Direction.Axis.X, 3, 4);
        frameB = new GatewayFrame(Level.NETHER, new BlockPos(0, 64, -1), Direction.Axis.Z, 3, 4);
        frameA.border().forEach(pos -> overworld.setBlock(pos, frame, Block.UPDATE_CLIENTS));
        frameB.border().forEach(pos -> nether.setBlock(pos, frame, Block.UPDATE_CLIENTS));
        for (ServerLevel level : List.of(overworld, nether)) {
            level.getEntitiesOfClass(Entity.class, new AABB(level == nether ? new BlockPos(0, 66, 0) : p).inflate(16.0),
                    entity -> !(entity instanceof ServerPlayer)).forEach(Entity::discard);
        }
        GatewayData.get(server).link(frameA, frameB);
        start = new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
        first.teleportTo(overworld, start.x, start.y, start.z, 0.0F, 0.0F);
        Vec3 there = GatewayTransform.between(frameA, frameB).position(frameA.center());
        check("the pair leads to the Nether room", there.distanceTo(frameB.center()) < 0.01);
        server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("gwtest").toFile().mkdir();
    }

    private static void fill(ServerLevel level, BlockPos a, BlockPos b, BlockState state) {
        for (BlockPos pos : BlockPos.betweenClosed(a, b)) {
            level.setBlock(pos, state, Block.UPDATE_CLIENTS);
        }
    }

    private static void check(String what, boolean ok) {
        checks++;
        LOGGER.info("[gateways-servertest] {} {}", ok ? "PASS" : "FAIL", what);
        if (!ok) {
            failures.add(what);
        }
    }

    private static void finish(MinecraftServer server) {
        step = Step.DONE;
        LOGGER.info("[gateways-servertest] {}", failures.isEmpty() ? "ALL " + checks + " CHECKS PASSED"
                : failures.size() + " OF " + checks + " CHECKS FAILED: " + failures);
        server.halt(false);
    }
}
