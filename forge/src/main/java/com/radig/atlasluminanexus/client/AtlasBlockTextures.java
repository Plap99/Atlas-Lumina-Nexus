package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.InputStream;
import java.io.IOException;
import java.util.*;

/**
 * Samples real block PNGs from Minecraft's ACTIVE resource manager, so vanilla,
 * server packs and many modded/resource-pack block textures use the same pixels
 * they use in game. Missing or dynamic models safely fall back to map colour.
 *
 * This is a top-down 2.5D renderer, NOT a 3D model renderer. Never copies game
 * assets into ALN's JAR or saved worlds; only a bounded, in-memory sprite cache.
 */
public final class AtlasBlockTextures {
    private static final int MAX = 512;
    private static final Map<String, Sprite> SPRITES = new LinkedHashMap<>(128, .75f, true);
    private static final Sprite MISSING = new Sprite(0, 0, new int[0], 0);
    // Promedio calculado UNA sola vez al cargar la textura. Evita que cada
    // bloque del minimapa termine con un pixel arbitrario de color distinto.
    private record Sprite(int width, int height, int[] pixels, int mean) {}
    private static Object resourceManagerIdentity;
    private AtlasBlockTextures() {}

    public static synchronized void clear() {
        SPRITES.clear();
        resourceManagerIdentity = null;
    }

    private static int clamp(int v) { return Math.max(0, Math.min(255, v)); }
    private static int argb(int r, int g, int b) {
        return 0xFF000000 | clamp(r) << 16 | clamp(g) << 8 | clamp(b);
    }

    /** A portable texture reference, e.g. minecraft:grass_block_top. Empty = fallback. */
    static String textureFor(String blockId) {
        if (blockId == null || blockId.isEmpty()) return "";
        String namespace = "minecraft", name = blockId;
        int colon = name.indexOf(':');
        if (colon > 0) { namespace = name.substring(0, colon); name = name.substring(colon + 1); }
        if (name.endsWith("_wall") && !name.contains("wall_sign")) name = name.substring(0, name.length()-5);
        // Vanilla special top faces. Known top variants are resolved explicitly.
        name = switch (name) {
            case "grass_block" -> "grass_block_top";
            case "dirt_path" -> "dirt_path_top";
            case "mycelium" -> "mycelium_top";
            case "podzol" -> "podzol_top";
            case "farmland" -> "farmland";
            case "grass" -> "short_grass";
            case "redstone_ore" -> "redstone_ore";
            case "sandstone" -> "sandstone_top";
            case "red_sandstone" -> "red_sandstone_top";
            case "smooth_sandstone" -> "sandstone_top";
            case "smooth_red_sandstone" -> "red_sandstone_top";
            case "quartz_block" -> "quartz_block_top";
            case "hay_block" -> "hay_block_top";
            case "barrel" -> "barrel_top";
            case "crafting_table" -> "crafting_table_top";
            case "furnace", "blast_furnace" -> "furnace_top";
            case "smoker" -> "smoker_top";
            case "bookshelf" -> "oak_planks";
            case "chest", "trapped_chest", "ender_chest", "decorated_pot" -> "oak_planks";
            case "water", "bubble_column", "lava" -> "";
            default -> name;
        };
        if (name.isEmpty()) return "";
        // Logs, stems and stripped logs are top-down rings, not side bark.
        if (name.endsWith("_log") || name.endsWith("_stem") || name.endsWith("_hyphae")
            || name.endsWith("_wood") || name.startsWith("stripped_") &&
            (name.endsWith("_log") || name.endsWith("_wood") || name.endsWith("_stem") || name.endsWith("_hyphae")))
            name += "_top";
        // Slabs and stairs inherit their material texture. If that texture is
        // unavailable a named fallback is tried by the loading code below.
        if (name.endsWith("_slab") || name.endsWith("_stairs")) {
            String stem=name.substring(0,name.lastIndexOf('_'));
            if(stem.endsWith("_brick"))stem+="s";
            if(stem.matches("oak|spruce|birch|jungle|acacia|dark_oak|mangrove|cherry|bamboo|crimson|warped|pale_oak|poplar"))
                stem+="_planks";
            name=stem;
        }
        return namespace + ":" + name;
    }

