package com.radig.atlasluminanexus.client;

import com.radig.atlasluminanexus.core.Waypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.*;
import java.util.*;

/**
 * Client-only temporary death waypoints. The metadata is kept next to the
 * waypoint file, so worlds/servers never share death history or expiration.
 * All methods run on the Minecraft client thread.
 */
public final class AtlasDeathPointClient {
    public static final String CATEGORY="Muertes";
    private static final int COLOR=0xFFFF626B;
    private static final long MINUTE_MILLIS=60_000L;
    private static final Map<UUID,Long> CREATED=new LinkedHashMap<>();
    private static Path metadataFile;
    private static boolean wasDead;
    private static int deathNumber,ticks;

    private AtlasDeathPointClient() {}

    private static void sync(Minecraft mc){
        Path wp=AtlasWaypointClient.storageFile(mc);
        Path next=wp==null?null:wp.resolveSibling(wp.getFileName()+".deaths.properties");
        if(Objects.equals(next,metadataFile))return;
        metadataFile=next;CREATED.clear();wasDead=false;deathNumber=ticks=0;
        if(next==null||!Files.isRegularFile(next))return;
        Properties p=new Properties();
        try(InputStream in=Files.newInputStream(next)){p.load(in);}
        catch(Exception ex){System.err.println("[ALN] Death markers read: "+ex);return;}
        try{deathNumber=Math.max(0,Integer.parseInt(p.getProperty("counter","0")));}
        catch(NumberFormatException ignored){}
        for(String key:p.stringPropertyNames()){
            if(!key.startsWith("point.")||CREATED.size()>=1000)continue;
            try{
                UUID id=UUID.fromString(key.substring(6));
                long when=Long.parseLong(p.getProperty(key));
                if(when>0)CREATED.put(id,when);
            }catch(IllegalArgumentException ignored){}
        }
    }

