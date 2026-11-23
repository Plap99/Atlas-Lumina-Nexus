package com.radig.atlasluminanexus.mixin;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import net.minecraft.client.gui.render.pip.PictureInPictureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The 26.3 PiP owns its render targets instead of setting global overrides. */
@Mixin(PictureInPictureRenderer.class)
public interface AtlasPictureInPictureAccessor {
    @Accessor("textureView") GpuTextureView aln$colorView();
    @Accessor("depthTextureView") GpuTextureView aln$depthView();
}
