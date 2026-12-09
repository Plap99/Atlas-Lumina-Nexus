package com.radig.atlasluminanexus.client;

import com.radig.atlasluminanexus.core.Waypoint;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import java.util.*;

/** Compact atlas with selectable list and restrained parchment-style details. */
public final class AtlasScreen extends Screen {
    private static final int GOLD=0xFFE3BF75, TEXT=0xFFE7DEC8, MUTED=0xFFB4A993, CYAN=0xFF88D9F4;
    private static final String ICON_BASE="textures/gui/icons/";
    private static Identifier icon(String name){return Identifier.fromNamespaceAndPath("atlasluminanexus",ICON_BASE+name+".png");}
    private static final Identifier ICON_DELETE=icon("trash"), ICON_VISIBLE=icon("eye"), ICON_HIDDEN=icon("eye_off"), ICON_HOME=icon("home"), ICON_HOME_OFF=icon("home_off"), ICON_TELEPORT=icon("teleport"), ICON_SETTINGS=icon("gate_settings"), ICON_MOD_SETTINGS=icon("mod_settings");
    private static final int BG=0xF30D1422, DARK=0xF71A2537, PARCHMENT=0xF0D8C49C, INK=0xFF493D2E;
    private static final String DIMENSION_CURRENT="__current__", DIMENSION_ALL="__all__";
    private EditBox search;
    private UUID selectedId;
    private String dimensionFilter=DIMENSION_CURRENT;
    private int scroll=0;
    private boolean draggingScrollbar;
    private static final int ROW_HEIGHT=17;
    private static final float TEXT_SCALE=0.80f;
    private Button create,edit,del,visible,home,travel,settings,modSettings,dimensionButton,keepDeath;
    private String dimensionLabel="";

