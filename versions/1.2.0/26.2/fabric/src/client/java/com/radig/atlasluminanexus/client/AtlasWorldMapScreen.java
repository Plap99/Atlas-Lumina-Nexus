package com.radig.atlasluminanexus.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.radig.atlasluminanexus.core.Waypoint;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;

/** Mapa mundial de ALN con textura GPU y desplazamiento continuo. */
public final class AtlasWorldMapScreen extends Screen {
    private static final int GOLD=0xFFE8C782, MUTED=0xFFB6B8C2, BACK=0xF20B1424;
    private static final Identifier CREEPER_ON=Identifier.fromNamespaceAndPath("atlasluminanexus","textures/gui/minimap/entities/creeper.png");
    private static final Identifier CREEPER_OFF=Identifier.fromNamespaceAndPath("atlasluminanexus","textures/gui/minimap/entities/creeper_off.png");
    private static final int CELL=2;
    // 31 fine zoom levels, from 16 to 0.5 blocks per raster cell.
    private static final int MAX_ZOOM=30;
    private static double blocksAt(int n){return 16.0*Math.pow(1.0/32.0, n/(double)MAX_ZOOM);}
    private double centerX,centerZ;
    private boolean initialized,dragging,rotating;
    private int zoom=18;
    // La vista 3D es optativa: el mapa cenital 2D permanece intacto.
    private boolean threeD;
    private double cameraYaw=Math.PI/4, cameraPitch=Math.toRadians(58),cameraY=70;
    private double targetYaw=cameraYaw,targetPitch=cameraPitch;
    private Atlas3DMeshBuilder.Mesh threeDMesh;
    private long meshRevision=-1,meshBuiltAt,meshCounter;
    private double meshCenterX,meshCenterZ,meshBpp;
    private double meshYaw,meshPitch;
    private boolean legendOpen;
    private int legendPage;
    private int x,y,w,h;
    private Button entityButton,legendButton,cameraButton,recenterButton;
    private AtlasRangeSlider entitySlider;
    private int entityButtonX,legendButtonX,recenterButtonX;
    private final AtlasWorldMapTexture terrainTexture=new AtlasWorldMapTexture();

    public AtlasWorldMapScreen(){super(Component.literal("Atlas Lumina Nexus - Mapa"));}
    private double blockPerCell(){return blocksAt(zoom);}
    private void invalidate(){terrainTexture.invalidate();threeDMesh=null;}
    private void recenter(){
        Minecraft mc=Minecraft.getInstance();
        if(mc.player!=null){centerX=mc.player.getX();centerZ=mc.player.getZ();
            cameraY=mc.player.getY();initialized=true;invalidate();}
    }
    @Override protected void init(){
        AtlasMinimapConfig.load();
        if(!initialized){
            threeD=AtlasMinimapConfig.worldMap3D;
            if(threeD&&zoom<27)zoom=28;
        }
        // La vista cenital gana legibilidad cuando se ven superficies de
        // bloques, en vez de reducir decenas de metros a un solo pixel.
        if(!initialized&&(AtlasMinimapConfig.terrainWorldMap==AtlasTerrainEngine.AERIAL
                ||AtlasMinimapConfig.terrainWorldMap==AtlasTerrainEngine.REALISTIC))zoom=22;
        if(!initialized)recenter();
        x=12;y=37;w=Math.max(120,width-24);h=Math.max(80,height-53);
        int by=9,button=22,gap=6;
        // El reloj se integra en el mapa y el boton 2D/3D ya no ocupa la barra.
        int right=width-12;
        recenterButtonX=right-button;
        legendButtonX=recenterButtonX-gap-button;
        entityButtonX=legendButtonX-gap-button;
        int sliderX=entityButtonX-gap-133;
        // El selector de cámara queda alineado con el borde inferior derecho.
        cameraButton=addRenderableWidget(Button.builder(Component.literal(threeD?"2D":"3D"),b->toggleCamera())
                .bounds(x+w-8-35,y+h-8-button,35,button).build());
        cameraButton.setTooltip(Tooltip.create(Component.literal(threeD
                ?"Volver a 2D · Izquierdo: girar · Derecho: desplazar"
                :"Activar cámara 3D · Izquierdo: mover · En 3D: izquierdo gira, derecho desplaza")));
        entitySlider=addRenderableWidget(new AtlasRangeSlider(sliderX,by,133,button,
                "Entidades",3,10,1,AtlasMinimapConfig.entityIconSize," px",n->{
                    AtlasMinimapConfig.entityIconSize=n;AtlasMinimapConfig.save();
                }));
        entityButton=addRenderableWidget(Button.builder(Component.empty(),b->{
            AtlasMinimapConfig.worldMapEntities=!AtlasMinimapConfig.worldMapEntities;
            AtlasMinimapConfig.save();
            entityButton.setTooltip(Tooltip.create(Component.literal(
                    AtlasMinimapConfig.worldMapEntities?"Ocultar entidades":"Mostrar entidades")));
        }).bounds(entityButtonX,by,button,button).build());
        entityButton.setTooltip(Tooltip.create(Component.literal("Mostrar u ocultar entidades")));
        legendButton=addRenderableWidget(Button.builder(Component.literal("?"),b->{
            legendOpen=!legendOpen;
            legendPage=0;
        }).bounds(legendButtonX,by,button,button).build());
        legendButton.setTooltip(Tooltip.create(Component.literal("Catálogo de entidades")));
        recenterButton=addRenderableWidget(Button.builder(Component.literal("⌖"),b->recenter())
                .bounds(recenterButtonX,by,button,button).build());
        recenterButton.setTooltip(Tooltip.create(Component.literal("Centrar en jugador")));
    }

