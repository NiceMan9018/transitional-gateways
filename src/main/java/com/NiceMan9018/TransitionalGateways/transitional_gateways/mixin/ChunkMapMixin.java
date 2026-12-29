package com.NiceMan9018.TransitionalGateways.transitional_gateways.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalIntRef;
import java.util.Queue;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Vanilla retries the unload of a chunk that a neighbour's loading still needs by queueing it again,
 * and takes it out again in the same loop, until the tick has no time left. That is the time chunks
 * load in, so a gateway's view (many chunks at once) came in at about one chunk a tick. What is
 * queued during the loop now waits for the next tick.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {
    /** Optional: other mods fix or replace this loop too. */
    @WrapOperation(method = "processUnloads", require = 0,
            at = @At(value = "INVOKE", target = "Ljava/util/Queue;poll()Ljava/lang/Object;"))
    private Object transitional_gateways$eachOnce(Queue<?> queue, Operation<Object> original,
                                                  @Share("left") LocalIntRef left) {
        // One more than what is left; 0 is the first call of this tick.
        if (left.get() == 0) {
            left.set(queue.size() + 1);
        }
        if (left.get() == 1) {
            return null;
        }
        left.set(left.get() - 1);
        return original.call(queue);
    }
}