    private static Sprite load(String key) {
        try {
            int sep=key.indexOf(':');
            if (sep<=0) return MISSING;
            String namespace=key.substring(0,sep), name=key.substring(sep+1);
            Identifier id=Identifier.fromNamespaceAndPath(namespace, "textures/block/"+name+".png");
            try(InputStream stream=Minecraft.getInstance().getResourceManager().open(id)) {
                BufferedImage img=ImageIO.read(stream);
                if(img==null || img.getWidth()<1 || img.getHeight()<1 || img.getWidth()>512 || img.getHeight()>512) return MISSING;
                int height=img.getHeight();
                // Animated block PNG: use only first square frame (not stacked frames).
                if(height>img.getWidth()) height=img.getWidth();
                int[] pixels=img.getRGB(0,0,img.getWidth(),height,null,0,img.getWidth());
                long sumR=0,sumG=0,sumB=0,sumA=0;
                for(int color:pixels){
                    int alpha=(color>>>24)&255;
                    if(alpha<16)continue;
                    sumR+=((color>>>16)&255)*(long)alpha;
                    sumG+=((color>>>8)&255)*(long)alpha;
                    sumB+=(color&255)*(long)alpha;
                    sumA+=alpha;
                }
                int mean=sumA==0?0:argb((int)(sumR/sumA),(int)(sumG/sumA),(int)(sumB/sumA));
                return new Sprite(img.getWidth(),height,pixels,mean);
            }
        } catch (IOException | RuntimeException ex) { return MISSING; }
    }

    private static synchronized Sprite sprite(String key) {
        Object manager=Minecraft.getInstance().getResourceManager();
        if(resourceManagerIdentity!=manager){ SPRITES.clear(); resourceManagerIdentity=manager; }
        Sprite out=SPRITES.get(key);
        if(out==null){
            out=load(key);
            SPRITES.put(key,out);
            if(SPRITES.size()>MAX) {
                Iterator<String> iter=SPRITES.keySet().iterator();
                if(iter.hasNext()){iter.next();iter.remove();}
            }
        }
        return out;
    }

    private static int tinted(int color,int mapColor,int material){
        int alpha=(color>>>24)&255;
        if(alpha==0)return mapColor|0xFF000000;
        int r=(color>>>16)&255,g=(color>>>8)&255,b=color&255;
        if(material==AtlasTerrainEngine.GRASS || material==AtlasTerrainEngine.LEAVES) {
            int br=(mapColor>>>16)&255,bg=(mapColor>>>8)&255,bb=mapColor&255;
            r=clamp(r*br/125);g=clamp(g*bg/125);b=clamp(b*bb/125);
        }
        if(alpha<255){
            r=(r*alpha+((mapColor>>>16)&255)*(255-alpha))/255;
            g=(g*alpha+((mapColor>>>8)&255)*(255-alpha))/255;
            b=(b*alpha+(mapColor&255)*(255-alpha))/255;
        }
        return argb(r,g,b);
    }

