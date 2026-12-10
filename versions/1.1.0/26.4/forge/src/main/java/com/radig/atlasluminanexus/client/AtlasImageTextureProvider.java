package com.radig.atlasluminanexus.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.client.resources.metadata.texture.TextureMetadataSection;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.nio.file.Path;

/** Registers generated images through Minecraft's 26.4 texture-provider API. */
final class AtlasImageTextureProvider implements TextureProvider<TextureContents, TextureResources> {
    private static final TextureMetadataSection METADATA =
            new TextureMetadataSection(false, false, MipmapStrategy.AUTO, 0.0f);

    private final NativeImage source;

    private AtlasImageTextureProvider(NativeImage source) {
        this.source = source;
    }

    static void register(TextureManager manager, Identifier id, NativeImage image) {
        manager.registerProvider(id, new AtlasImageTextureProvider(image));
    }

    @Override
    public TextureContents prepareState(ResourceManager resources, Identifier id) {
        return new TextureContents(source.mappedCopy(pixel -> pixel), METADATA);
    }

    @Override
    public TextureContents missingState() {
        return TextureContents.createMissing();
    }

    @Override
    public TextureResources createTexture(TextureContents contents, Identifier id) {
        return TextureResources.from2dImage(() -> id.toString(), contents.image());
    }

    @Override
    public void dumpContents(Identifier id, Path path, TextureResources texture) {
        texture.dumpContents(id, path);
    }

    @Override
    public void releaseTexture(TextureResources texture) {
        texture.close();
    }
}
