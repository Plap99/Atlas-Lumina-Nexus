package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.clock.WorldClocks;

/** Iluminacion cartografica; nunca altera los pixeles guardados del mundo. */
public final class AtlasMapLighting {
    public static final String[] MODES={"Día", "Automático", "Noche"};
    private AtlasMapLighting() {}

    public static float brightness(Minecraft mc) {
        int mode=AtlasMinimapConfig.mapLightMode;
        if(mode==0)return 1.0f;
        if(mode==2)return 0.32f;
        if(mc.level==null || !mc.level.dimension().toString().contains("minecraft:overworld"))return 1.0f;
        // El modo automatico utiliza el MISMO reloj que dibuja el sol/luna.
        // getSkyDarken() solo puede marcar "dia" incluso con luna en pantalla
        // segun la fase del frame; eso dejaba Auto: Dia en plena noche.
        long time=mc.level.clockManager().getInstance(
                mc.level.registryAccess().getOrThrow(WorldClocks.OVERWORLD)).totalTicks();
        long tick=Math.floorMod(time,24000L);
        float darkness=timeDarkness(tick);
        int sky=Math.max(0,Math.min(11,mc.level.getSkyDarken()));
        float weatherDim=Math.max(0f,(sky-2)/10f)*0.22f;
        return lerp(1.0f,0.32f,Math.max(darkness,weatherDim));
    }

    /** Curva diurna que también responde a /time y al dormir. */
    static float timeDarkness(long tick){
        tick=Math.floorMod(tick,24000L);
        if(tick<11500L)return 0f;
        if(tick<13500L)return (tick-11500L)/2000f;
        if(tick<22500L)return 1f;
        return (24000L-tick)/1500f;
    }

    private static float lerp(float a,float b,float t){return a+(b-a)*Math.max(0,Math.min(1,t));}

    /** Retains existing alpha; the original cached colour is never modified. */
    public static int shade(int color,float brightness){
        if(color==0 || brightness>=0.999f)return color;
        // Noche: azules frios, verdes y amarillos oscurecidos. Dia intacto.
        float night=1.0f-brightness;
        int r=Math.min(255,Math.round(((color>>>16)&255)*brightness));
        int g=Math.min(255,Math.round(((color>>>8)&255)*(brightness+0.04f*night)));
        int b=Math.min(255,Math.round((color&255)*(brightness+0.18f*night)));
        return (color&0xFF000000)|(r<<16)|(g<<8)|b;
    }

    /** Tinted translucent overlay for the GPU-backed world map terrain only. */
    public static int overlay(Minecraft mc){
        int alpha=Math.round((1.0f-brightness(mc))*225f);
        return (alpha<<24)|0x00051222;
    }

    /** Etiqueta discreta para comprobar el modo en el mapa mundial. */
    public static String modeLabel(Minecraft mc){
        if(AtlasMinimapConfig.mapLightMode==0)return "Dia fijo";
        if(AtlasMinimapConfig.mapLightMode==2)return "Noche fija";
        float b=brightness(mc);
        if(b>=0.84f)return "Auto: Dia";
        if(b<=0.46f)return "Auto: Noche";
        return "Auto: Crepusculo";
    }
}
