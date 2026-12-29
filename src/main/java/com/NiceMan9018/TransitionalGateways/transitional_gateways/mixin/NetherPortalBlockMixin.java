package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.NetherFrames;
import com.NiceMan9018.TransitionalGateways.transitional_gateways.gateway.Surfaces;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Portals linked as gateways are walked through; vanilla must not send anyone as well. */
@Mixin(NetherPortalBlock.class)
public abstract class NetherPortalBlockMixin extends Block {
    private NetherPortalBlockMixin(Properties properties) {
        super(properties);
    }

    /** Nothing to aim at: one clicks on what is in the opening or on the frame ({@link Surfaces} stops the rest). */
    @Inject(method = "getShape", at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$getShape(BlockState state, BlockGetter getter, BlockPos pos, CollisionContext context,
                                                CallbackInfoReturnable<VoxelShape> cir) {
        if (getter instanceof Level level && Surfaces.linked(level, pos)) {
            cir.setReturnValue(Shapes.empty());
        }
    }

    /** Rails and the like can be put in the opening. */
    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext context) {
        return context.getItemInHand().getItem() instanceof BlockItem item && NetherFrames.fits(item.getBlock().defaultBlockState())
                && Surfaces.linked(context.getLevel(), context.getClickedPos()) || super.canBeReplaced(state, context);
    }

    /** Vanilla only knows openings full of portal blocks. When a linked one breaks, the link goes first. */
    @Inject(method = "updateShape", at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$updateShape(BlockState state, Direction facing, BlockState facingState, LevelAccessor accessor,
                                                   BlockPos pos, BlockPos facingPos, CallbackInfoReturnable<BlockState> cir) {
        if (accessor instanceof Level level && (Surfaces.linked(level, pos) || NetherFrames.detect(level, pos).isPresent())) {
            cir.setReturnValue(state);
        }
    }

    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$entityInside(BlockState state, Level level, BlockPos pos, Entity entity, CallbackInfo ci) {
        if (Surfaces.linked(level, pos)) {
            ci.cancel();
        }
    }

    /** Some particles and the hum are left, so that the portal is still noticed. */
    @Inject(method = "animateTick", at = @At("HEAD"), cancellable = true)
    private void transitional_gateways$animateTick(BlockState state, Level level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (random.nextInt(10) != 0 && NetherFrames.linkedOnClient != null && NetherFrames.linkedOnClient.test(level, pos)) {
            ci.cancel();
        }
    }
}
