package com.NiceMan9018.TransitionalGateways.transitional_gateways.server;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.GatewayConfig;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.EndFrames;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin.EntityAccessor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.TheEndPortalBlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;

/**
 * Turns End portals into one-way gateways to a place above the End's main island ({@link EndFrames#EXIT}): as soon
 * as the last eye is in, or when a player comes near one that was there before. While one is linked,
 * vanilla's own travel through it is off ({@code EndPortalBlockMixin}). The portal home, in the End, stays vanilla's.
 * Server thread only.
 */
public final class EndPortals {
    private static final int NEAR_CHUNKS = 3;
    private static final int CHECK_TICKS = 20;
    /** Enough for the way down, with some to spare. */
    private static final int SLOW_FALLING_TICKS = 300;

    private record Placed(ResourceKey<Level> dimension, BlockPos pos, boolean plain) {
    }

    private static final List<Placed> placed = new ArrayList<>();

    private EndPortals() {
    }

    static void reset() {
        placed.clear();
    }

    /** From the block-change hook, for each portal block. */
    static void onPlaced(ServerLevel level, BlockPos pos, boolean plain) {
        if (GatewayConfig.endPortals() && level.dimension() != Level.END) {
            placed.add(new Placed(level.dimension(), pos.immutable(), plain));
        }
    }

    /** Whether vanilla must leave whoever touches this portal block alone. */
    public static boolean handles(ServerLevel level, BlockPos pos) {
        GatewayData.Gateway gateway = GatewayData.get(level.getServer()).at(level.dimension(), pos);
        return gateway != null && gateway.frame().kind() == GatewayFrame.Kind.END;
    }

    static void tick(MinecraftServer server) {
        GatewayData data = GatewayData.get(server);
        for (Placed block : placed) {
            ServerLevel level = server.getLevel(block.dimension());
            if (level != null) {
                EndFrames.detect(level, block.pos()).ifPresent(frame -> {
                    if (block.plain()) {
                        data.keepPlain(frame);
                    }
                    link(data, frame);
                });
            }
        }
        placed.clear();
        if (server.getTickCount() % CHECK_TICKS != 0) {
            return;
        }
        boolean on = GatewayConfig.endPortals();
        for (GatewayData.Gateway gateway : List.copyOf(data.all())) {
            GatewayFrame frame = gateway.frame();
            if (frame.kind() == GatewayFrame.Kind.END && (!on || !intact(server.getLevel(frame.dimension()), frame))) {
                data.remove(gateway);
            }
        }
        if (on) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                discover(data, player);
            }
        }
    }

    private static void discover(GatewayData data, ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        if (level.dimension() == Level.END) {
            return;
        }
        int x = player.chunkPosition().x;
        int z = player.chunkPosition().z;
        for (int dx = -NEAR_CHUNKS; dx <= NEAR_CHUNKS; dx++) {
            for (int dz = -NEAR_CHUNKS; dz <= NEAR_CHUNKS; dz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(x + dx, z + dz);
                if (chunk == null) {
                    continue;
                }
                for (BlockEntity block : chunk.getBlockEntities().values()) {
                    if (block instanceof TheEndPortalBlockEntity && data.at(level.dimension(), block.getBlockPos()) == null
                            && loaded(level, block.getBlockPos(), EndFrames.SIZE)) {
                        EndFrames.detect(level, block.getBlockPos()).ifPresent(frame -> link(data, frame));
                    }
                }
            }
        }
    }

    private static void link(GatewayData data, GatewayFrame frame) {
        if (!data.isPlain(frame) && data.at(frame.dimension(), frame.min()) == null) {
            data.link(frame, EndFrames.EXIT);
        }
    }

    /** Still there, as far as can be seen without loading it. */
    private static boolean intact(ServerLevel level, GatewayFrame frame) {
        return level == null || !loaded(level, frame.min(), EndFrames.SIZE)
                || EndFrames.detect(level, frame.min()).map(frame::equals).orElse(false);
    }

    private static boolean loaded(ServerLevel level, BlockPos pos, int around) {
        for (int x = pos.getX() - around >> 4; x <= pos.getX() + around >> 4; x++) {
            for (int z = pos.getZ() - around >> 4; z <= pos.getZ() + around >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether a vehicle keeps its riders: a boat would drop like a stone and take them with it. */
    static boolean carries(Entity vehicle, GatewayFrame destination) {
        return destination.kind() != GatewayFrame.Kind.END_EXIT || vehicle instanceof LivingEntity;
    }

    /** A boat takes in any mob it touches, so it would have its rider back at once. */
    static void dropped(Entity rider) {
        ((EntityAccessor) rider).gateways$boardingCooldown(SLOW_FALLING_TICKS);
    }

    /** Whoever comes out high above the island gets down safely, unless they can fly. */
    static void arrived(Entity entity, GatewayFrame destination) {
        if (destination.kind() != GatewayFrame.Kind.END_EXIT || !(entity instanceof LivingEntity living)) {
            return;
        }
        living.resetFallDistance();
        boolean flies = living instanceof ServerPlayer player
                && (player.getAbilities().mayfly || player.getItemBySlot(EquipmentSlot.CHEST).is(Items.ELYTRA));
        if (!flies) {
            living.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, SLOW_FALLING_TICKS));
        }
    }
}
