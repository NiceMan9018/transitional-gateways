package com.NiceMan9018.TransitionalGateways.transitional_gateways.debug;

import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import net.minecraft.network.Connection;

import java.util.concurrent.TimeUnit;

/**
 * A slow connection for the self-test ({@code -Dgateways.selftest.lag=<ms one way>}): holds every packet
 * back for a fixed time in both directions, in order.
 */
final class TestLag extends ChannelDuplexHandler {
    /** Milliseconds one way; 0 for none. */
    static final int MILLIS = Integer.getInteger("gateways.selftest.lag", 0);

    private TestLag() {
    }

    static void install(Connection connection) {
        if (MILLIS > 0) {
            connection.channel().pipeline().addBefore("packet_handler", "gateways_test_lag", new TestLag());
        }
    }

    @Override
    public void channelRead(ChannelHandlerContext context, Object message) {
        context.executor().schedule(() -> context.fireChannelRead(message), MILLIS, TimeUnit.MILLISECONDS);
    }

    @Override
    public void write(ChannelHandlerContext context, Object message, ChannelPromise promise) {
        context.executor().schedule(() -> context.writeAndFlush(message, promise), MILLIS, TimeUnit.MILLISECONDS);
    }
}
