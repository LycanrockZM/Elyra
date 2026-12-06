package com.elyra;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.util.FakePlayer;

public final class ElyraPlayer extends FakePlayer {

    public ElyraPlayer(ServerLevel level, GameProfile profile) {
        super(level, profile);
    }

}