    private void toggleCamera(){
        threeD=!threeD;
        AtlasMinimapConfig.worldMap3D=threeD;
        AtlasMinimapConfig.save();
        cameraButton.setMessage(Component.literal(threeD?"2D":"3D"));
        cameraButton.setTooltip(Tooltip.create(Component.literal(threeD
                ?"Volver a 2D · Izquierdo: girar · Derecho: desplazar"
                :"Activar cámara 3D · Izquierdo: mover · En 3D: izquierdo gira, derecho desplaza")));
        if(threeD&&zoom<27)zoom=28;
        invalidate();
    }

    /** Cámara amortiguada: el mouse fija el destino, no salta de ángulo en ángulo. */
    private void smoothCamera(){
        if(!threeD)return;
        double yawStep=targetYaw-cameraYaw;
        double pitchStep=targetPitch-cameraPitch;
        if(Math.abs(yawStep)>.0001)cameraYaw+=yawStep*.28;
        else cameraYaw=targetYaw;
        if(Math.abs(pitchStep)>.0001)cameraPitch+=pitchStep*.28;
        else cameraPitch=targetPitch;
    }

    private void prepare3D(){
        long now=System.nanoTime();
        long revision=AtlasMinimapFineStore.revision();
        boolean shifted=Math.abs(centerX-meshCenterX)>12||Math.abs(centerZ-meshCenterZ)>12;
        boolean zoomChanged=blockPerCell()!=meshBpp;
        // Al girar, el render GPU sigue cada grado, pero renovamos la malla
        // solo cuando su cobertura deja de abarcar suficientemente la cámara.
        boolean rotated=Math.abs(cameraYaw-meshYaw)>.36||Math.abs(cameraPitch-meshPitch)>.18;
        boolean terrainUpdated=meshRevision!=revision&&now-meshBuiltAt>=4_000_000_000L;
        if(threeDMesh!=null&&!shifted&&!zoomChanged&&!rotated&&!terrainUpdated)return;
        if(threeDMesh!=null&&!shifted&&!zoomChanged&&rotated
                &&now-meshBuiltAt<180_000_000L)return;
        try{
            Atlas3DMeshBuilder.Mesh replacement=Atlas3DMeshBuilder.capture(
                    centerX,centerZ,w,h,blockPerCell(),cameraPitch,cameraYaw,++meshCounter);
            threeDMesh=replacement;meshRevision=revision;meshBuiltAt=now;
            meshCenterX=centerX;meshCenterZ=centerZ;meshBpp=blockPerCell();
            meshYaw=cameraYaw;meshPitch=cameraPitch;
        }catch(RuntimeException ex){
            // An experimental renderer must never take the waypoint UI down.
            System.err.println("[ALN] 3D map snapshot: "+ex);
            threeD=false;cameraButton.setMessage(Component.literal("3D"));
        }
    }

