package com.example.caterpillarmod;

import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.EntityRenderersEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import software.bernie.geckolib.model.DefaultedEntityGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

@Mod.EventBusSubscriber(modid = CaterpillarMod.ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public class ClientSetup {
    @SubscribeEvent
    public static void renderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(CaterpillarMod.CATERPILLAR.get(), Renderer::new);
    }

    private static class Renderer extends GeoEntityRenderer<CaterpillarEntity> {
        Renderer(EntityRendererProvider.Context context) {
            super(context, new DefaultedEntityGeoModel<>(
                    new ResourceLocation(CaterpillarMod.ID, "caterpillar")));
            // 49,5 px del modelo -> 7 bloques de alto y ~1 de ancho
            this.withScale(7.0F * 16.0F / 49.5F);
            this.shadowRadius = 1.2F;
        }

        @Override
        public float getMotionAnimThreshold(CaterpillarEntity animatable) {
            return 0.002F;
        }
    }
}
