package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.core.registries.BuiltInRegistries;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/**
 * Cartografía ALN de alta definición: una muestra por bloque del terreno recibido.
 * Nunca genera chunks. Los datos 6A/6B permanecen intactos y se usan como respaldo.
 * Escrituras atómicas por región de 64x64 con caché LRU acotada.
 */
public final class AtlasMinimapFineStore {
    private static final int MAGIC=0x414C4E33, VERSION=5;
    private static final int REGION=64, CELLS=REGION*REGION, MAX_CACHED=64;
    private static final int RADIUS=144, SAMPLES_PER_TICK=280;
    private static final int[] OX,OZ;
    private static final Map<Long,Tile> CACHE=new LinkedHashMap<>(80,0.75f,true);
    private static Path directory, legacyDirectory, olderDirectory;
    private static String worldKey="";
    private static int cursor,tickCount,nearCursor;
    // Cada franja vertical tiene regiones propias; nunca se sobrescribe el mapa superficial.
    private static final int SLICE_HEIGHT=8, BELOW_PLAYER=28;
    private static boolean layered;
    private static int layerBand=Integer.MIN_VALUE;
    private static long revision;
    private static final class Tile {
        final int x,z;
        final int[] colors=new int[CELLS];
        final short[] heights=new short[CELLS];
        final byte[] water=new byte[CELLS];
        final byte[] material=new byte[CELLS];
        final int[] seabed=new int[CELLS];
        final short[] textureIndex=new short[CELLS];
        // V5: tinte biome real, separado del MapColor cartográfico original.
        final int[] biomeTint=new int[CELLS];
        // V4: una marca por columna. La cartografia antigua sigue disponible
        // y se actualiza poco a poco al volver a explorar la zona.
        final byte[] sampled=new byte[CELLS];
        final List<String> palette=new ArrayList<>();
        final Map<String,Integer> ids=new HashMap<>();
        boolean dirty;
        int textureId(String name){
            if(name==null||name.isEmpty())return 0;
            Integer prior=ids.get(name);if(prior!=null)return prior;
            if(palette.size()>=65534)return 0;
            int id=palette.size()+1;palette.add(name);ids.put(name,id);return id;
        }
        String texture(int i){
            int id=Short.toUnsignedInt(textureIndex[i]);
            return id==0||id>palette.size()?"":palette.get(id-1);
        }
        Tile(int x,int z){this.x=x;this.z=z;Arrays.fill(heights,Short.MIN_VALUE);}
    }
    static {
        List<int[]> points=new ArrayList<>();
        for(int z=-RADIUS;z<=RADIUS;z++)for(int x=-RADIUS;x<=RADIUS;x++)
            if(x*x+z*z<=RADIUS*RADIUS)points.add(new int[]{x,z});
        points.sort(Comparator.comparingInt(p->p[0]*p[0]+p[1]*p[1]));
        OX=new int[points.size()];OZ=new int[points.size()];
        for(int i=0;i<points.size();i++){OX[i]=points.get(i)[0];OZ[i]=points.get(i)[1];}
    }
    private AtlasMinimapFineStore() {}
    private static long key(int x,int z){return ((long)x<<32)|(z&0xffffffffL);}
    private static int offset(int x,int z){return Math.floorMod(z,REGION)*REGION+Math.floorMod(x,REGION);}
    private static Path file(int rx,int rz){return directory.resolve("r_"+rx+"_"+rz+".gz");}
    public static boolean isLayered(){return layered;}
    /** Identidad del nivel visible, para invalidar caches de la GUI sin mezclar alturas. */
    public static int activeLayer(){return layered?layerBand:Integer.MIN_VALUE;}
    public static long revision(){return revision;}