    /** Anchored zoom: the terrain beneath the mouse remains beneath the mouse. */
    private void changeZoom(int steps,double mx,double my){
        int next=Math.max(0,Math.min(MAX_ZOOM,zoom+steps));
        if(next==zoom)return;
        if(threeD){zoom=next;invalidate();return;}
        double bx=centerX+(mx-(x+w/2.0))*blockPerCell()/CELL;
        double bz=centerZ+(my-(y+h/2.0))*blockPerCell()/CELL;
        zoom=next;
        centerX=bx-(mx-(x+w/2.0))*blockPerCell()/CELL;
        centerZ=bz-(my-(y+h/2.0))*blockPerCell()/CELL;
        invalidate();
    }
    /** Se adapta al alto disponible; nunca deja filas fuera del marco. */
    private record LegendLayout(int left,int top,int width,int height,int rows,int cols){
        int perPage(){return rows*cols;}
    }
    private LegendLayout legendLayout(){
        int panelW=Math.min(308,Math.max(140,w-20));
        int availableH=Math.max(48,h-16);
        int rows=Math.max(1,Math.min(9,(availableH-48)/19));
        int panelH=Math.min(availableH,48+rows*19);
        int columns=panelW>=260?2:1;
        return new LegendLayout(x+w-panelW-8,y+8,panelW,panelH,rows,columns);
    }
    private boolean onLegend(double mx,double my){
        LegendLayout l=legendLayout();
        return legendOpen&&mx>=l.left()&&mx<l.left()+l.width()
                &&my>=l.top()&&my<l.top()+l.height();
    }
    private boolean onMap(double mx,double my){return mx>=x&&mx<x+w&&my>=y&&my<y+h;}
    /** Desplazar el mapa mueve el centro en direccion contraria al movimiento del mouse. */
    private void panPixels(double deltaX,double deltaY){
        if(threeD){
            double scale=blockPerCell()/CELL;
            double sinPitch=Math.max(.55,Math.sin(cameraPitch));
            double cos=Math.cos(cameraYaw),sin=Math.sin(cameraYaw);
            double depth=deltaY/sinPitch;
            centerX-=(cos*deltaX+sin*depth)*scale;
            centerZ-=(-sin*deltaX+cos*depth)*scale;
            return;
        }
        centerX-=deltaX*blockPerCell()/CELL;
        centerZ-=deltaY*blockPerCell()/CELL;
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean doubleClick){
        // Los widgets que están DENTRO del mapa deben recibir primero el clic.
        if(super.mouseClicked(event,doubleClick))return true;
        if(onLegend(event.x(),event.y()))return true;
        if(onMap(event.x(),event.y())){
            if(threeD&&event.buttonInfo().button()==0){rotating=true;return true;}
            if(threeD&&event.buttonInfo().button()==1){dragging=true;return true;}
            if(!threeD&&event.buttonInfo().button()==0){dragging=true;return true;}
        }
        return false;
    }
    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy){
        if(threeD&&event.buttonInfo().button()==1&&dragging){panPixels(dx,dy);return true;}
        if((threeD&&event.buttonInfo().button()==0||!threeD&&event.buttonInfo().button()==0)&&rotating&&threeD){
            targetYaw+=dx*.012;
            targetPitch=Math.max(Math.toRadians(27),Math.min(Math.toRadians(88),
                    targetPitch+dy*.009));
            return true;
        }
        if(!threeD&&event.buttonInfo().button()==0&&dragging){panPixels(dx,dy);return true;}
        return super.mouseDragged(event,dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event){
        if((event.buttonInfo().button()==1&&dragging)||(!threeD&&event.buttonInfo().button()==0&&dragging)){dragging=false;return true;}
        if(event.buttonInfo().button()==0&&rotating){rotating=false;return true;}
        return super.mouseReleased(event);
    }
    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        if(onLegend(mx,my)&&dy!=0){
            Minecraft mc=Minecraft.getInstance();
            if(mc.level!=null){
                int total=AtlasEntityCatalog.forDimension(mc.level.dimension().toString()).length;
                int perPage=legendLayout().perPage();
                int pages=Math.max(1,(total+perPage-1)/perPage);
                legendPage=Math.max(0,Math.min(pages-1,legendPage+(dy<0?1:-1)));
            }
            return true;
        }
        if(onMap(mx,my)&&dy!=0){changeZoom((dy>0?1:-1)*Math.max(1,(int)Math.round(Math.abs(dy))),mx,my);return true;}
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean keyPressed(KeyEvent event){
        switch(event.key()){
            case InputConstants.KEY_P->{toggleCamera();return true;}
            case InputConstants.KEY_M->{Minecraft.getInstance().gui.setScreen(null);return true;}
            case InputConstants.KEY_U->{Minecraft.getInstance().gui.setScreen(new AtlasScreen());return true;}
            case InputConstants.KEY_LEFT->{panPixels(-CELL*24,0);return true;}
            case InputConstants.KEY_RIGHT->{panPixels(CELL*24,0);return true;}
            case InputConstants.KEY_UP->{panPixels(0,-CELL*24);return true;}
            case InputConstants.KEY_DOWN->{panPixels(0,CELL*24);return true;}
            default -> {}
        }
        return super.keyPressed(event);
    }
    private int screenX(double wx,double wz){
        double dx=wx-centerX,dz=wz-centerZ;
        double horizontal=threeD?Math.cos(cameraYaw)*dx-Math.sin(cameraYaw)*dz:dx;
        return x+w/2+(int)Math.round(horizontal/blockPerCell()*CELL);
    }
    private int screenY(double wx,double wy,double wz){
        double dz=wz-centerZ;
        if(!threeD)return y+h/2+(int)Math.round(dz/blockPerCell()*CELL);
        double dx=wx-centerX;
        double projected=Math.sin(cameraPitch)*(Math.sin(cameraYaw)*dx+Math.cos(cameraYaw)*dz)
                -Math.cos(cameraPitch)*(wy-cameraY);
        return y+h/2+(int)Math.round(projected/blockPerCell()*CELL);
    }
    private double surfaceHeight(double wx,double wz,double fallback){
        int h=AtlasMinimapFineStore.height(AtlasMinimapFineStore.data(
                (int)Math.floor(wx),(int)Math.floor(wz)));
        return h==Integer.MIN_VALUE?fallback:Math.max(fallback,h+.5);
    }
    /**
     * Los iconos son indicadores cartograficos: en 3D van sobre el bloque
     * visible de la MISMA malla, no a la altura fisica de cada criatura.
     * La altura real permanece disponible para distancias y tooltips.
     */
    private double markerHeight(double wx,double physicalY,double wz){
        if(!threeD)return physicalY;
        if(threeDMesh!=null){
            int top=threeDMesh.surfaceAt(wx,wz);
            if(top!=Integer.MIN_VALUE)return top+.28;
        }
        return surfaceHeight(wx,wz,physicalY);
    }
    private boolean inViewport(int px,int py,int margin){
        return px>=x+margin&&px<x+w-margin&&py>=y+margin&&py<y+h-margin;
    }
    private void drawWaypoints(GuiGraphicsExtractor g,Minecraft mc){
        if(!AtlasMinimapConfig.waypoints)return;
        String dimension=mc.level.dimension().toString();
        int drawn=0;
        for(Waypoint wp:AtlasWaypointClient.all(mc)){
            if(drawn>=180)break;
            if(!wp.visible()||!dimension.equals(wp.dimension()))continue;
            double wx=wp.x()+.5,wz=wp.z()+.5;
            int px=screenX(wx,wz),py=screenY(wx,markerHeight(wx,wp.y(),wz),wz);
            if(!inViewport(px,py,12))continue;
            int iconSize=AtlasMinimapConfig.entityIconSize;
            int lo=iconSize/2,hi=iconSize-lo;
            if(AtlasDeathPointClient.isDeath(mc,wp.id()))AtlasDeathPointClient.drawSkull(g,px,py,iconSize);
            else{
                Identifier icon=AtlasWaypointIconTextures.of(AtlasWaypointIcons.get(mc,wp.id()),wp.argb());
                g.blit(icon,px-lo,py-lo,px+hi,py+hi,0,1,0,1);
            }
            String title=wp.name().length()>24?wp.name().substring(0,23)+"…":wp.name();
            float textScale=Math.max(.48f,Math.min(1f,AtlasMinimapConfig.entityIconSize/8f));
            int tw=font.width(title);
            if(px+Math.ceil(tw*textScale)+iconSize+3<x+w){
                g.pose().pushMatrix();
                g.pose().translate(px+iconSize/2f+4,py-4);
                g.pose().scale(textScale,textScale);
                g.text(font,title,0,0,0xFFFFFFFF,false);
                g.pose().popMatrix();
            }
            drawn++;
        }
    }
    private void drawEntities(GuiGraphicsExtractor g,Minecraft mc){
        if(!AtlasMinimapConfig.worldMapEntities)return;
        int count=0;
        for(Entity entity:mc.level.entitiesForRendering()){
            if(entity==mc.player||!entity.isAlive())continue;
            boolean player=entity instanceof Player,monster=AtlasEntityCatalog.isHostile(entity);
            boolean animal=AtlasEntityCatalog.isPassive(entity),villager=AtlasEntityCatalog.isVillager(entity);
            if(player){if(!AtlasMinimapConfig.players)continue;}
            else if((monster&&!AtlasMinimapConfig.mobs)||(animal&&!AtlasMinimapConfig.animals)
                    ||(villager&&!AtlasMinimapConfig.villagers)||(!monster&&!animal&&!villager))continue;
            if(++count>180)break;
            int px=screenX(entity.getX(),entity.getZ());
            int py=screenY(entity.getX(),markerHeight(entity.getX(),entity.getY()+.9,
                    entity.getZ()),entity.getZ());
            int iconSize=AtlasMinimapConfig.entityIconSize;
            if(!inViewport(px,py,iconSize))continue;
            boolean team=player&&mc.player.getTeam()!=null&&mc.player.getTeam()==entity.getTeam();
            boolean friend=player&&AtlasMinimapConfig.friends&&(
                    AtlasMinimapConfig.isFriend(entity.getName().getString())||team);
            Identifier icon=AtlasMinimapHud.entityIcon(entity,friend);
            int lo=iconSize/2,hi=iconSize-lo;
            boolean skin=player&&friend&&AtlasPlayerPortrait.drawPlayer(g,(Player)entity,px,py,iconSize);
            if(!skin)g.blit(icon,px-lo,py-lo,px+hi,py+hi,0,1,0,1);
            if(friend&&AtlasMinimapConfig.showFriendNames){
                String name=entity.getName().getString();
                if(name.length()>16)name=name.substring(0,15)+"…";
                if(px+font.width(name)+8<x+w)g.text(font,name,px+6,py-4,0xFFE6FFF7,false);
            }
        }
    }
    /** Tooltip del tipo real de criatura bajo el mouse (sin depender del icono genérico). */
    private void drawEntityTooltip(GuiGraphicsExtractor g,Minecraft mc,int mouseX,int mouseY){
        if(dragging||legendOpen||!AtlasMinimapConfig.worldMapEntities
                ||!onMap(mouseX,mouseY)||mc.level==null||mc.player==null)return;
        Entity hovered=null;
        double nearest=Double.MAX_VALUE;
        int count=0;
        int iconSize=AtlasMinimapConfig.entityIconSize;
        int radius=Math.max(8,iconSize/2+4); // Fácil acertar incluso a iconos de 3 px.
        for(Entity entity:mc.level.entitiesForRendering()){
            if(entity==mc.player||!entity.isAlive())continue;
            boolean player=entity instanceof Player;
            boolean monster=AtlasEntityCatalog.isHostile(entity);
            boolean animal=AtlasEntityCatalog.isPassive(entity);
            boolean villager=AtlasEntityCatalog.isVillager(entity);
            if(player){if(!AtlasMinimapConfig.players)continue;}
            else if((monster&&!AtlasMinimapConfig.mobs)
                    ||(animal&&!AtlasMinimapConfig.animals)
                    ||(villager&&!AtlasMinimapConfig.villagers)
                    ||(!monster&&!animal&&!villager))continue;
            if(++count>180)break;
            int px=screenX(entity.getX(),entity.getZ());
            int py=screenY(entity.getX(),markerHeight(entity.getX(),entity.getY()+.9,
                    entity.getZ()),entity.getZ());
            if(!inViewport(px,py,iconSize))continue;
            double dx=mouseX-px,dy=mouseY-py;
            double distanceSquared=dx*dx+dy*dy;
            if(distanceSquared<=radius*radius&&distanceSquared<nearest){
                hovered=entity;
                nearest=distanceSquared;
            }
        }
        if(hovered==null)return;
        // getDescription() usa el nombre localizado de la especie: Araña, Creeper, Panda, etc.
        String type=hovered.getType().getDescription().getString();
        String label=hovered instanceof Player?hovered.getName().getString():type;
        if(!(hovered instanceof Player)&&hovered.hasCustomName()){
            label=type+" · "+hovered.getName().getString();
        }
        int dist=(int)Math.round(mc.player.distanceTo(hovered));
        // Diferencia vertical en bloques (pies del jugador vs. pies de la entidad).
        // Un valor positivo significa que la criatura está POR ENCIMA de nosotros.
        int playerY=(int)Math.floor(mc.player.getY());
        int entityY=(int)Math.floor(hovered.getY());
        int deltaY=entityY-playerY;
        String heightInfo=deltaY>0?"↑ "+deltaY+" bloques"
                :deltaY<0?"↓ "+(-deltaY)+" bloques":"Mismo nivel";
        String extra=dist+" m  ·  "+heightInfo;

        // Texto 24% más pequeño que el original; fondo ajustado al contenido.
        final float scale=.76f;
        final int padding=6;
        int available=Math.max(1,w-20);
        int tooltipW=Math.min(available,(int)Math.ceil(
                Math.max(font.width(label),font.width(extra))*scale)+padding*2);
        if(tooltipW<24)return;
        int allowedTextWidth=(int)((tooltipW-padding*2)/scale);
        while(label.length()>1&&font.width(label)>allowedTextWidth){
            label=label.substring(0,label.length()-1);
        }
        if(font.width(label)>allowedTextWidth)label="…";
        while(extra.length()>1&&font.width(extra)>allowedTextWidth){
            extra=extra.substring(0,extra.length()-1);
        }
        int tooltipH=23;
        int tx=Math.max(x+4,Math.min(mouseX+11,x+w-tooltipW-4));
        int ty=Math.max(y+4,Math.min(mouseY-tooltipH-6,y+h-tooltipH-4));
        g.fill(tx,ty,tx+tooltipW,ty+tooltipH,0xED0D1929);
        g.outline(tx,ty,tooltipW,tooltipH,0xFFE8C782);
        g.pose().pushMatrix();
        g.pose().translate(tx+padding,ty+4);
        g.pose().scale(scale,scale);
        g.text(font,label,0,0,0xFFF8EBD2,false);
        g.text(font,extra,0,12,0xFFB5C2D0,false);
        g.pose().popMatrix();
    }

    private void drawZoomMeter(GuiGraphicsExtractor g){
        int percent=(int)Math.round(100.0*zoom/MAX_ZOOM);
        int bx=x+10,by=y+h-17,bw=46;
        String label=percent+"%";
        int textW=font.width(label);
        int right=bx+bw+5+textW+4;
        // Fondo y padding mínimos; el ancho se adapta al porcentaje mostrado.
        g.fill(bx-4,by-3,right,by+11,0xAB0C1A2B);
        g.fill(bx,by+3,bx+bw,by+6,0xFF364152);
        g.fill(bx,by+3,bx+(int)Math.round(bw*percent/100.0),by+6,0xFFE5C782);
        g.text(font,label,bx+bw+5,by,0xFFF6E5B7,false);
    }
    /** Bordes de pergamino y fondo de tinta; solo cambia la apariencia, no el manejo de clics. */
    private void styledFrame(GuiGraphicsExtractor g,int bx,int by,int bw,int bh,
                             int mouseX,int mouseY,boolean selected){
        boolean hover=mouseX>=bx&&mouseX<bx+bw&&mouseY>=by&&mouseY<by+bh;
        g.fill(bx,by,bx+bw,by+bh,hover?0xFF30475B:0xFF1A2A3C);
        g.outline(bx,by,bw,bh,hover?0xFFFFE0A1:0xFFD5B776);
        g.fill(bx+2,by+2,bx+bw-2,by+3,selected?0xFF71C6C3:0xFF596F7E);
        g.fill(bx+2,by+bh-3,bx+bw-2,by+bh-2,0xFF3E4B52);
    }
    private void styledButton(GuiGraphicsExtractor g,Button b,String label,
                              int mouseX,int mouseY,boolean selected){
        if(b==null)return;
        styledFrame(g,b.getX(),b.getY(),b.getWidth(),b.getHeight(),mouseX,mouseY,selected);
        if(!label.isEmpty()){
            int tx=b.getX()+(b.getWidth()-font.width(label))/2;
            int ty=b.getY()+(b.getHeight()-8)/2;
            g.text(font,label,tx,ty,selected?0xFFB3F3E8:0xFFF6E5B7,false);
        }
    }
    private void styledSlider(GuiGraphicsExtractor g,int mouseX,int mouseY){
        if(entitySlider==null)return;
        int sx=entitySlider.getX(),sy=entitySlider.getY();
        int sw=entitySlider.getWidth(),sh=entitySlider.getHeight();
        styledFrame(g,sx,sy,sw,sh,mouseX,mouseY,false);
        String label="Entidades: "+AtlasMinimapConfig.entityIconSize+" px";
        g.text(font,label,sx+(sw-font.width(label))/2,sy+4,0xFFF6E5B7,false);
        int trackX=sx+8,trackW=sw-16,trackY=sy+17;
        g.fill(trackX,trackY,trackX+trackW,trackY+2,0xFF4C6072);
        int knob=trackX+(int)Math.round(trackW*(AtlasMinimapConfig.entityIconSize-3)/7.0);
        g.fill(trackX,trackY,knob+1,trackY+2,0xFFE8C782);
        g.fill(knob-2,trackY-3,knob+3,trackY+5,0xFFE8C782);
        g.fill(knob-1,trackY-2,knob+2,trackY+4,0xFFF8EBD2);
    }
    private void drawLegend(GuiGraphicsExtractor g,Minecraft mc){
        if(!legendOpen||mc.level==null)return;
        LegendLayout l=legendLayout();
        int lx=l.left(),ly=l.top(),panelW=l.width(),panelH=l.height();
        g.fill(lx,ly,lx+panelW,ly+panelH,0xF20E1929);
        g.outline(lx,ly,panelW,panelH,GOLD);
        String dimension=mc.level.dimension().toString();
        AtlasEntityCatalog.Entry[] entries=AtlasEntityCatalog.forDimension(dimension);
        int perPage=l.perPage();
        int pages=Math.max(1,(entries.length+perPage-1)/perPage);
        legendPage=Math.max(0,Math.min(pages-1,legendPage));
        String header="CRIATURAS · "+AtlasEntityCatalog.dimensionTitle(dimension);
        while(header.length()>3&&font.width(header)>panelW-15)header=header.substring(0,header.length()-2)+"…";
        g.text(font,header,lx+8,ly+8,GOLD,false);
        int start=legendPage*perPage;
        int colWidth=(panelW-20)/l.cols();
        for(int i=start;i<Math.min(entries.length,start+perPage);i++){
            int local=i-start,col=local/l.rows(),row=local%l.rows();
            int xx=lx+9+col*colWidth,yy=ly+25+row*19;
            AtlasEntityCatalog.Entry entry=entries[i];
            Identifier tex=AtlasEntityCatalog.icon(entry.key());
            g.blit(tex,xx,yy,xx+12,yy+12,0,1,0,1);
            String name=entry.label();
            int available=Math.max(15,colWidth-21);
            if(font.width(name)>available){
                while(name.length()>1&&font.width(name+"…")>available)
                    name=name.substring(0,name.length()-1);
                name+="…";
            }
            g.text(font,name,xx+17,yy+2,0xFFE9DCC8,false);
        }
        int footerY=ly+panelH-18;
        g.fill(lx+8,footerY-4,lx+panelW-8,footerY-3,0x806C5D45);
        String footer="Rueda: pág.   "+(legendPage+1)+" / "+pages;
        g.text(font,footer,lx+9,footerY,0xFFB9B9C4,false);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta) {
        Minecraft mc=Minecraft.getInstance();
        g.fill(0,0,width,height,BACK);
        g.text(font,"ATLAS LUMINA NEXUS  |  MAPA MUNDIAL",14,15,GOLD,false);
        g.fill(x-2,y-2,x+w+2,y+h+2,0xFF182337);
        if(mc.player!=null&&mc.level!=null){
            AtlasMinimapConfig.load();AtlasMinimapStore.sync(mc);
            smoothCamera();
            // La segunda cámara 3D utiliza geometría con profundidad de GPU.
            // Su estado es opcional y deja intactos la navegación y el mapa 2D.
            g.enableScissor(x,y,x+w,y+h);
            if(threeD){
                prepare3D();
                if(threeD&&threeDMesh!=null&&g instanceof com.radig.atlasluminanexus.mixin.AtlasGuiRenderStateMixin accessor){
                    g.fill(x,y,x+w,y+h,0xFF142C39);
                    accessor.aln$renderState().addPicturesInPictureState(
                            new Atlas3DRenderState(x,y,x+w,y+h,centerX,cameraY,centerZ,
                                    cameraYaw,cameraPitch,CELL/blockPerCell(),threeDMesh));
                    g.nextStratum();
                }else if(threeD){
                    // Un fallo de compatibilidad nunca debe ocultar el mapa 2D.
                    threeD=false;cameraButton.setMessage(Component.literal("3D"));
                    AtlasMinimapConfig.worldMap3D=false;AtlasMinimapConfig.save();
                }
            }
            if(!threeD)terrainTexture.draw(g,mc,x,y,w,h,centerX,centerZ,blockPerCell(),zoom);
            int nightOverlay=AtlasMapLighting.overlay(mc);
            if((nightOverlay>>>24)!=0)g.fill(x,y,x+w,y+h,nightOverlay);
            drawWaypoints(g,mc);
            drawEntities(g,mc);
            int px=screenX(mc.player.getX(),mc.player.getZ());
            int py=screenY(mc.player.getX(),markerHeight(mc.player.getX(),
                    mc.player.getY()+1,mc.player.getZ()),mc.player.getZ());
            if(inViewport(px,py,10)){
                AtlasPlayerPortrait.draw(g,mc,px,py,AtlasMinimapConfig.entityIconSize,
                        Math.toRadians(mc.player.getYRot()),true);
            }
            g.disableScissor();
        }
        g.outline(x-2,y-2,w+4,h+4,GOLD);
        drawZoomMeter(g);
        if(mc.player!=null&&mc.level!=null){
            drawLegend(g,mc);
            drawEntityTooltip(g,mc,mouseX,mouseY);
        }
        // Sobreponemos el estilo Lumina a los controles nativos; conservan su lógica.
        Identifier visibility=AtlasMinimapConfig.worldMapEntities?CREEPER_ON:CREEPER_OFF;
        super.extractRenderState(g,mouseX,mouseY,delta);
        styledSlider(g,mouseX,mouseY);
        styledButton(g,entityButton,"",mouseX,mouseY,AtlasMinimapConfig.worldMapEntities);
        styledButton(g,legendButton,"?",mouseX,mouseY,legendOpen);
        styledButton(g,recenterButton,"⌖",mouseX,mouseY,false);
        styledButton(g,cameraButton,threeD?"2D":"3D",mouseX,mouseY,threeD);
        g.blit(visibility,entityButtonX+4,13,entityButtonX+18,27,0,1,0,1);
        if(mc.player!=null&&mc.level!=null){
            AtlasSkyClock.draw(g,mc,x+w-21,y+11);
            AtlasWorldCompass.draw(g,mc,x+6,y+9,
                    cameraYaw,cameraPitch,threeD);
        }
    }
    @Override public void removed(){terrainTexture.close();super.removed();}
    @Override public boolean isPauseScreen(){return false;}
}
