package com.radig.atlasluminanexus.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/** Lista de amigos: se resaltan en el minimapa y en el mapa mundial. */
public final class AtlasFriendsScreen extends Screen {
    private static final int ROW=22;
    private final Supplier<Screen> parent;
    private EditBox input;
    private String draft="";
    private int px,py,pw,ph,listTop,visibleRows,scroll;

    public AtlasFriendsScreen(Supplier<Screen> parent){
        super(Component.literal("Atlas - Amigos"));
        this.parent=parent;
    }
    private void back(){Minecraft.getInstance().gui.setScreen(parent.get());}
    private void add(){
        String value=input.getValue();
        if(value.isBlank())return;
        AtlasMinimapConfig.addFriends(value);
        draft="";rebuildWidgets();
    }

    @Override protected void init(){
        AtlasMinimapConfig.load();
        pw=Math.min(360,width-16);ph=Math.min(height-12,300);
        px=(width-pw)/2;py=(height-ph)/2;
        input=new EditBox(font,px+14,py+52,pw-28-84,20,Component.literal("Nombre"));
        input.setHint(Component.literal("Nombre de jugador (o varios, separados por comas)"));
        input.setValue(draft);
        input.setResponder(s->draft=s);
        addRenderableWidget(input);
        addRenderableWidget(Button.builder(Component.literal("+ Añadir"),b->add()).bounds(px+pw-14-78,py+52,78,20).build());
        listTop=py+84;
        visibleRows=Math.max(1,(py+ph-36-listTop)/ROW);
        List<String> names=new ArrayList<>(AtlasMinimapConfig.friendNames);
        scroll=Math.max(0,Math.min(scroll,Math.max(0,names.size()-visibleRows)));
        for(int i=0;i<visibleRows&&scroll+i<names.size();i++){
            String name=names.get(scroll+i);
            addRenderableWidget(Button.builder(Component.literal("Quitar"),b->{
                AtlasMinimapConfig.removeFriend(name);rebuildWidgets();
            }).bounds(px+pw-14-64,listTop+i*ROW+1,64,18).build());
        }
        addRenderableWidget(Button.builder(Component.literal("‹  Volver"),b->back()).bounds(px+12,py+ph-27,96,20).build());
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(px,py,px+pw,py+ph,AtlasSettingsPageScreen.BG);
        g.outline(px,py,pw,ph,AtlasSettingsPageScreen.GOLD);
        g.fill(px+1,py+1,px+pw-1,py+44,AtlasSettingsPageScreen.HEADER);
        g.text(font,"CONFIGURACIÓN  ›  MARCADORES  ›  AMIGOS",px+14,py+11,AtlasSettingsPageScreen.GOLD,false);
        g.text(font,"Se resaltan en los mapas con su nombre.",px+14,py+26,AtlasSettingsPageScreen.MUTED,false);
        List<String> names=new ArrayList<>(AtlasMinimapConfig.friendNames);
        if(names.isEmpty())g.text(font,"Todavía no hay amigos en la lista.",px+16,listTop+6,AtlasSettingsPageScreen.MUTED,false);
        for(int i=0;i<visibleRows&&scroll+i<names.size();i++){
            int y=listTop+i*ROW;
            g.text(font,"• "+names.get(scroll+i),px+16,y+6,AtlasSettingsPageScreen.TEXT,false);
            g.horizontalLine(px+12,px+pw-12,y+ROW-1,AtlasSettingsPageScreen.LINE);
        }
        if(names.size()>visibleRows)
            g.text(font,(scroll+1)+"–"+Math.min(names.size(),scroll+visibleRows)+" de "+names.size(),
                    px+pw-90,py+ph-21,AtlasSettingsPageScreen.MUTED,false);
        super.extractRenderState(g,mouseX,mouseY,delta);
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        int max=Math.max(0,AtlasMinimapConfig.friendNames.size()-visibleRows);
        int next=Math.max(0,Math.min(max,scroll+(dy<0?1:-1)));
        if(next!=scroll){scroll=next;rebuildWidgets();return true;}
        return super.mouseScrolled(mx,my,dx,dy);
    }
    @Override public boolean keyPressed(KeyEvent ev){
        if(ev.key()==InputConstants.KEY_ESCAPE){back();return true;}
        if(getFocused() instanceof EditBox&&(ev.key()==InputConstants.KEY_RETURN||ev.key()==InputConstants.KEY_NUMPADENTER)){add();return true;}
        return super.keyPressed(ev);
    }
    @Override public boolean isPauseScreen(){return false;}
}
