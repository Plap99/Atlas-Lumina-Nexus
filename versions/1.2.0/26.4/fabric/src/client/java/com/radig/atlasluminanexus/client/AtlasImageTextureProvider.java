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
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Registers generated images through Minecraft's 26.4 texture-provider API. */
final class AtlasImageTextureProvider implements TextureProvider<TextureContents, TextureResources> {
    private static final Map<Identifier, AtlasImageTextureProvider> ACTIVE = new ConcurrentHashMap<>();
    private static final TextureMetadataSection METADATA =
            new TextureMetadataSection(false, false, MipmapStrategy.AUTO, 0.0f);

    private NativeImage source;

    private AtlasImageTextureProvider(NativeImage source) {
        this.source = source;
    }

    static void register(TextureManager manager, Identifier id, NativeImage image) {
        // 26.4 prepares TextureProvider state asynchronously. Keep an owned copy
        // alive until this provider is explicitly released by its texture owner.
        AtlasImageTextureProvider provider = new AtlasImageTextureProvider(image.mappedCopy(pixel -> pixel));
        try {
            manager.registerProvider(id, provider);
            AtlasImageTextureProvider previous = ACTIVE.put(id, provider);
            if (previous != null) previous.closeSource();
        } catch (RuntimeException ex) {
            provider.closeSource();
            throw ex;
        }
    }

    static void release(TextureManager manager, Identifier id) {
        manager.release(id);
        AtlasImageTextureProvider provider = ACTIVE.remove(id);
        if (provider != null) provider.closeSource();
    }

    @Override
    public synchronized TextureContents prepareState(ResourceManager resources, Identifier id) throws IOException {
        if (source == null) throw new IOException("Texture provider has been released");
        return new TextureContents(source.mappedCopy(pixel -> pixel), METADATA);
    }

    private synchronized void closeSource() {
        if (source != null) {
            source.close();
            source = null;
        }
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
