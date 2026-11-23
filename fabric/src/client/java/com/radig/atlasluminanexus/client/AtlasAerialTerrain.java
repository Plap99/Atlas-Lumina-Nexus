package com.radig.atlasluminanexus.client;

/**
 * Motor cenital de ALN. Reconstruye las superficies exploradas usando
 * la textura real de la cara superior, el color exacto del bioma y sombras.
 * No necesita una segunda camara Minecraft ni vuelve a cargar chunks del servidor.
 * Las cuevas usan la franja Y que ya selecciona AtlasMinimapFineStore.
 */
public final class AtlasAerialTerrain {
    private AtlasAerialTerrain() {}

    private static int clip(int x){return Math.max(0,Math.min(255,x));}
    private static int limit(int x,int a,int b){return Math.max(a,Math.min(b,x));}
    private static int rgb(int r,int g,int b){return 0xFF000000|(clip(r)<<16)|(clip(g)<<8)|clip(b);}
    private static int height(long p){return AtlasMinimapFineStore.height(p);}
    private static int heightAt(int x,int z,int fallback){
        int h=height(AtlasMinimapFineStore.data(x,z));
        return h==Integer.MIN_VALUE?fallback:h;
    }
    private static int mat(long p){
        if(p==0)return 0;
        if(AtlasMinimapFineStore.water(p))return AtlasTerrainEngine.WATER;
        int m=(int)((p>>>56)&255);
        if(m!=0)return m;
        // Datos cartograficos de versiones antiguas, previos a los materiales.
        int c=(int)p,r=(c>>>16)&255,g=(c>>>8)&255,b=c&255;
        return g>r*1.17&&g>b*1.12?AtlasTerrainEngine.GRASS:
                r>g*1.35&&g>b*1.08?AtlasTerrainEngine.SOIL:AtlasTerrainEngine.OTHER;
    }
    private static boolean sameSurface(int a,int b){
        if(a==b)return true;
        return (a==AtlasTerrainEngine.GRASS||a==AtlasTerrainEngine.SOIL)
                &&(b==AtlasTerrainEngine.GRASS||b==AtlasTerrainEngine.SOIL);
    }

    /** Color físico aproximado de la cara superior. No agrega puntos aleatorios. */
    private static int surface(int x,int z,double wx,double wz,double bpp,long tile,int material){
        int base=(int)tile;
        if(material==AtlasTerrainEngine.WATER){
            int depth=AtlasMinimapFineStore.waterDepth(tile);
            int deep=limit(depth,1,20);
            int r=50-deep,g=138-deep*2,b=176-deep;
            int waterTint=AtlasMinimapFineStore.tint(x,z);
            if(waterTint!=0){
                r=(r*58+((waterTint>>>16)&255)*42)/100;
                g=(g*58+((waterTint>>>8)&255)*42)/100;
                b=(b*58+(waterTint&255)*42)/100;
            }
            int floor=AtlasMinimapFineStore.seabedColor(x,z);
            if(floor!=0&&deep<7){
                int mix=(7-deep)*7,keep=100-mix;
                r=(r*keep+((floor>>>16)&255)*mix)/100;
                g=(g*keep+((floor>>>8)&255)*mix)/100;
                b=(b*keep+(floor&255)*mix)/100;
            }
            return rgb(r,g,b);
        }
        String texture=AtlasMinimapFineStore.texture(x,z);
        int tint=AtlasMinimapFineStore.tint(x,z);
        int color=AtlasBlockTextures.aerialSample(texture,wx,wz,base,tint,material,bpp);
        if(color==0)color=base;
        int r=(color>>>16)&255,g=(color>>>8)&255,b=color&255;
        // Respetar el verde real del bioma: el filtro desaturado anterior
        // convertía hierba y follaje en un mosaico gris blanquecino.
        if(material==AtlasTerrainEngine.GRASS||material==AtlasTerrainEngine.LEAVES){
            int luma=(r*30+g*59+b*11)/100;
            int mix=material==AtlasTerrainEngine.GRASS?5:3;
            r=(r*(100-mix)+luma*mix)/100;
            g=(g*(100-mix)+luma*mix)/100;
            b=(b*(100-mix)+luma*mix)/100;
            if(material==AtlasTerrainEngine.LEAVES){r=r*94/100;g=g*96/100;b=b*94/100;}
        }
        return rgb(r,g,b);
    }

