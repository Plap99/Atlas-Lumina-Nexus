package com.radig.atlasluminanexus.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Exposes Minecraft's render-state queue without bypassing the Blaze3D backend. */
@Mixin(GuiGraphicsExtractor.class)
public interface AtlasGuiGraphicsAccessor {
    @Accessor("guiRenderState") GuiRenderState aln$renderState();
}
