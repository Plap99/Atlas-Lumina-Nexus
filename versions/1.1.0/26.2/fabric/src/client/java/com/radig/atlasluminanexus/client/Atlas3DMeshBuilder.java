package com.radig.atlasluminanexus.client;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * Builds actual three-dimensional top and exposed-wall triangles from the map's
 * recorded height samples. The renderer, rather than this class, handles the
 * orthographic camera and GPU depth buffer. No chunks are generated or loaded.
 */
public final class Atlas3DMeshBuilder {
    private Atlas3DMeshBuilder() {}

    public record Surface(int height, int argb) {
        public static final Surface EMPTY = new Surface(Integer.MIN_VALUE, 0);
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

    private void triangle(int c, float x0,float y0,float z0,
                          float x1,float y1,float z1,float x2,float y2,float z2) {
        vertex(x0,y0,z0,c);vertex(x1,y1,z1,c);vertex(x2,y2,z2,c);
    }

    private void quad(int c, float x0,float y0,float z0,float x1,float y1,float z1,
                      float x2,float y2,float z2,float x3,float y3,float z3) {
        triangle(c,x0,y0,z0,x1,y1,z1,x2,y2,z2);
        triangle(c,x0,y0,z0,x2,y2,z2,x3,y3,z3);
    }

    private static int shadow(int color, float strength) {
        int r=(int)(((color>>>16)&255)*strength);
        int g=(int)(((color>>>8)&255)*strength);
        int b=(int)((color&255)*strength);
        return 0xFF000000 | (r<<16) | (g<<8) | b;
    }

    private static int neighboringHeight(Surface[][] grid,int gx,int gz,int fallback) {
        if(gx<0||gz<0||gx>=grid.length||gz>=grid[gx].length)return fallback;
        Surface other=grid[gx][gz];return other.valid()?other.height():fallback;
    }

    /**
     * Cheap directional shadow casting from previously surveyed heights.
     * Light travels from northwest: taller roofs/trees/cliffs shade cells
     * southeast of them. Unknown terrain never contributes fake shadows.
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
        // Subtle ambient occlusion beside immediately taller surfaces.
        int tall=0;
        if(neighboringHeight(grid,gx-1,gz,height)>height+1)tall++;
        if(neighboringHeight(grid,gx+1,gz,height)>height+1)tall++;
        if(neighboringHeight(grid,gx,gz-1,height)>height+1)tall++;
        if(neighboringHeight(grid,gx,gz+1,height)>height+1)tall++;
        return Math.max(.52f,factor-tall*.035f);
    }

    /** Coordinates in the output are relative to the origin, minimizing GPU float jitter. */
    public static Mesh build(int minX,int minZ,int cellsX,int cellsZ,int step,long id,Sampler sampler) {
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
            float top=s.height()+.02f;
            int color=s.argb()|0xFF000000;
            // Projected block shadows and soft ambient occlusion, baked once
            // into the mesh rather than expensive dynamic per-pixel ray tracing.
            int topColor=shadow(color,daylight(grid,x,z,s.height(),step));
            out.quad(topColor,a,top,c,a,top,d,b,top,d,b,top,c);

            int north=neighboringHeight(grid,x,z-1,s.height());
            int south=neighboringHeight(grid,x,z+1,s.height());
            int west=neighboringHeight(grid,x-1,z,s.height());
            int east=neighboringHeight(grid,x+1,z,s.height());
            // Exposed vertical block faces supply real relief. Tall cliffs are
            // bounded to avoid drawing columns all the way to the void.
            if(north<s.height()){
                float low=Math.max(north,s.height()-24);
                out.quad(shadow(color,.66f),a,low,c,a,top,c,b,top,c,b,low,c);
            }
            if(south<s.height()){
                float low=Math.max(south,s.height()-24);
                out.quad(shadow(color,.82f),a,low,d,b,low,d,b,top,d,a,top,d);
            }
            if(west<s.height()){
                float low=Math.max(west,s.height()-24);
                out.quad(shadow(color,.73f),a,low,c,a,low,d,a,top,d,a,top,c);
            }
            if(east<s.height()){
                float low=Math.max(east,s.height()-24);
                out.quad(shadow(color,.90f),b,low,c,b,top,c,b,top,d,b,low,d);
            }
        }
        byte[] bytes=new byte[out.data.position()];
        out.data.flip();out.data.get(bytes);
        return new Mesh(bytes,bytes.length/VERTEX_BYTES,minX,minZ,id,
                step,cellsX,cellsZ,heights);
    }

    /** Snapshot only previously explored terrain; never queries missing chunks. */
    public static Mesh capture(double centerX,double centerZ,int pixelWidth,int pixelHeight,
                               double blocksPerCell,double pitch,double yaw,long id) {
        double blocksPerPixel=blocksPerCell/2.0;
        double viewWidth=pixelWidth*blocksPerPixel;
        double viewDepth=pixelHeight*blocksPerPixel/Math.max(.55,Math.sin(pitch));
        double c=Math.abs(Math.cos(yaw)),s=Math.abs(Math.sin(yaw));
        // Rotate the viewport bounds back into world space, so that map
        // corners cannot disappear when turning the independent camera.
        // Sixteen extra blocks per edge keep quick panning inside the mesh
        // while the next extraction waits for the 12-block refresh threshold.
        double worldWidth=Math.max(32,c*viewWidth+s*viewDepth)+32;
        double worldHeight=Math.max(32,s*viewWidth+c*viewDepth)+32;
        int step=1;
        while(worldWidth/step>180||worldHeight/step>150
                ||worldWidth*worldHeight/(step*step)>23000){step*=2;if(step>=128)break;}
        int cellsX=Math.max(1,Math.min(200,(int)Math.ceil(worldWidth/step)+4));
        int cellsZ=Math.max(1,Math.min(160,(int)Math.ceil(worldHeight/step)+4));
        int originX=(int)Math.floor(centerX-(cellsX*step)/2.0);
        int originZ=(int)Math.floor(centerZ-(cellsZ*step)/2.0);
        return build(originX,originZ,cellsX,cellsZ,step,id,(x,z,size)->{
            long entry=AtlasMinimapFineStore.data(x+size/2,z+size/2);
            int h=AtlasMinimapFineStore.height(entry);
            if(entry==0||h==Integer.MIN_VALUE)return Surface.EMPTY;
            int color=AtlasAerialTerrain.sample(x+size*.5,z+size*.5,
                    Math.max(.5,size),false);
            if(color==0)color=(int)entry;
            return new Surface(h,color|0xFF000000);
        });
    }
}
