package com.elyra;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public final class ElyraPlayer extends ServerPlayer {

    public ElyraPlayer(
            MinecraftServer server,
            ServerLevel level,
            GameProfile profile
    ) {
        super(
            server,
            level,
            profile,
            ClientInformation.createDefault()
        );
    }
}