    private static boolean needsLayer(Minecraft mc){
        if(mc.level==null||mc.player==null)return false;
        String dim=mc.level.dimension().toString();
        if(!dim.contains("minecraft:overworld"))return true; // Nether, End y dimensiones de mods
        int x=mc.player.blockPosition().getX(),z=mc.player.blockPosition().getZ();
        // Ignora hojas: caminar bajo un árbol no debe activar el mapa de cuevas.
        int roof=mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z)-1;
        int playerY=mc.player.blockPosition().getY();
        if(roof<=playerY+2)return false;
        // Una casa tiene techo encima, pero no es una cueva. Comprobamos si
        // hay terreno exterior al mismo nivel a pocos bloques de distancia.
        // Solo consultamos chunks recibidos; el mapa nunca debe generarlos.
        if(roof-playerY<=14){
            int outside=0;
            for(int dz=-12;dz<=12;dz+=12)for(int dx=-12;dx<=12;dx+=12){
                if(dx==0&&dz==0)continue;
                int xx=x+dx,zz=z+dz;
                if(!mc.level.hasChunkAt(new BlockPos(xx,playerY,zz)))continue;
                int openHeight=mc.level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,xx,zz)-1;
                if(openHeight<=playerY+2&&++outside>=2)return false;
            }
        }
        return true;
    }
    public static void sync(Minecraft mc){
        Path base=mc.level==null?null:AtlasWaypointClient.storageFile(mc);
        String dim=mc.level==null?"":mc.level.dimension().toString().replaceAll("[^A-Za-z0-9]","_");
        boolean underground=needsLayer(mc);
        int band=underground?Math.floorDiv(mc.player.blockPosition().getY(),SLICE_HEIGHT):Integer.MIN_VALUE;
        String suffix=underground?"_y"+band:"_surface";
        String id=base==null?"":base.toAbsolutePath()+"_"+dim+suffix;
        if(id.equals(worldKey))return;
        flush();CACHE.clear();AtlasBlockTextures.clear();worldKey=id;cursor=tickCount=nearCursor=0;
        layered=underground;layerBand=band;
        revision=0;
        AtlasMinimapRasterCache.invalidate();
        AtlasRealisticTerrain.invalidate();
        // V5 tiene almacenamiento independiente: los mapas de Paso 33, 32 y
        // anteriores quedan intactos, listos para recuperar si se revierte.
        Path previous=base==null?null:base.resolveSibling(base.getFileName()+"_"+dim+".map.gz_fine_true");
        Path aerial=base==null?null:base.resolveSibling(base.getFileName()+"_"+dim+".map.gz_fine_aerial");
        Path cenital=base==null?null:base.resolveSibling(base.getFileName()+"_"+dim+".map.gz_fine_cenital");
        olderDirectory=previous==null?null:underground
                ?previous.resolveSibling(previous.getFileName()+"_layers").resolve("y_"+band)
                :previous;
        legacyDirectory=aerial==null?null:underground
                ?aerial.resolveSibling(aerial.getFileName()+"_layers").resolve("y_"+band)
                :aerial;
        directory=cenital==null?null:underground
                ?cenital.resolveSibling(cenital.getFileName()+"_layers").resolve("y_"+band)
                :cenital;
    }
    private static Tile open(int cx,int cz){
        if(directory==null)return null;
        int rx=Math.floorDiv(cx,REGION),rz=Math.floorDiv(cz,REGION);
        long k=key(rx,rz);
        Tile t=CACHE.get(k);if(t!=null)return t;
        t=new Tile(rx,rz);
        Path p=file(rx,rz);
        boolean oldFormat=!Files.isRegularFile(p);
        if(oldFormat&&legacyDirectory!=null){
            p=legacyDirectory.resolve("r_"+rx+"_"+rz+".gz");
        }
        if(!Files.isRegularFile(p)&&olderDirectory!=null){
            p=olderDirectory.resolve("r_"+rx+"_"+rz+".gz");
            if(!Files.isRegularFile(p)&&!layered){
                Path lumina=olderDirectory.resolveSibling(olderDirectory.getFileName().toString().replace("_fine_true","_fine_lumina"));
                p=lumina.resolve("r_"+rx+"_"+rz+".gz");
                if(!Files.isRegularFile(p)){
                    Path early=olderDirectory.resolveSibling(olderDirectory.getFileName().toString().replace("_fine_true","_fine"));
                    p=early.resolve("r_"+rx+"_"+rz+".gz");
                }
            }
        }
        if(Files.isRegularFile(p))try(DataInputStream in=new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(p))))){
            if(in.readInt()!=MAGIC)throw new IOException("ALN tile magic mismatch");
            int version=in.readInt();
            if((version<1||version>VERSION)||in.readInt()!=rx||in.readInt()!=rz)
                throw new IOException("ALN tile header mismatch");
            if(version>=3){
                int n=in.readUnsignedShort();
                for(int j=0;j<n;j++){
                    String tex=in.readUTF();t.palette.add(tex);t.ids.put(tex,j+1);
                }
            }
            for(int i=0;i<CELLS;i++){
                t.colors[i]=in.readInt();t.heights[i]=in.readShort();t.water[i]=in.readByte();
                if(version>=2){t.material[i]=in.readByte();t.seabed[i]=in.readInt();}
                if(version>=3)t.textureIndex[i]=in.readShort();
                if(version>=4)t.sampled[i]=in.readByte();
                if(version>=5)t.biomeTint[i]=in.readInt();
            }
            // Datos de otra versión visual: mostrar su terreno mientras se
            // visita la zona, pero recapturarlo en formato V5 al acercarnos.
            if(oldFormat||version<5)Arrays.fill(t.sampled,(byte)0);
        }catch(IOException ex){System.err.println("[ALN] Fine minimap read: "+ex);}
        CACHE.put(k,t);
        if(CACHE.size()>MAX_CACHED){
            Iterator<Tile> it=CACHE.values().iterator();
            if(it.hasNext()&&save(it.next()))it.remove();
        }
        return t;
    }
    private static boolean save(Tile t){
        if(!t.dirty)return true;
        if(directory==null)return false;
        try{
            Files.createDirectories(directory);
            Path tmp=Files.createTempFile(directory,"aln_map_",".tmp");
            try{
                try(DataOutputStream out=new DataOutputStream(new BufferedOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp))))){
                    out.writeInt(MAGIC);out.writeInt(VERSION);out.writeInt(t.x);out.writeInt(t.z);
                    out.writeShort(t.palette.size());for(String value:t.palette)out.writeUTF(value);
                    for(int i=0;i<CELLS;i++){
                        out.writeInt(t.colors[i]);out.writeShort(t.heights[i]);out.writeByte(t.water[i]);
                        out.writeByte(t.material[i]);out.writeInt(t.seabed[i]);out.writeShort(t.textureIndex[i]);
                        out.writeByte(t.sampled[i]);out.writeInt(t.biomeTint[i]);
                    }
                }
                try{Files.move(tmp,file(t.x,t.z),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);}
                catch(AtomicMoveNotSupportedException e){Files.move(tmp,file(t.x,t.z),StandardCopyOption.REPLACE_EXISTING);}
                t.dirty=false;
            }finally{Files.deleteIfExists(tmp);}
            return true;
        }catch(IOException e){System.err.println("[ALN] Fine minimap save: "+e);return false;}
    }
    public static void flush(){for(Tile t:CACHE.values())save(t);}
    /** Read-only packed ARGB(0..31), height(32..47), water(48). Zero is missing. */
    public static long data(int x,int z){
        Tile t=CACHE.get(key(Math.floorDiv(x,REGION),Math.floorDiv(z,REGION)));
        if(t!=null){int i=offset(x,z);if(t.colors[i]!=0)
            return (t.colors[i]&0xffffffffL)|((long)t.heights[i]&65535L)<<32|((long)t.water[i]&255L)<<48|((long)t.material[i]&255L)<<56;}
        // En una cueva jamás mostrar la cartografía antigua de superficie como respaldo.
        if(layered)return 0;
        long coarse=AtlasMinimapStore.data(Math.floorDiv(x,2),Math.floorDiv(z,2));
        return coarse==0?0:(coarse&0x0000ffffffffffffL);
    }
    /** Top block texture recorded by ALN 6O; empty on legacy regions. No disk I/O. */
    public static String texture(int x,int z){
        Tile t=CACHE.get(key(Math.floorDiv(x,REGION),Math.floorDiv(z,REGION)));
        return t==null?"":t.texture(offset(x,z));
    }
    /** Tinte de hierba, hojas o agua del bioma de la columna; cero = sin tinte. */
    public static int tint(int x,int z){
        Tile t=CACHE.get(key(Math.floorDiv(x,REGION),Math.floorDiv(z,REGION)));
        if(t==null)return 0;
        int i=offset(x,z);
        if(t.biomeTint[i]!=0)return t.biomeTint[i];
        // Regiones viejas sin tinte explícito: aproximación temporal hasta
        // recapturar, sin dejar manchas grises en los lugares ya visitados.
        if(t.sampled[i]==0&&(t.material[i]==AtlasTerrainEngine.GRASS||t.material[i]==AtlasTerrainEngine.LEAVES))return t.colors[i];
        return 0;
    }
    public static int color(long p){return (int)p;}
    public static int height(long p){int h=(short)(p>>>32);return p==0||h==Short.MIN_VALUE?Integer.MIN_VALUE:h;}
    public static boolean water(long p){return ((p>>>48)&255)!=0;}
    public static int waterDepth(long p){return (int)((p>>>48)&255);}
    /** Shallow-water seafloor tint; zero for unrecorded or old regions. */
    public static int seabedColor(int x,int z){
        Tile t=CACHE.get(key(Math.floorDiv(x,REGION),Math.floorDiv(z,REGION)));
        return t==null?0:t.seabed[offset(x,z)];
    }
    /** Elementos de decoracion que sobresalen pero no forman la superficie.
     * No se ocultan en el mundo, solo se ignoran al capturar el mapa.
     */
    private static boolean decoration(String id){
        int colon=id.indexOf(':');
        String name=colon<0?id:id.substring(colon+1);
        return switch(name){
            case "short_grass","tall_grass","fern","large_fern","dead_bush",
                    "seagrass","tall_seagrass","kelp","kelp_plant","lily_pad",
                    "vine","glow_lichen","hanging_roots","cave_vines",
                    "cave_vines_plant","torch","wall_torch","soul_torch",
                    "redstone_torch","redstone_wall_torch","lantern","soul_lantern",
                    "fire","soul_fire","cobweb","small_dripleaf","big_dripleaf",
                    "big_dripleaf_stem","dandelion","poppy","blue_orchid",
                    "allium","azure_bluet","oxeye_daisy","cornflower","lily_of_the_valley",
                    "sunflower","lilac","rose_bush","peony","pink_petals","wildflowers",
                    "open_eyeblossom","closed_eyeblossom","brown_mushroom","red_mushroom" -> true;
            default -> name.endsWith("_sapling")||name.endsWith("_tulip")
                    ||name.endsWith("_torch")||name.endsWith("_sign")
                    ||name.endsWith("_wall_sign")||name.endsWith("_button")
                    ||name.endsWith("_pressure_plate")||name.endsWith("_banner");
        };
    }
    private static void record(Minecraft mc,int x,int z,boolean refresh){
        if(!mc.level.hasChunk(Math.floorDiv(x,16),Math.floorDiv(z,16)))return;
        Tile t=open(x,z);if(t==null)return;
        int idx=offset(x,z);if(!refresh&&t.sampled[idx]!=0&&t.colors[idx]!=0&&t.material[idx]!=0&&
           (t.textureIndex[idx]!=0 || Byte.toUnsignedInt(t.material[idx])==AtlasTerrainEngine.WATER))return;
        int y;
        if(layered){
            // Buscamos la primera superficie BAJO la altura actual del jugador.
            // Así el techo del Nether y de las cuevas queda fuera de la imagen.
            int top=Math.min(mc.level.getMaxY()-1,mc.player.blockPosition().getY()+1);
            int bottom=Math.max(mc.level.getMinY(),top-BELOW_PLAYER);
            y=bottom-1;
            BlockPos.MutableBlockPos probe=new BlockPos.MutableBlockPos();
            for(int scan=top;scan>=bottom;scan--){
                probe.set(x,scan,z);
                BlockState candidate=mc.level.getBlockState(probe);
                if(candidate.isAir())continue;
                String id=BuiltInRegistries.BLOCK.getKey(candidate.getBlock()).toString();
                if(!decoration(id)){y=scan;break;}
            }
        }else{
            y=mc.level.getHeight(Heightmap.Types.WORLD_SURFACE,x,z)-1;
            // Evitar que pasto, flores, algas o antorchas se vean como puntos
            // de color aislados, especialmente sobre agua y alrededor de casas.
            int top=y;
            BlockPos.MutableBlockPos probe=new BlockPos.MutableBlockPos();
            for(int scan=top;scan>=Math.max(mc.level.getMinY(),top-12);scan--){
                probe.set(x,scan,z);
                BlockState candidate=mc.level.getBlockState(probe);
                if(candidate.isAir())continue;
                String id=BuiltInRegistries.BLOCK.getKey(candidate.getBlock()).toString();
                if(!decoration(id)){y=scan;break;}
            }
        }
        if(y<mc.level.getMinY())return;
        BlockPos p=new BlockPos(x,y,z);
        BlockState state=mc.level.getBlockState(p);
        int c=state.getMapColor(mc.level,p).calculateARGBColor(MapColor.Brightness.NORMAL);
        if((c&0xffffff)==0)c=0xFF57616A;
        c|=0xFF000000;
        short h=(short)Math.max(Short.MIN_VALUE+1,Math.min(Short.MAX_VALUE,y));
        byte water=0;
        int seabed=0;
        if(!state.getFluidState().isEmpty()&&!layered){
            int floor=mc.level.getHeight(Heightmap.Types.OCEAN_FLOOR,x,z)-1;
            water=(byte)Math.max(1,Math.min(24,y-floor));
            if(floor>=mc.level.getMinY()){
                BlockPos bottom=new BlockPos(x,floor,z);
                seabed=mc.level.getBlockState(bottom).getMapColor(mc.level,bottom)
                        .calculateARGBColor(MapColor.Brightness.NORMAL)|0xFF000000;
            }
        }
        if(layered&&!state.getFluidState().isEmpty())water=1;
        String blockId=BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        byte material=(byte)AtlasTerrainEngine.materialFromId(blockId,!state.getFluidState().isEmpty());
        String blockName=blockId.substring(blockId.indexOf(':')+1);
        int tint=0;
        if(material==AtlasTerrainEngine.WATER){
            tint=0xFF000000|mc.level.getBiome(p).value().getWaterColor();
        }else if(blockName.equals("grass_block")){
            tint=0xFF000000|mc.level.getBiome(p).value().getGrassColor(x,z);
        }else if(blockName.equals("spruce_leaves")){
            tint=0xFF619961;
        }else if(blockName.equals("birch_leaves")){
            tint=0xFF80A755;
        }else if(blockName.endsWith("_leaves")&&!blockName.contains("cherry")
                &&!blockName.contains("pale_oak")&&!blockName.contains("azalea")){
            tint=0xFF000000|mc.level.getBiome(p).value().getFoliageColor();
        }
        String textureKey=AtlasBlockTextures.textureFor(blockId);
        int textureId=t.textureId(textureKey);
        if(t.sampled[idx]==0||t.colors[idx]!=c||t.heights[idx]!=h||t.water[idx]!=water||t.material[idx]!=material||t.seabed[idx]!=seabed||Short.toUnsignedInt(t.textureIndex[idx])!=textureId||t.biomeTint[idx]!=tint){
            t.colors[idx]=c;t.heights[idx]=h;t.water[idx]=water;t.material[idx]=material;t.seabed[idx]=seabed;t.textureIndex[idx]=(short)textureId;t.biomeTint[idx]=tint;t.dirty=true;
            t.sampled[idx]=1;
            revision++;
        }
    }
    public static void tick(Minecraft mc){
        sync(mc);
        if(directory==null||mc.player==null||mc.level==null)return;
        if(!layered&&!AtlasMinimapConfig.highDetail
                &&AtlasMinimapConfig.terrainMinimap!=AtlasTerrainEngine.AERIAL
                &&AtlasMinimapConfig.terrainWorldMap!=AtlasTerrainEngine.AERIAL
                &&AtlasMinimapConfig.terrainMinimap!=AtlasTerrainEngine.REALISTIC
                &&AtlasMinimapConfig.terrainWorldMap!=AtlasTerrainEngine.REALISTIC)return;
        if(++tickCount%120==0)flush();
        int px=(int)Math.floor(mc.player.getX()),pz=(int)Math.floor(mc.player.getZ());
        for(int i=0;i<(layered?160:SAMPLES_PER_TICK);i++){
            int n=cursor++%OX.length;record(mc,px+OX[n],pz+OZ[n],false);
        }
        // Keep nearby builds, removed blocks, doors, etc. current without scanning the whole map.
        for(int i=0;i<28;i++){
            int n=nearCursor++%(17*17);
            record(mc,px+(n%17)-8,pz+(n/17)-8,true);
        }
    }
}