    /**
     * Luz 2.5D: los cambios de altura forman laderas y riscos continuos,
     * con sombra hacia el sureste. Las muestras no vistas nunca crean paredes.
     */
    private static int relief(int x,int z,int h,int material){
        if(h==Integer.MIN_VALUE)return 0;
        int w=heightAt(x-1,z,h),e=heightAt(x+1,z,h);
        int n=heightAt(x,z-1,h),s=heightAt(x,z+1,h);
        int farW=heightAt(x-4,z,h),farE=heightAt(x+4,z,h);
        int farN=heightAt(x,z-4,h),farS=heightAt(x,z+4,h);
        int slope=limit((e-w+s-n)*3,-31,31);
        int broad=limit((farE-farW+farS-farN)*2/3,-19,19);
        int shadow=0;
        for(int k=1;k<=7;k++){
            int nw=heightAt(x-k,z-k,h);
            shadow=Math.max(shadow,limit((nw-h-k)*5/(k+2),0,29));
        }
        int edge=0;
        if(material==AtlasTerrainEngine.LEAVES){
            boolean wLeaf=mat(AtlasMinimapFineStore.data(x-1,z))==material;
            boolean eLeaf=mat(AtlasMinimapFineStore.data(x+1,z))==material;
            boolean nLeaf=mat(AtlasMinimapFineStore.data(x,z-1))==material;
            boolean sLeaf=mat(AtlasMinimapFineStore.data(x,z+1))==material;
            // Dosel curvo: borde N/O iluminado, borde S/E sombreado.
            // El relieve de cada hoja no crea una malla de cuadritos.
            int northWest=(nLeaf?0:6)+(wLeaf?0:6);
            int southEast=(sLeaf?0:9)+(eLeaf?0:9);
            int sparse=0;
            for(int dz=-2;dz<=2;dz+=2)for(int dx=-2;dx<=2;dx+=2){
                if(mat(AtlasMinimapFineStore.data(x+dx,z+dz))!=material)sparse++;
            }
            return limit(9+northWest-southEast-sparse*2-shadow/3,-32,22);
        }
        if(material==AtlasTerrainEngine.GRASS)return limit(slope/2+broad/2-shadow,-38,32);
        if(material==AtlasTerrainEngine.SAND)return limit(3+slope/2+broad/3-shadow/2,-24,28);
        if(material==AtlasTerrainEngine.SNOW)return limit(6+slope/2+broad/2-shadow,-25,34);
        if(e<h-3||s<h-3)edge+=7; // muro, tejado o acantilado visto desde arriba
        return limit(slope+broad-shadow+edge,-44,43);
    }

    /** Mezcla únicamente minerales/suelo de alturas similares.
     * Pasto y copas conservan sus colores exactos del bioma, sin contaminarse
     * con los MapColor grisáceos de los mosaicos anteriores.
     */
    private static int clean(int x,int z,int center,int material,int h,double bpp){
        if(bpp<1.0||material==AtlasTerrainEngine.WATER
                ||material==AtlasTerrainEngine.GRASS||material==AtlasTerrainEngine.LEAVES)return center;
        int cr=(center>>>16)&255,cg=(center>>>8)&255,cb=center&255;
        int sumR=cr*4,sumG=cg*4,sumB=cb*4,weight=4;
        int[] ox={-1,1,0,0},oz={0,0,-1,1};
        for(int i=0;i<4;i++){
            int nx=x+ox[i],nz=z+oz[i];
            long t=AtlasMinimapFineStore.data(nx,nz);
            if(t==0||!sameSurface(material,mat(t)))continue;
            int nh=height(t);
            if(h!=Integer.MIN_VALUE&&nh!=Integer.MIN_VALUE&&Math.abs(nh-h)>2)continue;
            int c=(int)t;
            // El promedio usa el color de BIOMA, no una muestra aleatoria
            // de la textura del bloque vecino.
            sumR+=(c>>>16)&255;
            sumG+=(c>>>8)&255;
            sumB+=c&255;
            weight++;
        }
        if(weight==4)return center;
        int mean=rgb(sumR/weight,sumG/weight,sumB/weight);
        int amount=bpp>=1.8?16:8;
        int keep=100-amount;
        return rgb((cr*keep+((mean>>>16)&255)*amount)/100,
                (cg*keep+((mean>>>8)&255)*amount)/100,
                (cb*keep+(mean&255)*amount)/100);
    }

    /** Una columna visible de la escena cenital, sin acceso al renderer 3D. */
    public static int sample(double wx,double wz,double blocksPerPixel,boolean smooth){
        int x=(int)Math.floor(wx),z=(int)Math.floor(wz);
        long t=AtlasMinimapFineStore.data(x,z);
        if(t==0)return 0;
        int material=mat(t),h=height(t);
        int color=surface(x,z,wx,wz,blocksPerPixel,t,material);
        if(smooth)color=clean(x,z,color,material,h,blocksPerPixel);
        int shade=material==AtlasTerrainEngine.WATER?0:relief(x,z,h,material);
        // El agua recibe un ribete de costa uniforme y NO puntos blancos.
        if(material==AtlasTerrainEngine.WATER){
            int shore=0;
            if(mat(AtlasMinimapFineStore.data(x-1,z))!=AtlasTerrainEngine.WATER)shore++;
            if(mat(AtlasMinimapFineStore.data(x+1,z))!=AtlasTerrainEngine.WATER)shore++;
            if(mat(AtlasMinimapFineStore.data(x,z-1))!=AtlasTerrainEngine.WATER)shore++;
            if(mat(AtlasMinimapFineStore.data(x,z+1))!=AtlasTerrainEngine.WATER)shore++;
            shade+=Math.min(12,shore*3);
        }
        return rgb(((color>>>16)&255)+shade,((color>>>8)&255)+shade,(color&255)+shade);
    }
}
