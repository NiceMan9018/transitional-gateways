package com.NiceMan9018.TransitionalGateways.transitional_gateways.item;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.FrameDetector;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayData;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.GatewayFrame;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.registry.GatewayBlocks;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;

/**
 * Links two gateway frames. Use it on a complete frame to mark it, then on a second frame of the
 * same size (any dimension) to link the pair. Sneak-use clears a mark.
 */
public class GatewayKeyItem extends Item {
    private static final String MARK = "gateway_mark";

    public GatewayKeyItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        Player player = context.getPlayer();
        ItemStack stack = context.getItemInHand();
        if (!context.getLevel().getBlockState(context.getClickedPos()).is(GatewayBlocks.GATEWAY_FRAME.get())) {
            return InteractionResult.PASS;
        }
        if (!(context.getLevel() instanceof ServerLevel level)) {
            return InteractionResult.SUCCESS;
        }
        if (player != null && player.isShiftKeyDown()) {
            setMark(stack, null);
            tell(player, "message.transitional_gateways.mark_cleared");
            return InteractionResult.CONSUME;
        }
        Optional<GatewayFrame> detected = FrameDetector.detect(level, context.getClickedPos());
        if (detected.isEmpty()) {
            tell(player, "message.transitional_gateways.incomplete");
            return InteractionResult.CONSUME;
        }
        GatewayFrame frame = detected.get();
        GatewayData data = GatewayData.get(level.getServer());
        if (data.at(level.dimension(), frame.min()) != null) {
            tell(player, "message.transitional_gateways.already_linked");
            return InteractionResult.CONSUME;
        }
        Optional<GatewayFrame> mark = mark(stack);
        if (mark.isEmpty()) {
            setMark(stack, frame);
            tell(player, "message.transitional_gateways.marked");
            level.playSound(null, context.getClickedPos(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 1.0F, 1.0F);
            return InteractionResult.CONSUME;
        }
        GatewayFrame first = mark.get();
        if (first.equals(frame)) {
            tell(player, "message.transitional_gateways.same_frame");
            return InteractionResult.CONSUME;
        }
        if (!first.sameSize(frame)) {
            tell(player, "message.transitional_gateways.size_mismatch");
            return InteractionResult.CONSUME;
        }
        ServerLevel firstLevel = level.getServer().getLevel(first.dimension());
        if (firstLevel == null || !FrameDetector.detect(firstLevel, first.min().below()).map(first::equals).orElse(false)
                || data.at(first.dimension(), first.min()) != null) {
            setMark(stack, null);
            tell(player, "message.transitional_gateways.mark_gone");
            return InteractionResult.CONSUME;
        }
        data.link(first, frame);
        setMark(stack, null);
        tell(player, "message.transitional_gateways.linked");
        level.playSound(null, context.getClickedPos(), SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.BLOCKS, 1.0F, 1.2F);
        return InteractionResult.CONSUME;
    }

    @Override
    public boolean isFoil(ItemStack stack) {
        return mark(stack).isPresent();
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        mark(stack).ifPresentOrElse(
                frame -> tooltip.add(Component.translatable("tooltip.transitional_gateways.marked",
                        frame.dimension().location().toString(), frame.min().toShortString()).withStyle(ChatFormatting.LIGHT_PURPLE)),
                () -> tooltip.add(Component.translatable("tooltip.transitional_gateways.unmarked").withStyle(ChatFormatting.GRAY)));
    }

    public static Optional<GatewayFrame> mark(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data == null) {
            return Optional.empty();
        }
        CompoundTag tag = data.copyTag();
        return tag.contains(MARK) ? GatewayFrame.load(tag.getCompound(MARK)) : Optional.empty();
    }

    private static void setMark(ItemStack stack, GatewayFrame frame) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            if (frame == null) {
                tag.remove(MARK);
            } else {
                tag.put(MARK, frame.save());
            }
        });
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null && data.isEmpty()) {
            stack.remove(DataComponents.CUSTOM_DATA);
        }
    }

    private static void tell(Player player, String key) {
        if (player != null) {
            player.displayClientMessage(Component.translatable(key), true);
        }
    }
}
