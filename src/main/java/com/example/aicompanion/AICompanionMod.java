package com.example.aicompanion;

import com.example.aicompanion.ai.CompanionConfig;
import com.example.aicompanion.entity.CompanionEntity;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;

import java.util.List;
import java.util.function.Predicate;

public class AICompanionMod implements ModInitializer {
    public static final String ID = "aicompanion";

    public static final EntityType<CompanionEntity> COMPANION = Registry.register(
            Registries.ENTITY_TYPE, Identifier.of(ID, "companion"),
            FabricEntityTypeBuilder.create(SpawnGroup.MISC, CompanionEntity::new)
                    .dimensions(EntityDimensions.fixed(0.6f, 1.8f)).trackRangeBlocks(64).build());

    private static List<? extends CompanionEntity> mine(ServerPlayerEntity p) {
        ServerWorld w = p.getServerWorld();
        return w.getEntitiesByType(COMPANION, c -> p.getUuid().equals(c.getOwnerId()));
    }

    private static void reply(ServerCommandSource src, String text) {
        src.sendFeedback(() -> Text.literal(text), false);
    }

    @Override
    public void onInitialize() {
        CompanionConfig.load();
        FabricDefaultAttributeRegistry.register(COMPANION, CompanionEntity.createAttributes());

        // Настройки может менять оператор, а в одиночной игре — любой.
        Predicate<ServerCommandSource> admin = s -> s.hasPermissionLevel(2) || s.getServer().isSingleplayer();

        CommandRegistrationCallback.EVENT.register((d, reg, env) -> d.register(
            CommandManager.literal("companion")
                .then(CommandManager.literal("spawn").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    ServerWorld w = p.getServerWorld();
                    CompanionEntity c = COMPANION.create(w);
                    c.refreshPositionAndAngles(p.getX(), p.getY(), p.getZ(), p.getYaw(), 0);
                    c.setOwner(p);
                    w.spawnEntity(c);
                    reply(ctx.getSource(), "Игрок появился. Он действует сам; пиши в чат — он слышит и отвечает. Брось ему предметы — подберёт.");
                    return 1;
                }))
                .then(CommandManager.literal("dismiss").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    for (CompanionEntity c : mine(p)) c.discard();
                    return 1;
                }))
                .then(CommandManager.literal("stop").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    for (CompanionEntity c : mine(p)) c.getAgent().stopAll();
                    reply(ctx.getSource(), "Остановил текущие дела.");
                    return 1;
                }))
                .then(CommandManager.literal("pause").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    for (CompanionEntity c : mine(p)) c.getAgent().setPaused(true);
                    reply(ctx.getSource(), "Пауза: он стоит и не тратит запросы к Gemini. /companion resume — продолжить.");
                    return 1;
                }))
                .then(CommandManager.literal("resume").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    for (CompanionEntity c : mine(p)) c.getAgent().setPaused(false);
                    reply(ctx.getSource(), "Продолжаем.");
                    return 1;
                }))
                .then(CommandManager.literal("status").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    List<? extends CompanionEntity> list = mine(p);
                    if (list.isEmpty()) reply(ctx.getSource(), "Компаньона нет. /companion spawn");
                    for (CompanionEntity c : list) {
                        reply(ctx.getSource(), "Здоровье " + (int) c.getHealth() + "/20 | " + c.getAgent().status());
                    }
                    return 1;
                }))
                .then(CommandManager.literal("inv").executes(ctx -> {
                    ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                    for (CompanionEntity c : mine(p)) reply(ctx.getSource(), "Инвентарь: " + c.inventorySummary());
                    return 1;
                }))
                .then(CommandManager.literal("key").requires(admin)
                    .then(CommandManager.argument("key", StringArgumentType.greedyString()).executes(ctx -> {
                        CompanionConfig.get().apiKey = StringArgumentType.getString(ctx, "key").trim();
                        CompanionConfig.save();
                        reply(ctx.getSource(), "API-ключ сохранён.");
                        return 1;
                    })))
                .then(CommandManager.literal("model").requires(admin)
                    .then(CommandManager.argument("model", StringArgumentType.word()).executes(ctx -> {
                        CompanionConfig.get().model = StringArgumentType.getString(ctx, "model");
                        CompanionConfig.save();
                        reply(ctx.getSource(), "Модель: " + CompanionConfig.get().model);
                        return 1;
                    })))
                .then(CommandManager.literal("name").requires(admin)
                    .then(CommandManager.argument("name", StringArgumentType.word()).executes(ctx -> {
                        String n = StringArgumentType.getString(ctx, "name");
                        CompanionConfig.get().companionName = n;
                        CompanionConfig.save();
                        ServerPlayerEntity p = ctx.getSource().getPlayerOrThrow();
                        for (CompanionEntity c : mine(p)) c.setCustomName(Text.literal(n));
                        reply(ctx.getSource(), "Имя: " + n);
                        return 1;
                    })))
                .then(CommandManager.literal("blocks").requires(admin)
                    .then(CommandManager.literal("infinite").executes(ctx -> {
                        CompanionConfig.get().infiniteBlocks = true;
                        CompanionConfig.save();
                        reply(ctx.getSource(), "Строит без расхода блоков.");
                        return 1;
                    }))
                    .then(CommandManager.literal("survival").executes(ctx -> {
                        CompanionConfig.get().infiniteBlocks = false;
                        CompanionConfig.save();
                        reply(ctx.getSource(), "Строит только из своих блоков.");
                        return 1;
                    })))
        ));

        // Игрок пишет в чат — компаньон это слышит (отвечает сам, когда решит).
        ServerMessageEvents.CHAT_MESSAGE.register((msg, sender, params) -> {
            String text = msg.getSignedContent();
            for (CompanionEntity c : mine(sender)) {
                c.getAgent().hear(sender.getName().getString(), text);
            }
        });
    }
}
