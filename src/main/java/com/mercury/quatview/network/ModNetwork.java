package com.mercury.quatview.network;

import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/** Registers QuatView's custom C2S network payloads on the NeoForge payload registrar. */

public final class ModNetwork {

    private ModNetwork() {
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(
                DroneInputPayload.TYPE,
                DroneInputPayload.STREAM_CODEC,
                DroneInputPayload::handleServer
        );
    }
}