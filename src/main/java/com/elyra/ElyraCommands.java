package com.elyra;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class ElyraCommands {
    private static final String NAME = "Elyra";

    private ElyraCommands() {}

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();
        dispatcher.register(
            Commands.literal("elyra")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("spawn").executes(ctx -> spawn(ctx.getSource())))
                .then(Commands.literal("remove").executes(ctx -> remove(ctx.getSource())))
        );
    }

    private static int spawn(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        if (server.getPlayerList().getPlayerByName(NAME) != null) {
            source.sendFailure(Component.literal("Elyra ya está aquí."));
            return 0;
        }
        ServerLevel level = source.getLevel();
        Vec3 pos = source.getPosition();
        Vec2 rot = source.getRotation();

        GameProfile profile = new GameProfile(UUIDUtil.createOfflinePlayerUUID(NAME), NAME);
        ServerPlayer elyra = new ServerPlayer(server, level, profile, ClientInformation.createDefault());

        server.getPlayerList().placeNewPlayer(
            new ElyraConnection(PacketFlow.SERVERBOUND),
            elyra,
            CommonListenerCookie.createInitial(profile, false)
        );
        elyra.connection.teleport(pos.x, pos.y, pos.z, rot.y, rot.x);

        source.sendSuccess(() -> Component.literal("Elyra ha aparecido."), true);
        return 1;
    }

    private static int remove(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        ServerPlayer elyra = server.getPlayerList().getPlayerByName(NAME);
        if (elyra == null) {
            source.sendFailure(Component.literal("Elyra no está en el mundo."));
            return 0;
        }
        server.getPlayerList().remove(elyra);
        source.sendSuccess(() -> Component.literal("Elyra se ha ido."), true);
        return 1;
    }
}
