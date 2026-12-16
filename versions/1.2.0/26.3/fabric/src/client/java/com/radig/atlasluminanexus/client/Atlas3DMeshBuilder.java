package com.radig.atlasluminanexus.client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Builds actual three-dimensional top and exposed-wall triangles from the map's
 * recorded height samples. The renderer, rather than this class, handles the
 * orthographic camera and GPU depth buffer. No chunks are generated or loaded.
 *
 * 1.2.0 (modo Realista):
 *  - Las caras superiores usan AtlasRealisticTerrain (sombras, oclusion, agua).
 *  - Los muros se iluminan con el MISMO sol del noroeste que proyecta las
 *    sombras, con luz de cielo azulada en las caras a la sombra.
 *  - Oclusion de contacto por vertice: los muros se oscurecen hacia el suelo.
 *  - Bloques de hierba con costado de tierra y franja verde superior.
 *  - Copas de arbol como volumen de ~3 bloques con suelo sombreado debajo,
 *    en vez de columnas macizas hasta el piso.
 *  - Agua ligeramente por debajo de la orilla y sin paredes.
 */
public final class Atlas3DMeshBuilder {
    private Atlas3DMeshBuilder() {}

    public record Surface(int height, int argb, int material, int ground, int groundArgb) {
        public static final Surface EMPTY = new Surface(Integer.MIN_VALUE, 0, 0, Integer.MIN_VALUE, 0);
        public Surface(int height, int argb) { this(height, argb, 0, Integer.MIN_VALUE, 0); }
        public boolean valid() { return height != Integer.MIN_VALUE && (argb >>> 24) != 0; }
    }

    @FunctionalInterface public interface Sampler { Surface sample(int blockX, int blockZ, int size); }
    /** La referencia de alturas es exactamente la misma que forma los cubos GPU. */
    public record Mesh(byte[] bytes, int vertices, int originX, int originZ, long id,
                       int step, int cellsX, int cellsZ, int[] heights) {
        public int surfaceAt(double worldX,double worldZ){
            int gx=Math.floorDiv((int)Math.floor(worldX)-originX,step);
            int gz=Math.floorDiv((int)Math.floor(worldZ)-originZ,step);
            if(gx<0||gz<0||gx>=cellsX||gz>=cellsZ)return Integer.MIN_VALUE;
            return heights[gx*cellsZ+gz];
        }
    }

    private static final int VERTEX_BYTES = 16;
    private static final int WATER = AtlasTerrainEngine.WATER, LEAVES = AtlasTerrainEngine.LEAVES,
            GRASS = AtlasTerrainEngine.GRASS;
    /** Costado de un bloque de hierba (tierra) en sRGB. */
    private static final int DIRT_SIDE = 0xFF7B5A3E;
    private ByteBuffer data = ByteBuffer.allocate(256 * 1024).order(ByteOrder.nativeOrder());

    private void vertex(float x, float y, float z, int argb) {
        if (data.remaining() < VERTEX_BYTES) {
            ByteBuffer next = ByteBuffer.allocate(data.capacity() * 2).order(ByteOrder.nativeOrder());
            data.flip();next.put(data);data=next;
        }
        data.putFloat(x).putFloat(y).putFloat(z);
        data.put((byte)(argb >>> 16)).put((byte)(argb >>> 8))
            .put((byte)argb).put((byte)(argb >>> 24));
    }

    /** Cuadrilatero con un color por vertice (gradientes de oclusion). */
    private void quad(int c0,int c1,int c2,int c3,
                      float x0,float y0,float z0,float x1,float y1,float z1,
                      float x2,float y2,float z2,float x3,float y3,float z3) {
        vertex(x0,y0,z0,c0);vertex(x1,y1,z1,c1);vertex(x2,y2,z2,c2);
        vertex(x0,y0,z0,c0);vertex(x2,y2,z2,c2);vertex(x3,y3,z3,c3);
    }
    private void quad(int c, float x0,float y0,float z0,float x1,float y1,float z1,
                      float x2,float y2,float z2,float x3,float y3,float z3) {
        quad(c,c,c,c,x0,y0,z0,x1,y1,z1,x2,y2,z2,x3,y3,z3);
    }

