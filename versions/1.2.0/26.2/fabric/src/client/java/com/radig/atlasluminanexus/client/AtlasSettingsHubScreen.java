package com.radig.atlasluminanexus.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Menu principal de configuracion (ALN 1.2.0). Cada tarjeta abre una pagina
 * tematica y muestra un resumen de como esta configurada ahora.
 */
public final class AtlasSettingsHubScreen extends Screen {
    private static final int GOLD=AtlasSettingsPageScreen.GOLD, TEXT=AtlasSettingsPageScreen.TEXT,
            MUTED=AtlasSettingsPageScreen.MUTED, BG=AtlasSettingsPageScreen.BG, HEADER=AtlasSettingsPageScreen.HEADER;
    private static final AtlasSettingsPages.Page[] ORDER={
            AtlasSettingsPages.Page.MINIMAP, AtlasSettingsPages.Page.WORLD_MAP,
            AtlasSettingsPages.Page.QUALITY, AtlasSettingsPages.Page.MARKERS,
            AtlasSettingsPages.Page.PLAYER, AtlasSettingsPages.Page.WAYPOINTS,
            AtlasSettingsPages.Page.LUMINA};
    private static final String[] GLYPHS={"◎","▦","✦","⚑","☺","✚","✧"};
    private record Card(AtlasSettingsPages.Page page,String glyph,Button button){}
    private final List<Card> cards=new ArrayList<>();
    private int px,py,pw,ph,cardH;

    public AtlasSettingsHubScreen(){super(Component.literal("Atlas - Configuración"));}

    @Override protected void init(){
        AtlasMinimapConfig.load();
        AtlasDisplayConfig.load();
        cards.clear();
        pw=Math.min(480,width-16);
        int rows=(ORDER.length+1)/2;
        int available=Math.min(height-12,320)-50-38;
        cardH=Math.max(26,Math.min(44,(available-(rows-1)*6)/rows));
        ph=50+rows*cardH+(rows-1)*6+38;
        px=(width-pw)/2;py=(height-ph)/2;
        int col=(pw-24-8)/2;
        for(int i=0;i<ORDER.length;i++){
            AtlasSettingsPages.Page page=ORDER[i];
            // La ultima tarjeta (impar) ocupa todo el ancho.
            boolean wide=i==ORDER.length-1&&ORDER.length%2==1;
            int bx=px+12+(wide?0:(i%2)*(col+8));
            int by=py+50+(i/2)*(cardH+6);
            Button b=addRenderableWidget(Button.builder(Component.empty(),btn->Minecraft.getInstance().gui.setScreen(
                    new AtlasSettingsPageScreen(page,AtlasSettingsHubScreen::new))).bounds(bx,by,wide?pw-24:col,cardH).build());
            cards.add(new Card(page,GLYPHS[i],b));
        }
        addRenderableWidget(Button.builder(Component.literal("‹  Volver al Atlas"),b->Minecraft.getInstance().gui.setScreen(new AtlasScreen()))
                .bounds(px+12,py+ph-28,130,20).build());
        addRenderableWidget(Button.builder(Component.literal("Cerrar"),b->Minecraft.getInstance().gui.setScreen(null))
                .bounds(px+pw-12-80,py+ph-28,80,20).build());
    }

    private String fit(String s,int available){
        if(font.width(s)<=available)return s;
        while(s.length()>1&&font.width(s+"…")>available)s=s.substring(0,s.length()-1);
        return s+"…";
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(px,py,px+pw,py+ph,BG);
        g.outline(px,py,pw,ph,GOLD);
        g.fill(px+1,py+1,px+pw-1,py+44,HEADER);
        g.text(font,"✦ ATLAS LUMINA NEXUS  ·  CONFIGURACIÓN",px+14,py+11,GOLD,false);
        g.text(font,"Elige qué quieres ajustar. Los cambios se guardan al momento.",px+14,py+26,MUTED,false);
        g.horizontalLine(px+10,px+pw-10,py+44,0xFF6E5C40);
        super.extractRenderState(g,mouseX,mouseY,delta);
        // Texto de las tarjetas encima de los botones vanilla.
        for(Card c:cards){
            Button b=c.button();
            boolean hover=b.isHovered();
            int tx=b.getX()+26;
            g.text(font,c.glyph(),b.getX()+9,b.getY()+(cardH>=36?9:(cardH-8)/2),GOLD,false);
            if(cardH>=36){
                g.text(font,c.page().title,tx,b.getY()+9,hover?0xFFFFFFFF:TEXT,false);
                g.text(font,fit(c.page().summary(),b.getWidth()-34),tx,b.getY()+23,hover?TEXT:MUTED,false);
            }else{
                g.text(font,c.page().title,tx,b.getY()+(cardH-8)/2,hover?0xFFFFFFFF:TEXT,false);
            }
        }
    }

    @Override public boolean keyPressed(KeyEvent ev){
        if(ev.key()==InputConstants.KEY_ESCAPE){Minecraft.getInstance().gui.setScreen(new AtlasScreen());return true;}
        if(ev.key()==InputConstants.KEY_M){Minecraft.getInstance().gui.setScreen(new AtlasWorldMapScreen());return true;}
        return super.keyPressed(ev);
    }
    @Override public boolean isPauseScreen(){return false;}
}
