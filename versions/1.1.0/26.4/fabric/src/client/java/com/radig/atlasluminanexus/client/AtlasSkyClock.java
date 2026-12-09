package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.clock.WorldClocks;

/** Reloj pictografico: el sol y la luna se sustituyen por columnas de pixeles. */
public final class AtlasSkyClock {
    private static final int SIDE=13;
    private static final int DAY_SKY=0xFFC0E5F5;
    private static final int NIGHT_SKY=0xFF101F39;
    private static final int DAY_FRAME=0xFFE1C590;
    private static final int NIGHT_FRAME=0xFF273B56;
    private AtlasSkyClock() {}

    /**
     * Ticks 0..12000: sol hacia luna; 12000..24000: luna hacia sol.
     * Con /time y al dormir sigue el tiempo del mundo (no getGameTime).
     */
    static boolean moonAt(int column,long dayTicks,int mode){
        if(mode==0)return false;
        if(mode==2)return true;
        long tick=Math.floorMod(dayTicks,24000L);
        int filled=(int)((tick%12000L)*SIDE/12000L);
        return tick<12000L?column<filled:column>=filled;
    }

    /** No dibujar reloj solar en dimensiones que no tienen ciclo de dia. */
    public static void draw(GuiGraphicsExtractor g,Minecraft mc,int x,int y){
        if(mc.level==null || !mc.level.dimension().toString().contains("minecraft:overworld"))return;
        // Minecraft 26.3 consulta los ticks a traves de ClockInstance.
        // Consultamos el reloj del Overworld, sincronizado con /time y dormir.
        long time=mc.level.clockManager().getInstance(
                mc.level.registryAccess().getOrThrow(WorldClocks.OVERWORLD)).totalTicks();
        int mode=AtlasMinimapConfig.mapLightMode;
        // La transformacion ocurre columna a columna, como una barra de carga.
        // El fondo cambia en los mismos pixeles que el dibujo sol/luna.
        for(int col=-2;col<SIDE+2;col++){
            int px=Math.max(0,Math.min(SIDE-1,col));
            int frame=moonAt(px,time,mode)?NIGHT_FRAME:DAY_FRAME;
            g.fill(x+col,y-2,x+col+1,y+SIDE+2,frame);
        }
        g.outline(x-2,y-2,SIDE+4,SIDE+4,0xFFC4A66C);
        for(int px=0;px<SIDE;px++){
            boolean moon=moonAt(px,time,mode);
            g.fill(x+px,y,x+px+1,y+SIDE,moon?NIGHT_SKY:DAY_SKY);
            for(int py=0;py<SIDE;py++){
                int color=moon?moonPixel(px,py):sunPixel(px,py);
                if(color!=0)g.fill(x+px,y+py,x+px+1,y+py+1,color);
            }
        }
    }

    private static int sunPixel(int x,int y){
        int dx=x-6,dy=y-6,d2=dx*dx+dy*dy;
        if(d2<=17)return d2<=8?0xFFFFE8A3:0xFFFFBC48;
        if(d2>=25&&d2<=45&&(dx==0||dy==0||Math.abs(dx)==Math.abs(dy)))
            return 0xFFFFCB57;
        return 0;
    }
    private static int moonPixel(int x,int y){
        int dx=x-6,dy=y-6,d2=dx*dx+dy*dy;
        int darkX=dx-3,darkY=dy-2;
        if(d2<=24&&darkX*darkX+darkY*darkY>19)
            return d2<12?0xFFF9E8B8:0xFFBDD8EB;
        if((x==10&&y==3)||(x==11&&y==9)||(x==8&&y==1))return 0xFF80BFFF;
        return 0;
    }
}