    private static int shadow(int color, float strength) {
        return tint(color,strength,strength,strength);
    }
    private static int tint(int color,float r,float g,float b){
        int rr=Math.min(255,(int)(((color>>>16)&255)*r));
        int gg=Math.min(255,(int)(((color>>>8)&255)*g));
        int bb=Math.min(255,(int)((color&255)*b));
        return 0xFF000000 | (rr<<16) | (gg<<8) | bb;
    }

    private static int neighboringHeight(Surface[][] grid,int gx,int gz,int fallback) {
        if(gx<0||gz<0||gx>=grid.length||gz>=grid[gx].length)return fallback;
        Surface other=grid[gx][gz];return other.valid()?other.height():fallback;
    }

    /**
     * Cheap directional shadow casting from previously surveyed heights.
     * Used by the non-realistic engines, whose top colours carry no shadows.
     */
    private static float daylight(Surface[][] grid,int gx,int gz,int height,int step){
        float factor=1f;
        for(int distance=1;distance<=5;distance++){
            int nw=neighboringHeight(grid,gx-distance,gz-distance,height);
            int n=neighboringHeight(grid,gx,gz-distance,height);
            int w=neighboringHeight(grid,gx-distance,gz,height);
            int blocker=Math.max(nw,Math.max(n,w));
            float excess=blocker-height-distance*step*0.78f;
            if(excess>0){
                float shade=1f-Math.min(.41f,excess*.038f);
                factor=Math.min(factor,shade);
            }
        }
        int tall=0;
        if(neighboringHeight(grid,gx-1,gz,height)>height+1)tall++;
        if(neighboringHeight(grid,gx+1,gz,height)>height+1)tall++;
        if(neighboringHeight(grid,gx,gz-1,height)>height+1)tall++;
        if(neighboringHeight(grid,gx,gz+1,height)>height+1)tall++;
        return Math.max(.52f,factor-tall*.035f);
    }

    // Caras verticales con el sol al noroeste (38 grados) del motor realista.
    // Norte/oeste: sol directo + cielo. Sur/este: solo cielo, tono frio.
    private static final float[] LIT   = {0.97f, 0.93f, 0.86f};
    private static final float[] SHADE = {0.50f, 0.54f, 0.62f};
    private static final float BASE_AO = 0.66f;

    /**
     * Muro con gradiente vertical: la base (contacto con el suelo) mas oscura.
     * Para hierba agrega una franja verde superior y el resto en tierra.
     */
    private void wall(int top,int side,int material,float[] light,boolean realistic,
                      float ax,float az,float bx,float bz,float low,float high){
        float[] l=light;
        int upper=tint(side,l[0],l[1],l[2]);
        float span=high-low;
        // Oclusion de contacto solo en los ultimos ~2 bloques del muro.
        float aoFactor=span<=2?BASE_AO+(1-BASE_AO)*(1-span/2f)*.35f:BASE_AO;
        int lower=tint(side,l[0]*aoFactor,l[1]*aoFactor,l[2]*aoFactor);
        if(material==GRASS&&realistic&&span>0.4f){
            float strip=Math.min(0.22f,span*0.5f);
            int green=tint(top,l[0]*.92f,l[1]*.92f,l[2]*.92f);
            quad(green,green,green,green,ax,high-strip,az,ax,high,az,bx,high,bz,bx,high-strip,bz);
            high-=strip;
        }
        quad(lower,upper,upper,lower,ax,low,az,ax,high,az,bx,high,bz,bx,low,bz);
    }

    /** Coordinates in the output are relative to the origin, minimizing GPU float jitter. */
    public static Mesh build(int minX,int minZ,int cellsX,int cellsZ,int step,long id,Sampler sampler) {
        return build(minX,minZ,cellsX,cellsZ,step,id,sampler,false);
    }

