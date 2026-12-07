package com.elyra;

import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.ServerChatEvent;

@Mod(Elyra.MODID)
public class Elyra {
    public static final String MODID = "elyra";

    public Elyra() {
        NeoForge.EVENT_BUS.addListener(ElyraCommands::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(ElyraAIController::onServerTick);
        NeoForge.EVENT_BUS.addListener(ElyraAIController::onPlayerChat);
    }
}
