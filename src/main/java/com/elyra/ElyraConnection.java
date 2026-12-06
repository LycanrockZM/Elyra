package com.elyra;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.neoforged.neoforge.network.registration.NetworkRegistry;

public final class ElyraConnection extends Connection {

    public ElyraConnection(PacketFlow flow) {
        super(flow);

        new EmbeddedChannel(this);

        NetworkRegistry.configureMockConnection(this);
    }
}