    public static Mesh build(int minX,int minZ,int cellsX,int cellsZ,int step,long id,Sampler sampler,boolean realistic) {
        if(step<1||cellsX<1||cellsZ<1||cellsX>256||cellsZ>256)
            throw new IllegalArgumentException("Invalid 3D map mesh dimensions");
        Surface[][] grid=new Surface[cellsX][cellsZ];
        int[] heights=new int[cellsX*cellsZ];
        Arrays.fill(heights,Integer.MIN_VALUE);
        for(int x=0;x<cellsX;x++)for(int z=0;z<cellsZ;z++){
            Surface s=sampler.sample(minX+x*step,minZ+z*step,step);
            grid[x][z]=s==null?Surface.EMPTY:s;
            if(grid[x][z].valid())heights[x*cellsZ+z]=grid[x][z].height();
        }
        Atlas3DMeshBuilder out=new Atlas3DMeshBuilder();
        for(int x=0;x<cellsX;x++)for(int z=0;z<cellsZ;z++){
            Surface s=grid[x][z];if(!s.valid())continue;
            float a=x*step,b=(x+1)*step,c=z*step,d=(z+1)*step;
            boolean water=s.material()==WATER;
            boolean canopy=realistic&&s.material()==LEAVES;
            float top=s.height()+(water&&realistic?-.14f:.02f);
            int color=s.argb()|0xFF000000;
            int topColor=realistic?color:shadow(color,daylight(grid,x,z,s.height(),step));
            out.quad(topColor,a,top,c,a,top,d,b,top,d,b,top,c);
            // El agua no tiene paredes: la orilla de tierra ya baja hasta ella.
            if(water&&realistic)continue;

            int north=neighboringHeight(grid,x,z-1,s.height());
            int south=neighboringHeight(grid,x,z+1,s.height());
            int west=neighboringHeight(grid,x-1,z,s.height());
            int east=neighboringHeight(grid,x+1,z,s.height());
            // Copas: volumen de follaje acotado y suelo debajo (no troncos cuadrados).
            int depth=canopy?Math.max(2,Math.min(4,s.height()-(s.ground()==Integer.MIN_VALUE?s.height()-4:s.ground())-1)):24;
            if(canopy&&s.ground()!=Integer.MIN_VALUE&&s.ground()<s.height()-depth){
                float g=s.ground()+.02f;
                out.quad(s.groundArgb()|0xFF000000,a,g,c,a,g,d,b,g,d,b,g,c);
            }
            int side=realistic&&s.material()==GRASS?DIRT_SIDE
                    :realistic&&canopy?shadow(color,.92f):color;
            if(!realistic){
                // Iluminacion historica de los motores no realistas.
                if(north<s.height()){float low=Math.max(north,s.height()-24);
                    out.quad(shadow(color,.66f),a,low,c,a,top,c,b,top,c,b,low,c);}
                if(south<s.height()){float low=Math.max(south,s.height()-24);
                    out.quad(shadow(color,.82f),a,low,d,b,low,d,b,top,d,a,top,d);}
                if(west<s.height()){float low=Math.max(west,s.height()-24);
                    out.quad(shadow(color,.73f),a,low,c,a,low,d,a,top,d,a,top,c);}
                if(east<s.height()){float low=Math.max(east,s.height()-24);
                    out.quad(shadow(color,.90f),b,low,c,b,top,c,b,top,d,b,low,d);}
                continue;
            }
            if(north<s.height())out.wall(color,side,s.material(),LIT,true,a,c,b,c,Math.max(north,s.height()-depth),top);
            if(west<s.height())out.wall(color,side,s.material(),LIT,true,a,d,a,c,Math.max(west,s.height()-depth),top);
            if(south<s.height())out.wall(color,side,s.material(),SHADE,true,b,d,a,d,Math.max(south,s.height()-depth),top);
            if(east<s.height())out.wall(color,side,s.material(),SHADE,true,b,c,b,d,Math.max(east,s.height()-depth),top);
        }
        byte[] bytes=new byte[out.data.position()];
        out.data.flip();out.data.get(bytes);
        return new Mesh(bytes,bytes.length/VERTEX_BYTES,minX,minZ,id,
                step,cellsX,cellsZ,heights);
    }

