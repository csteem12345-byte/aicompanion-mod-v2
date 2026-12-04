package com.example.aicompanion.client;

import com.example.aicompanion.AICompanionMod;
import com.example.aicompanion.entity.CompanionEntity;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.EntityRendererRegistry;
import net.minecraft.client.render.entity.BipedEntityRenderer;
import net.minecraft.client.render.entity.EntityRendererFactory;
import net.minecraft.client.render.entity.feature.ArmorFeatureRenderer;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModelLayers;
import net.minecraft.client.render.entity.model.PlayerEntityModel;
import net.minecraft.util.Identifier;

public class AICompanionClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        EntityRendererRegistry.register(AICompanionMod.COMPANION, CompanionRenderer::new);
    }

    /** Рендер в виде модели игрока (широкие руки, как на скине) со скином из мода. */
    static class CompanionRenderer extends BipedEntityRenderer<CompanionEntity, PlayerEntityModel<CompanionEntity>> {
        private static final Identifier TEXTURE = Identifier.of(AICompanionMod.ID, "textures/entity/companion.png");

        CompanionRenderer(EntityRendererFactory.Context ctx) {
            super(ctx, new PlayerEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER), false), 0.5f);
            this.addFeature(new ArmorFeatureRenderer<>(this,
                    new BipedEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER_INNER_ARMOR)),
                    new BipedEntityModel<>(ctx.getPart(EntityModelLayers.PLAYER_OUTER_ARMOR)),
                    ctx.getModelManager()));
        }

        @Override
        public Identifier getTexture(CompanionEntity entity) { return TEXTURE; }
    }
}