    private int left,top,right,bottom,side,rowsTop,rowsCount;
    private final List<Button> rowButtons=new ArrayList<>();
    public AtlasScreen(){super(Component.literal("Atlas Lumina Nexus"));}
    private static String dimensionId(String raw){
        if(raw==null)return "";
        int separator=raw.lastIndexOf(" / ");
        return separator>=0 ? raw.substring(separator+3).replace("]", "").trim() : raw.trim();
    }
    private String currentDimension(){
        Minecraft mc=Minecraft.getInstance();
        return mc.level==null ? "" : dimensionId(mc.level.dimension().toString());
    }
    private static int dimensionOrder(String id){
        return switch(id){
            case "minecraft:overworld" -> 0;
            case "minecraft:the_nether" -> 1;
            case "minecraft:the_end" -> 2;
            default -> 3;
        };
    }
    private static String dimensionName(String id){
        return switch(id){
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> id;
        };
    }
    private List<String> dimensionFilters(){
        Set<String> dimensions=new TreeSet<>(Comparator.comparingInt(AtlasScreen::dimensionOrder)
                .thenComparing(Comparator.naturalOrder()));
        String here=currentDimension();
        if(!here.isEmpty())dimensions.add(here);
        for(Waypoint waypoint:AtlasWaypointClient.all(Minecraft.getInstance()))
            dimensions.add(dimensionId(waypoint.dimension()));
        List<String> filters=new ArrayList<>();
        filters.add(DIMENSION_CURRENT);
        filters.add(DIMENSION_ALL);
        for(String dimension:dimensions)if(!dimension.isEmpty())filters.add(dimension);
        return filters;
    }
    private void updateDimensionButton(){
        if(dimensionButton==null)return;
        String label=switch(dimensionFilter){
            case DIMENSION_CURRENT -> "Actual: "+dimensionName(currentDimension());
            case DIMENSION_ALL -> "Todas las dimensiones";
            default -> "Dimensión: "+dimensionName(dimensionFilter);
        };
        dimensionLabel=label;
        dimensionButton.setMessage(Component.empty());
    }
    private void nextDimensionFilter(){
        List<String> filters=dimensionFilters();
        int index=filters.indexOf(dimensionFilter);
        dimensionFilter=filters.get((index+1+filters.size())%filters.size());
        selectedId=null;
        scroll=0;
        updateDimensionButton();
        refresh();
    }
    private List<Waypoint> results(){
        String q=search==null?"":search.getValue().toLowerCase(Locale.ROOT);
        String requiredDimension=DIMENSION_CURRENT.equals(dimensionFilter)?currentDimension():dimensionFilter;
        return AtlasWaypointClient.all(Minecraft.getInstance()).stream()
            .filter(w->DIMENSION_ALL.equals(dimensionFilter)||dimensionId(w.dimension()).equals(requiredDimension))
            .filter(w->w.name().toLowerCase(Locale.ROOT).contains(q)||w.category().toLowerCase(Locale.ROOT).contains(q)).toList();
    }
    private Waypoint current(){
        List<Waypoint> a=results();
        for(Waypoint w:a) if(w.id().equals(selectedId))return w;
        if(a.isEmpty())return null;
        selectedId=a.get(0).id();return a.get(0);
    }
    @Override protected void init(){
        int ww=Math.min(width-16,680),hh=Math.min(height-16,364);
        left=(width-ww)/2;right=left+ww;top=(height-hh)/2;bottom=top+hh;
        side=Math.max(153,Math.min(192,ww*30/100));
        search=new EditBox(font,left+10,top+32,side-18,16,Component.literal("Buscar"));
        search.setHint(Component.literal("Buscar..."));search.setResponder(s->{scroll=0;updateRows();});addRenderableWidget(search);
        int buttonWidth=(side-22)/2;
        create=addRenderableWidget(Button.builder(Component.empty(),b->Minecraft.getInstance().gui.setScreen(new AtlasWaypointEditorScreen(null)))
            .bounds(left+10,top+51,buttonWidth,16).build());
        edit=addRenderableWidget(Button.builder(Component.empty(),b->{Waypoint w=current();if(w!=null)Minecraft.getInstance().gui.setScreen(new AtlasWaypointEditorScreen(w));})
            .bounds(left+14+buttonWidth,top+51,buttonWidth,16).build());
        dimensionButton=addRenderableWidget(Button.builder(Component.empty(),b->nextDimensionFilter())
            .bounds(left+10,top+70,side-18,16).build());
        dimensionButton.setTooltip(Tooltip.create(Component.literal("Cambiar dimensión: actual, todas o una específica")));
        updateDimensionButton();
        rowsTop=top+106;rowsCount=Math.max(1,(bottom-rowsTop-12)/ROW_HEIGHT);
        for(int i=0;i<rowsCount;i++){
            final int slot=i;
            Button b=Button.builder(Component.literal(""),btn->{
                List<Waypoint> points=results();int n=scroll+slot;
                if(n<points.size()){selectedId=points.get(n).id();refresh();}
            }).bounds(left+10,rowsTop+i*ROW_HEIGHT,side-22,ROW_HEIGHT-1).build();
            rowButtons.add(addRenderableWidget(b));
        }
        int rx=left+side+10,rw=right-rx-10,gap=4,third=Math.max(20,Math.min(30,(rw-5*gap)/6));
        del=addRenderableWidget(Button.builder(Component.empty(),b->{Waypoint w=current();if(w!=null)Minecraft.getInstance().gui.setScreen(new AtlasDeleteScreen(w));})
            .bounds(rx,top+33,third,16).build());
        visible=addRenderableWidget(Button.builder(Component.empty(),b->{Waypoint w=current();if(w==null)return;try{
            AtlasWaypointClient.upsert(Minecraft.getInstance(),new Waypoint(w.id(),w.name(),w.dimension(),w.x(),w.y(),w.z(),w.argb(),w.category(),!w.visible(),w.emergencyDestination()));
            refresh();}catch(Exception ex){System.err.println("[ALN] "+ex);}}).bounds(rx+third+gap,top+33,third,16).build());
        home=addRenderableWidget(Button.builder(Component.empty(),b->{Waypoint w=current();if(w==null)return;try{
            AtlasWaypointClient.setHome(Minecraft.getInstance(),w.id());refresh();}catch(Exception ex){System.err.println("[ALN] "+ex);}})
            .bounds(rx+2*(third+gap),top+33,third,16).build());
        modSettings=addRenderableWidget(Button.builder(Component.empty(), b ->
                Minecraft.getInstance().gui.setScreen(new AtlasSettingsScreen()))
                .bounds(right-10-3*third-2*gap,top+33,third,16).build());
        modSettings.setTooltip(Tooltip.create(Component.literal("Configurar Atlas Lumina Nexus")));
        settings=addRenderableWidget(Button.builder(Component.empty(), b ->
                Minecraft.getInstance().gui.setScreen(new LuminaGateSettingsScreen()))
                .bounds(right-10-2*third-gap,top+33,third,16).build());
        settings.setTooltip(Tooltip.create(Component.literal("Configurar Lumina Gate")));
        travel=addRenderableWidget(Button.builder(Component.empty(), b -> {
            Waypoint w=current();
            if(w!=null)LuminaGateClient.start(w);
        }).bounds(right-10-third,top+33,third,16).build());
        travel.setTooltip(Tooltip.create(Component.literal("Viajar al waypoint | Lumina Gate")));
        del.setTooltip(Tooltip.create(Component.literal("Eliminar waypoint")));
        visible.setTooltip(Tooltip.create(Component.literal("Mostrar u ocultar waypoint")));
        home.setTooltip(Tooltip.create(Component.literal("Establecer destino seguro")));
        keepDeath=addRenderableWidget(Button.builder(Component.literal("Conservar"),b->{
            Waypoint w=current();if(w==null)return;
            try{AtlasDeathPointClient.keep(Minecraft.getInstance(),w.id());refresh();}
            catch(Exception ex){System.err.println("[ALN] Conservar punto de muerte: "+ex);}
        }).bounds(rx,top+57+138,Math.max(80,(rw*38/100)-10),18).build());
        keepDeath.setTooltip(Tooltip.create(Component.literal("Convertir punto de muerte en waypoint permanente")));
        refresh();
    }
    private void updateRows(){
        List<Waypoint> a=results();scroll=Math.max(0,Math.min(scroll,Math.max(0,a.size()-rowsCount)));
        for(int i=0;i<rowButtons.size();i++) rowButtons.get(i).setVisible(scroll+i<a.size());
        refreshButtons();
    }
    private int maxScroll(){return Math.max(0,results().size()-rowsCount);}
    private int scrollX(){return left+side-10;}
    private int scrollTrackHeight(){return rowsCount*ROW_HEIGHT;}
    private void scrollTo(double mouseY){
        int max=maxScroll();if(max==0)return;
        int track=scrollTrackHeight();
        int thumb=Math.max(13,track*rowsCount/Math.max(rowsCount,results().size()));
        double ratio=(mouseY-rowsTop-thumb*0.5)/Math.max(1,track-thumb);
        scroll=Math.max(0,Math.min(max,(int)Math.round(ratio*max)));
        updateRows();
    }
    @Override public boolean mouseClicked(MouseButtonEvent event,boolean doubleClick){
        if(maxScroll()>0&&event.x()>=scrollX()-2&&event.x()<=scrollX()+7
                &&event.y()>=rowsTop&&event.y()<=rowsTop+scrollTrackHeight()){
            draggingScrollbar=true;scrollTo(event.y());return true;
        }
        return super.mouseClicked(event,doubleClick);
    }
    @Override public boolean mouseDragged(MouseButtonEvent event,double dx,double dy){
        if(draggingScrollbar){scrollTo(event.y());return true;}
        return super.mouseDragged(event,dx,dy);
    }
    @Override public boolean mouseReleased(MouseButtonEvent event){
        if(draggingScrollbar){draggingScrollbar=false;return true;}
        return super.mouseReleased(event);
    }
    private void refreshButtons(){
        Waypoint w=current();boolean yes=w!=null;
        for(Button b:new Button[]{edit,del,visible,home,travel})b.active=yes;
        if(keepDeath!=null)keepDeath.setVisible(yes&&AtlasDeathPointClient.isDeath(Minecraft.getInstance(),w.id()));
        
    }
    private void refresh(){updateRows();}
    @Override public boolean mouseScrolled(double mx,double my,double deltaX,double deltaY){
        if(mx>=left&&mx<=left+side&&my>=rowsTop&&my<=bottom-15){scroll+=(deltaY<0?2:-2);updateRows();return true;}
        return super.mouseScrolled(mx,my,deltaX,deltaY);
    }
    private String shortName(String s,int max){return s.length()>max?s.substring(0,max-1)+"…":s;}
    private String fit(String s,int available){
        if(s==null)return "";
        if(font.width(s)<=available)return s;
        while(s.length()>1&&font.width(s+"…")>available)s=s.substring(0,s.length()-1);
        return s+"…";
    }
    private String fitSmall(String s,int available,float scale){
        if(s==null)return "";
        if(font.width(s)*scale<=available)return s;
        while(s.length()>1&&font.width(s+"…")*scale>available)s=s.substring(0,s.length()-1);
        return s+"…";
    }
    private void smallText(GuiGraphicsExtractor g,String value,float x,float y,int color,float scale){
        g.pose().pushMatrix();
        g.pose().translate(x,y);
        g.pose().scale(scale,scale);
        g.text(font,value,0,0,color,false);
        g.pose().popMatrix();
    }
    private void buttonCaption(GuiGraphicsExtractor g,Button button,String value){
        if(button==null||!button.isVisible())return;
        float scale=0.82f;
        float x=button.getX()+(button.getWidth()-font.width(value)*scale)/2f;
        float y=button.getY()+(button.getHeight()-8*scale)/2f;
        smallText(g,value,x,y,button.active?0xFFFFFFFF:0xFF919191,scale);
    }
    @Override public void extractRenderState(GuiGraphicsExtractor g) {
        int mx = g.mouseX(); int my = g.mouseY(); float tick = g.partialTicks();
        g.fill(left,top,right,bottom,BG);g.outline(left,top,right-left,bottom-top,GOLD);
        smallText(g,"✦ ATLAS LUMINA NEXUS",left+12,top+10,GOLD,0.9f);
        smallText(g,"Explore • Discover • Connect",right-177,top+11,MUTED,0.77f);
        g.horizontalLine(left+10,right-10,top+27,0xFF6E5C40);
        int lx=left+7;g.fill(lx,top+29,left+side+3,bottom-8,DARK);
        List<Waypoint> a=results();
        smallText(g,"WAYPOINTS ("+a.size()+")",left+11,top+92,GOLD,TEXT_SCALE);
        if(a.size()>rowsCount){
            int sx=scrollX(),height=scrollTrackHeight();
            int thumb=Math.max(13,height*rowsCount/a.size());
            int offset=(int)Math.round((height-thumb)*scroll/(double)Math.max(1,a.size()-rowsCount));
            g.fill(sx,rowsTop,sx+3,rowsTop+height,0x66566B7B);
            g.fill(sx-1,rowsTop+offset,sx+4,rowsTop+offset+thumb,0xFFC5AB72);
        }
        int rx=left+side+8,rx2=right-9,py=top+57,pbottom=bottom-10;
        // Subtle antique parchment: restrained double line, dark-ink text without drop shadows.
        g.fill(rx,py,rx2,pbottom,0xFFF0E2C3);
        g.outline(rx,py,rx2-rx,pbottom-py,0xFFAA8952);
        g.outline(rx+2,py+2,rx2-rx-4,pbottom-py-4,0xFFCEB788);
        Waypoint w=current();
        if(w!=null){
            int detailsWidth=Math.max(94,(rx2-rx)*38/100);
            int infoX=rx+9, infoRight=rx+detailsWidth;
            int previewX=infoRight+7, previewRight=rx2-9;
            g.fill(rx+6,py+7,rx2-6,py+24,0x33A88743);
            String displayName=fitSmall(w.name(),rx2-rx-(w.emergencyDestination()?45:25),0.9f);
            int nameWidth=Math.round(font.width(displayName)*0.9f);
            int headerCenter=(rx+rx2)/2;
            int nameX=headerCenter-(nameWidth+(w.emergencyDestination()?13:0))/2;
            smallText(g,displayName,nameX,py+11,0xFF382917,0.9f);
            if(w.emergencyDestination()) g.blit(ICON_HOME,nameX+nameWidth+3,py+9,nameX+nameWidth+13,py+19,0f,1f,0f,1f);
            g.horizontalLine(infoX,rx2-9,py+27,0xFFAF9566);
            smallText(g,"Categoría",infoX,py+37,0xFF82684D,TEXT_SCALE);
            smallText(g,fitSmall(w.category(),detailsWidth-16,TEXT_SCALE),infoX,py+49,INK,TEXT_SCALE);
            String dim=w.dimension(); if(dim.contains("overworld"))dim="Overworld";else if(dim.contains("the_nether"))dim="Nether";else if(dim.contains("the_end"))dim="End";
            smallText(g,"Mundo",infoX,py+68,0xFF82684D,TEXT_SCALE);
            smallText(g,fitSmall(dim,detailsWidth-16,TEXT_SCALE),infoX,py+80,INK,TEXT_SCALE);
            smallText(g,"Coordenadas",infoX,py+99,0xFF82684D,TEXT_SCALE);
            String xyz=""+(int)Math.floor(w.x())+", "+(int)Math.floor(w.y())+", "+(int)Math.floor(w.z());
            smallText(g,fitSmall(xyz,detailsWidth-14,TEXT_SCALE),infoX,py+111,INK,TEXT_SCALE);

            // 16:9 remembered view, not a world render: it remains available offline.
            int pw=Math.max(40,previewRight-previewX);
            int ph=Math.min((pw*9)/16, Math.max(38,pbottom-py-54));
            int iy=py+39;
            g.fill(previewX-2,iy-2,previewRight+2,iy+ph+2,0xFF55402F);
            g.outline(previewX-2,iy-2,pw+4,ph+4,0xFF9A773E);
            Identifier picture=AtlasPreviewClient.textureId(Minecraft.getInstance(),w.id());
            if(picture!=null){
                g.blit(picture,previewX,iy,previewRight,iy+ph,0f,1f,0f,1f);
            }else{
                g.fill(previewX,iy,previewRight,iy+ph,0xFF363447);
                smallText(g,"Sin captura",(previewX+previewRight-font.width("Sin captura")*TEXT_SCALE)/2f,iy+ph/2f,MUTED,TEXT_SCALE);
            }
            
        }else smallText(g,"Crea tu primer waypoint",rx+12,py+14,INK,TEXT_SCALE);
        super.extractRenderState(g);
        buttonCaption(g,create,"+ Nuevo");
        buttonCaption(g,edit,"Editar");
        buttonCaption(g,dimensionButton,fitSmall(dimensionLabel,side-24,0.82f));
        // Draw icons above the vanilla buttons (textures instead of Unicode glyphs).
        drawIcon(g,del,ICON_DELETE);
        Waypoint selected=current();
        drawIcon(g,visible,selected!=null&&selected.visible()?ICON_VISIBLE:ICON_HIDDEN);
        drawIcon(g,home,selected!=null&&selected.emergencyDestination()?ICON_HOME:ICON_HOME_OFF);
        drawIcon(g,modSettings,ICON_MOD_SETTINGS);
        drawIcon(g,settings,ICON_SETTINGS);
        drawIcon(g,travel,ICON_TELEPORT);
        for(int i=0;i<rowsCount;i++){
            int n=scroll+i;if(n>=a.size())break;Waypoint item=a.get(n);int yy=rowsTop+i*ROW_HEIGHT;
            if(AtlasDeathPointClient.isDeath(Minecraft.getInstance(),item.id()))
                AtlasDeathPointClient.drawSkull(g,left+19,yy+8,9);
            else{
                Identifier typeIcon=AtlasWaypointIconTextures.of(
                        AtlasWaypointIcons.get(Minecraft.getInstance(), item.id()), item.argb());
                g.blit(typeIcon,left+14,yy+3,left+24,yy+13,0f,1f,0f,1f);
            }
            if(item.emergencyDestination())
                g.blit(ICON_HOME,left+27,yy+4,left+35,yy+12,0f,1f,0f,1f);
            int textLeft=left+(item.emergencyDestination()?39:29);
            smallText(g,fitSmall(item.name(),side-(item.emergencyDestination()?58:48),TEXT_SCALE),
                    textLeft,yy+4,item.id().equals(selectedId)?GOLD:TEXT,TEXT_SCALE);
        }
        // Pintar la seleccion AL FINAL: los botones vanilla tapan el borde si
        // se dibuja antes de super.extractRenderState(), especialmente abajo.
        Waypoint focused=current();
        if(focused!=null)for(int i=0;i<rowsCount;i++){
            int n=scroll+i;
            if(n>=a.size())break;
            if(a.get(n).id().equals(focused.id())){
                int yy=rowsTop+i*ROW_HEIGHT;
                g.outline(left+9,yy-1,side-20,ROW_HEIGHT,0xFFE3BF75);
                break;
            }
        }
    }
    private void drawIcon(GuiGraphicsExtractor g,Button b,Identifier id){
        if(b==null||!b.isVisible())return;
        int x=b.getX()+(b.getWidth()-11)/2;
        int y=b.getY()+(b.getHeight()-11)/2;
        g.blit(id,x,y,x+11,y+11,0f,1f,0f,1f);
    }
    @Override public boolean keyPressed(KeyEvent event){
        // Buscar "m" o "u" en un campo no debe activar navegación global.
        if(getFocused() instanceof EditBox)return super.keyPressed(event);
        if(event.key()==InputConstants.KEY_U){
            Minecraft.getInstance().gui.setScreen(null);
            return true;
        }
        if(event.key()==InputConstants.KEY_M){
            Minecraft.getInstance().gui.setScreen(new AtlasWorldMapScreen());
            return true;
        }
        return super.keyPressed(event);
    }
    @Override public boolean isPauseScreen(){return false;}
}