    /**
     * Superficies reconocibles en vez de ruido de pixeles: una base promedio de
     * la textura real y solo un poco de detalle fino a zoom cercano.
     * A 1+ bloques/pixel domina la base; por debajo de medio bloque/pixel se
     * aprecia el texel original. Compatible con resource packs del usuario.
     */
    public static int sample(String texture,double worldX,double worldZ,int mapColor,int material,double blocksPerPixel) {
        if(texture==null || texture.isEmpty() || material==AtlasTerrainEngine.WATER) return 0;
        Sprite s=sprite(texture);
        if(s==MISSING || s.mean()==0) return 0;
        int bx=(int)Math.floor(worldX),bz=(int)Math.floor(worldZ);
        double fx=worldX-bx, fz=worldZ-bz;
        // Sin offsets aleatorios: cada superficie conserva su textura, pero
        // no salta entre cuatro zonas distantes de ella al moverse un bloque.
        int u=Math.min(s.width()-1,(int)Math.floor(fx*s.width()));
        int v=Math.min(s.height()-1,(int)Math.floor(fz*s.height()));
        int pixel=tinted(s.pixels()[v*s.width()+u],mapColor,material);
        int mean=tinted(s.mean(),mapColor,material);
        int detail=blocksPerPixel>=1.0?12:blocksPerPixel>=.50?27:65;
        int inv=100-detail;
        return argb((((mean>>>16)&255)*inv+((pixel>>>16)&255)*detail)/100,
                (((mean>>>8)&255)*inv+((pixel>>>8)&255)*detail)/100,
                ((mean&255)*inv+(pixel&255)*detail)/100);
    }

    /** Fuente anterior, conservada para otras llamadas del mod. */
    public static int sample(String texture,double worldX,double worldZ,int mapColor,int material){
        return sample(texture,worldX,worldZ,mapColor,material,1.0);
    }

    /**
     * Vista cenital: texturas reales con su tinte del bioma, igual que las
     * caras superiores de hierba y hojas en Minecraft. La textura gris NO se
     * debe mezclar con el color del mapa: así aparecía casi blanca en Paso 33.
     * A escala amplia se integra el promedio del bloque para evitar una
     * repetición cuadriculada de texeles en las copas de los árboles.
     */
    public static int aerialSample(String texture,double wx,double wz,
                                   int mapColor,int biomeTint,int material,double blocksPerPixel){
        if(texture==null||texture.isEmpty())return 0;
        Sprite s=sprite(texture);
        if(s==MISSING||s.mean()==0)return 0;
        double fx=wx-Math.floor(wx),fz=wz-Math.floor(wz);
        int u=Math.min(s.width()-1,(int)(fx*s.width()));
        int v=Math.min(s.height()-1,(int)(fz*s.height()));
        int average=aerialTint(s.mean(),mapColor,biomeTint);
        int strength=blocksPerPixel>=1.5?0:blocksPerPixel>=1.0?7
                :blocksPerPixel>=.75?18:blocksPerPixel>=.50?38:64;
        if(material==AtlasTerrainEngine.LEAVES)strength=strength/3;
        if(strength==0)return average;
        int local=aerialTint(s.pixels()[v*s.width()+u],mapColor,biomeTint);
        int rest=100-strength;
        return argb(((((average>>>16)&255)*rest)+((local>>>16)&255)*strength)/100,
                ((((average>>>8)&255)*rest)+((local>>>8)&255)*strength)/100,
                (((average&255)*rest)+(local&255)*strength)/100);
    }

    /** Separate helper permits a deterministic regression test for gray grass. */
    static int aerialTint(int color,int mapColor,int biomeTint){
        int a=(color>>>24)&255;
        if(a==0)return mapColor|0xFF000000;
        int r=(color>>>16)&255,g=(color>>>8)&255,b=color&255;
        if(biomeTint!=0){
            // Mojang usa multiplicación del texel gris por el tint index del
            // bioma. Escalamos ligeramente para compensar la vista cartográfica.
            r=clamp(r*((biomeTint>>>16)&255)/218);
            g=clamp(g*((biomeTint>>>8)&255)/218);
            b=clamp(b*(biomeTint&255)/218);
        }
        if(a<255){
            r=(r*a+((mapColor>>>16)&255)*(255-a))/255;
            g=(g*a+((mapColor>>>8)&255)*(255-a))/255;
            b=(b*a+(mapColor&255)*(255-a))/255;
        }
        return argb(r,g,b);
    }
}
