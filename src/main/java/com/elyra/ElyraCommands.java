package com.elyra;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.level.ServerPlayer;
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
                .then(Commands.literal("testai")
                    .executes(ctx -> testAI(ctx.getSource()))
                )
                .then(Commands.literal("status")
                    .executes(ctx -> status(ctx.getSource()))
                )
                .then(Commands.literal("memory")
                    .executes(ctx -> memory(ctx.getSource()))
                )
                .then(Commands.literal("home")
                    .executes(ctx -> home(ctx.getSource()))
                )
        );
    }

    private static ElyraPlayer findElyra(MinecraftServer server) {
        for (ServerPlayer player :
                server.getPlayerList().getPlayers()) {
            if (player instanceof ElyraPlayer elyra) {
                return elyra;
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

        ElyraPlayer elyra = new ElyraPlayer(
            server,
            level,
            profile
        );

        elyra.setPos(
            source.getPosition().x,
            source.getPosition().y,
            source.getPosition().z
        );

        elyra.setYRot(source.getRotation().y);
        elyra.setXRot(source.getRotation().x);

        server.getPlayerList().placeNewPlayer(
            new ElyraConnection(PacketFlow.SERVERBOUND),
            elyra,
            CommonListenerCookie.createInitial(profile, false)
        );

        source.sendSuccess(
            () -> Component.literal("Elyra ha aparecido."),
            true
        );

        return 1;
    }


    private static int status(CommandSourceStack source) {
        ElyraPlayer elyra = findElyra(source.getServer());
        if (elyra == null) {
            source.sendFailure(Component.literal("Elyra no está en el mundo."));
            return 0;
        }

        String status = "Elyra | Salud: " + elyra.getHealth() + "/20"
                + " | Hambre: " + elyra.getFoodData().getFoodLevel() + "/20"
                + " | Tarea: " + ElyraSurvivalController.currentTask(elyra)
                + " | Inventario: " + ElyraSurvivalController.describeInventory(elyra);
        source.sendSuccess(() -> Component.literal(status), false);
        return 1;
    }

    private static int home(CommandSourceStack source) {
        source.sendSuccess(
                () -> Component.literal("Base de Elyra: " + ElyraWorldMemoryStore.homeSummary()),
                false
        );
        return 1;
    }

    private static int memory(CommandSourceStack source) {
        source.sendSuccess(
                () -> Component.literal("Memoria de Elyra: " + ElyraWorldMemoryStore.summary()),
                false
        );
        return 1;
    }

    private static int testAI(CommandSourceStack source) {
        MinecraftServer server = source.getServer();

        server.getPlayerList().broadcastSystemMessage(
            Component.literal("Elyra: Estoy pensando..."),
            false
        );

        ElyraAIClient.think(
                "Eres Elyra. Responde en español con una frase breve para confirmar que la conexión funciona."
        ).whenComplete((response, error) -> server.execute(() -> {
            if (error != null) {
                Throwable cause = error.getCause() != null
                        ? error.getCause()
                        : error;

                server.getPlayerList().broadcastSystemMessage(
                    Component.literal("Elyra AI: Error de conexión: " + cause.getMessage()),
                    false
                );
                return;
            }

            String spoken = response == null ? "" : response.response();
            server.getPlayerList().broadcastSystemMessage(
                Component.literal("Elyra: " + spoken),
                false
            );
        }));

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

        source.getServer().getPlayerList().remove(elyra);

        source.sendSuccess(
            () -> Component.literal("Elyra se ha ido."),
            true
        );

        return 1;
    }
}
