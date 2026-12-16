package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import java.util.Locale;

/** La auténtica aguja de la brújula vanilla, orientada al norte del mapa. */
public final class AtlasWorldCompass {
    private static final Identifier[] VANILLA_FRAMES=new Identifier[32];
    private static final int GOLD=0xFFE7C780;
    static {
        // Minecraft ya contiene las 32 posiciones de la aguja del objeto.
        // Mostramos el fotograma adecuado, en vez de dejar que siga al spawn.
        for(int i=0;i<VANILLA_FRAMES.length;i++){
            VANILLA_FRAMES[i]=Identifier.fromNamespaceAndPath("minecraft",
                    "textures/item/compass_"+String.format(Locale.ROOT,"%02d",i)+".png");
        }
    }
    private AtlasWorldCompass() {}

    /** x/y son la esquina superior izquierda, igual que el marco sol/luna. */
    public static void draw(GuiGraphicsExtractor g,Minecraft mc,int x,int y,
                            double yaw,double pitch,boolean is3D){
        g.fill(x,y,x+21,y+21,0xF0152738);
        g.outline(x,y,21,21,GOLD);
        // Proyección del norte (-Z) en la cámara cenital o inclinada.
        double nx=is3D?Math.sin(yaw):0.0;
        double ny=is3D?-Math.sin(pitch)*Math.cos(yaw):-1.0;
        // Fotograma 16 = rojo arriba; 24 = derecha; 0 = abajo; 8 = izquierda.
        int frame=(16+(int)Math.round(Math.atan2(nx,-ny)*16.0/Math.PI))&31;
        g.blit(VANILLA_FRAMES[frame],x+2,y+2,x+18,y+18,0,1,0,1);
    }
}