    private static int material(long entry){
        if(entry==0)return 0;
        if(AtlasMinimapFineStore.water(entry))return WATER;
        int m=(int)((entry>>>56)&255);
        if(m!=0)return m;
        int c=(int)entry,r=(c>>>16)&255,g=(c>>>8)&255,b=c&255;
        if(b>120&&b>r*2.2&&b>g*1.9)return WATER; // cartografia gruesa
        if(g>90&&r<30&&b<30)return LEAVES;
        return g>r*1.17&&g>b*1.12?GRASS:AtlasTerrainEngine.OTHER;
    }

    /** Snapshot only previously explored terrain; never queries missing chunks. */
    public static Mesh capture(double centerX,double centerZ,int pixelWidth,int pixelHeight,
                               double blocksPerCell,double pitch,double yaw,long id) {
        double blocksPerPixel=blocksPerCell/2.0;
        double viewWidth=pixelWidth*blocksPerPixel;
        double viewDepth=pixelHeight*blocksPerPixel/Math.max(.55,Math.sin(pitch));
        double c=Math.abs(Math.cos(yaw)),s=Math.abs(Math.sin(yaw));
        double worldWidth=Math.max(32,c*viewWidth+s*viewDepth)+32;
        double worldHeight=Math.max(32,s*viewWidth+c*viewDepth)+32;
        int step=1;
        while(worldWidth/step>180||worldHeight/step>150
                ||worldWidth*worldHeight/(step*step)>23000){step*=2;if(step>=128)break;}
        int cellsX=Math.max(1,Math.min(200,(int)Math.ceil(worldWidth/step)+4));
        int cellsZ=Math.max(1,Math.min(160,(int)Math.ceil(worldHeight/step)+4));
        // Origen alineado a la rejilla del paso: al desplazar la camara las
        // celdas no "tiemblan" y el motor reutiliza la luz ya calculada.
        int originX=Math.floorDiv((int)Math.floor(centerX-(cellsX*step)/2.0),step)*step;
        int originZ=Math.floorDiv((int)Math.floor(centerZ-(cellsZ*step)/2.0),step)*step;
        boolean realistic=AtlasMinimapConfig.terrainWorldMap==AtlasTerrainEngine.REALISTIC;
        return build(originX,originZ,cellsX,cellsZ,step,id,(x,z,size)->{
            long entry=AtlasMinimapFineStore.data(x+size/2,z+size/2);
            int h=AtlasMinimapFineStore.height(entry);
            if(entry==0||h==Integer.MIN_VALUE)return Surface.EMPTY;
            double sx=x+size*.5,sz=z+size*.5;
            int color=realistic
                    ?AtlasRealisticTerrain.sample(sx,sz,Math.max(1.0,size),true)
                    :AtlasAerialTerrain.sample(sx,sz,Math.max(.5,size),false);
            if(color==0)color=(int)entry;
            int material=material(entry);
            int ground=Integer.MIN_VALUE,groundColor=0;
            if(realistic&&material==LEAVES){
                // Suelo bajo la copa: la superficie vecina mas baja que no sea follaje.
                int best=Integer.MAX_VALUE,bx=0,bz=0;
                for(int r=1;r<=4;r++){
                    int dist=r*Math.max(1,size);
                    int[][] probes={{dist,0},{-dist,0},{0,dist},{0,-dist}};
                    for(int[] p:probes){
                        long n=AtlasMinimapFineStore.data((int)Math.floor(sx)+p[0],(int)Math.floor(sz)+p[1]);
                        int nh=AtlasMinimapFineStore.height(n);
                        if(n==0||nh==Integer.MIN_VALUE||material(n)==LEAVES)continue;
                        if(nh<best){best=nh;bx=p[0];bz=p[1];}
                    }
                    if(best!=Integer.MAX_VALUE)break;
                }
                if(best!=Integer.MAX_VALUE&&best<h-1){
                    ground=Math.max(best,h-12);
                    int g=AtlasRealisticTerrain.sample(sx+bx,sz+bz,Math.max(1.0,size),true);
                    if(g==0)g=0xFF4A6A2E;
                    groundColor=tint(g,.48f,.52f,.60f); // a la sombra de la copa
                }else{
                    ground=h-5;
                    groundColor=0xFF2C3D22;
                }
            }
            return new Surface(h,color|0xFF000000,material,ground,groundColor);
        },realistic);
    }
}
