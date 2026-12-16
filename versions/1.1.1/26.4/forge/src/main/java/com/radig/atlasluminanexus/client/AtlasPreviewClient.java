package com.radig.atlasluminanexus.client;

import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.resources.Identifier;
import java.nio.file.*;
import java.util.UUID;

/** Stored preview snapshots, isolated by the same hashed world as JSON. */
public final class AtlasPreviewClient {
    private AtlasPreviewClient() {}
    private static UUID loadedId;
    private static Identifier loadedTextureId;
    private static Path externalLoadedPath;
    private static Identifier externalLoadedTextureId;

    public static Path previewFile(Minecraft mc, UUID id) {
        Path waypointFile = AtlasWaypointClient.storageFile(mc);
        if (waypointFile == null) return null;
        return waypointFile.getParent().resolve("previews")
            .resolve(waypointFile.getFileName().toString().replace(".json", ""))
            .resolve(id.toString() + ".png");
    }
    public static void capture(Minecraft mc, UUID id) {
        Path target = previewFile(mc, id);
        if (target == null || mc.level == null) return;
        // The callback supplies an owned NativeImage. Resize before writing to keep files tiny.
        Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), source -> {
            try (source) {
                Files.createDirectories(target.getParent());
                int sw = source.getWidth(), sh = source.getHeight();
                int w = 192, h = 108;
                int cropW = Math.min(sw, Math.round(sh * (w / (float) h)));
                int cropH = Math.min(sh, Math.round(sw * (h / (float) w)));
                int ox = (sw - cropW) / 2, oy = (sh - cropH) / 2;
                try (NativeImage small = new NativeImage(w, h, false)) {
                    source.resizeSubRectTo(ox, oy, cropW, cropH, small);
                    Path tmp = target.resolveSibling(id + ".tmp.png");
                    small.writeToFile(tmp);
                    Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
                }
                clear(id);
            } catch (Exception ex) {
                System.err.println("[ALN] Preview capture failed: " + ex);
            }
        });
    }
    public static void delete(Minecraft mc, UUID id) {
        Path p = previewFile(mc, id);
        if (p != null) try { Files.deleteIfExists(p); } catch (Exception ex) {
            System.err.println("[ALN] Could not delete old preview: " + ex);
        }
        clear(id);
    }
    public static Identifier texture(Minecraft mc, UUID id) {
        if (id.equals(loadedId)) return loadedTextureId;
        clear(null);
        Path p = previewFile(mc, id);
        if (p == null || !Files.isRegularFile(p)) return null;
        try (var stream = Files.newInputStream(p); NativeImage image = NativeImage.read(stream)) {
            loadedId = id;
            loadedTextureId = Identifier.fromNamespaceAndPath("atlasluminanexus", "preview/" + id.toString().replace("-", ""));
            AtlasImageTextureProvider.register(mc.getTextureManager(), loadedTextureId, image);
            return loadedTextureId;
        } catch (Exception ex) {
            loadedId = null;
            loadedTextureId = null;
            System.err.println("[ALN] Could not read preview: " + ex);
            return null;
        }
    }
    public static Identifier textureId(Minecraft mc, UUID id) {
        return texture(mc, id);
    }
    public static Identifier textureFromFile(Minecraft mc, Path path) {
        if (path == null || !Files.isRegularFile(path)) return null;
        Path normalized = path.toAbsolutePath().normalize();
        if (normalized.equals(externalLoadedPath)) return externalLoadedTextureId;
        clearExternal(mc);
        try (var stream = Files.newInputStream(normalized); NativeImage image = NativeImage.read(stream)) {
            String key = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(normalized.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8))).substring(0, 24);
            externalLoadedPath = normalized;
            externalLoadedTextureId = Identifier.fromNamespaceAndPath("atlasluminanexus", "import_preview/" + key);
            AtlasImageTextureProvider.register(mc.getTextureManager(), externalLoadedTextureId, image);
            return externalLoadedTextureId;
        } catch (Exception ex) {
            externalLoadedPath = null;
            externalLoadedTextureId = null;
            System.err.println("[ALN] Could not read import preview: " + ex);
            return null;
        }
    }
    private static void clearExternal(Minecraft mc) {
        if (externalLoadedTextureId != null)
            AtlasImageTextureProvider.release(mc.getTextureManager(), externalLoadedTextureId);
        externalLoadedPath = null;
        externalLoadedTextureId = null;
    }
    public static void clear(UUID id) {
        if (id != null && !id.equals(loadedId)) return;
        if (loadedTextureId != null) {
            AtlasImageTextureProvider.release(Minecraft.getInstance().getTextureManager(), loadedTextureId);
            loadedTextureId = null;
        }
        loadedId = null;
    }
}
