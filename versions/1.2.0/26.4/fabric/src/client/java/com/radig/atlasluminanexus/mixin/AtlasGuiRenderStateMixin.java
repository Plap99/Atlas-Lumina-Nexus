package com.radig.atlasluminanexus.mixin;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.renderer.state.gui.GuiRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Render-state accessor isolated from the client initializer package. */
@Mixin(GuiGraphicsExtractor.class)
public interface AtlasGuiRenderStateMixin {
    @Accessor("guiRenderState") GuiRenderState aln$renderState();
}
