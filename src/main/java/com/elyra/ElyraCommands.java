package com.elyra;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class ElyraCommands {

    private static final String NAME = "Elyra";

    private ElyraCommands() {}

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher =
                event.getDispatcher();

        dispatcher.register(
            Commands.literal("elyra")
                .requires(Commands.hasPermission(
                    Commands.LEVEL_GAMEMASTERS
                ))
                .then(Commands.literal("spawn")
                    .executes(ctx -> spawn(ctx.getSource()))
                )
                .then(Commands.literal("remove")
                    .executes(ctx -> remove(ctx.getSource()))
                )
        );
    }

    private static ElyraPlayer findElyra(MinecraftServer server) {
        for (ServerLevel level : server.getAllLevels()) {
            for (ServerPlayer player : level.players()) {
                if (player instanceof ElyraPlayer elyra) {
                    return elyra;
                }
            }
        }
        return null;
    }

    private static int spawn(CommandSourceStack source) {
        MinecraftServer server = source.getServer();

        if (findElyra(server) != null) {
            source.sendFailure(
                Component.literal("Elyra ya está aquí.")
            );
            return 0;
        }

        ServerLevel level = source.getLevel();

        GameProfile profile = new GameProfile(
            UUIDUtil.createOfflinePlayerUUID(NAME),
            NAME
        );

        ElyraPlayer elyra = new ElyraPlayer(level, profile);

        elyra.setPos(
            source.getPosition().x,
            source.getPosition().y,
            source.getPosition().z
        );

        elyra.setYRot(source.getRotation().y);
        elyra.setXRot(source.getRotation().x);

        level.addNewPlayer(elyra);

        source.sendSuccess(
            () -> Component.literal("Elyra ha aparecido."),
            true
        );

        return 1;
    }

    private static int remove(CommandSourceStack source) {
        ElyraPlayer elyra = findElyra(source.getServer());

        if (elyra == null) {
            source.sendFailure(
                Component.literal("Elyra no está en el mundo.")
            );
            return 0;
        }

        elyra.remove(
            Entity.RemovalReason.DISCARDED
        );

        source.sendSuccess(
            () -> Component.literal("Elyra se ha ido."),
            true
        );

        return 1;
    }
}
