package com.elyra;

import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;

/** Conexión falsa: Elyra no tiene cliente real, así que los paquetes no van a ningún sitio. */
public class ElyraConnection extends Connection {
    public ElyraConnection(PacketFlow flow) {
        super(flow);
        // Al registrarse como manejador de un canal de pruebas, Connection
        // se asigna a sí misma ese canal (el campo es privado y no se puede fijar a mano).
        new EmbeddedChannel(this);
    }
}