    private static void save() throws Exception {
        if(metadataFile==null)return;
        Properties p=new Properties();p.setProperty("counter",Integer.toString(deathNumber));
        for(var record:CREATED.entrySet())p.setProperty("point."+record.getKey(),""+record.getValue());
        Files.createDirectories(metadataFile.getParent());
        Path temp=Files.createTempFile(metadataFile.getParent(),"aln_deaths_",".tmp");
        try{
            try(OutputStream out=Files.newOutputStream(temp)){
                p.store(out,"ALN temporary death waypoints — UNIX milliseconds");
            }
            try{Files.move(temp,metadataFile,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){
                Files.move(temp,metadataFile,StandardCopyOption.REPLACE_EXISTING);
            }
        }finally{Files.deleteIfExists(temp);}
    }
    private static void saveQuietly(){
        try{save();}catch(Exception ex){System.err.println("[ALN] Death markers write: "+ex);}
    }

    public static boolean isDeath(Minecraft mc,UUID id){sync(mc);return CREATED.containsKey(id);}
    public static int count(Minecraft mc){sync(mc);return CREATED.size();}
    public static String durationLabel(){
        AtlasMinimapConfig.load();
        return switch(AtlasMinimapConfig.deathPointMinutes){
            case 30 -> "30 minutos";
            case 60 -> "1 hora";
            case 360 -> "6 horas";
            case -1 -> "Sin caducidad";
            default -> "24 horas";
        };
    }

    private static void record(Minecraft mc){
        long now=System.currentTimeMillis();
        int candidate=deathNumber+1;
        Waypoint waypoint=new Waypoint(UUID.randomUUID(),"Muerte #"+candidate,
                mc.level.dimension().toString(),mc.player.getX(),mc.player.getY(),mc.player.getZ(),
                COLOR,CATEGORY,true,false);
        try{
            AtlasWaypointClient.upsert(mc,waypoint);
            deathNumber=candidate;CREATED.put(waypoint.id(),now);
            saveQuietly();
            mc.player.sendSystemMessage(Component.literal("[ALN] 💀 Muerte registrada: "
                    +(int)Math.floor(waypoint.x())+", "+(int)Math.floor(waypoint.y())+", "
                    +(int)Math.floor(waypoint.z())));
            prune(mc);
        }catch(Exception ex){System.err.println("[ALN] Death waypoint: "+ex);}
    }

    /** Called at the end of every client tick in Fabric and Forge. */
    public static void tick(Minecraft mc){
        sync(mc);
        if(mc.player==null||mc.level==null||metadataFile==null){wasDead=false;return;}
        AtlasMinimapConfig.load();
        boolean dead=mc.player.isDeadOrDying();
        if(dead&&!wasDead&&AtlasMinimapConfig.deathPointsEnabled)record(mc);
        wasDead=dead;
        if(++ticks>=40){ticks=0;prune(mc);}
    }

    private static void prune(Minecraft mc){
        if(CREATED.isEmpty())return;
        long now=System.currentTimeMillis();
        long ttl=AtlasMinimapConfig.deathPointMinutes<0?-1:
                AtlasMinimapConfig.deathPointMinutes*MINUTE_MILLIS;
        Map<UUID,Waypoint> current=new HashMap<>();
        for(Waypoint w:AtlasWaypointClient.all(mc))current.put(w.id(),w);
        boolean changed=false;
        for(var it=CREATED.entrySet().iterator();it.hasNext();){
            var entry=it.next();Waypoint w=current.get(entry.getKey());
            if(w==null||!CATEGORY.equals(w.category())){
                // Deleted or edited into a normal, permanent waypoint.
                it.remove();changed=true;continue;
            }
            if(ttl>=0 && now-entry.getValue()>=ttl){
                try{
                    AtlasWaypointClient.delete(mc,entry.getKey());
                    it.remove();changed=true;
                }catch(Exception ex){System.err.println("[ALN] Death marker expiration: "+ex);}
            }
        }
        int max=Math.max(1,Math.min(10,AtlasMinimapConfig.deathPointLimit));
        while(CREATED.size()>max){
            UUID oldest=CREATED.entrySet().stream().min(Map.Entry.comparingByValue())
                    .orElseThrow().getKey();
            try{AtlasWaypointClient.delete(mc,oldest);CREATED.remove(oldest);changed=true;}
            catch(Exception ex){System.err.println("[ALN] Death marker limit: "+ex);break;}
        }
        if(changed)saveQuietly();
    }

    /** Convert a temporary death marker to a regular waypoint exempt from cleanup. */
    public static void keep(Minecraft mc,UUID id) throws Exception {
        sync(mc);
        if(!CREATED.containsKey(id))return;
        for(Waypoint w:AtlasWaypointClient.all(mc))if(w.id().equals(id)){
            AtlasWaypointClient.upsert(mc,new Waypoint(w.id(),w.name(),w.dimension(),
                    w.x(),w.y(),w.z(),w.argb(),"General",w.visible(),false));
            CREATED.remove(id);saveQuietly();return;
        }
        CREATED.remove(id);saveQuietly();
    }

    /** Tiny, crisp red-and-bone skull with its own contrast background. */
    public static void drawSkull(GuiGraphicsExtractor g,int cx,int cy,int requestedSize){
        int cell=Math.max(1,(Math.max(7,requestedSize)+6)/7);
        int side=7*cell,x=cx-side/2,y=cy-side/2;
        g.fill(x-1,y-1,x+side+1,y+side+1,0xD03D1018);
        String[] shape={".XXXXX.","XWWWWWX","XWKWKWX",
                "XWWWWWX",".XWKWX.","..XWX..","..XXX.."};
        for(int row=0;row<shape.length;row++)for(int col=0;col<7;col++){
            char c=shape[row].charAt(col);
            if(c=='.')continue;
            int color=c=='W'?0xFFF5E9D3:0xFF241922;
            g.fill(x+col*cell,y+row*cell,x+(col+1)*cell,y+(row+1)*cell,color);
        }
    }
}
