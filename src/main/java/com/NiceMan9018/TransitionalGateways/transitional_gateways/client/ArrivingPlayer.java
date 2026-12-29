package com.NiceMan9018.TransitionalGateways.transitional_gateways.client;

/** For the mixin, which is in another package. */
public final class ArrivingPlayer {
    private ArrivingPlayer() {
    }

    /** @param place puts the player where the server says */
    public static void placed(Runnable place) {
        ClientCrossing.placed(place);
    }
}
