package com.radig.atlasluminanexus.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Pagina de ajustes de ALN 1.2.0: una lista vertical de opciones, cada una con
 * su nombre, una explicacion corta y el control a la derecha. Desplazable con
 * la rueda del mouse. Las paginas se definen en AtlasSettingsPages.
 */
public final class AtlasSettingsPageScreen extends Screen {
    static final int GOLD=0xFFE3BF75, TEXT=0xFFE7DEC8, MUTED=0xFF9F978A, DIM=0xFF6B675F;
    static final int BG=0xF60D1422, HEADER=0xF2141E30, LINE=0x5539465C;
    private static final int CONTROL_H=20;

    // ---------------- Modelo de filas ----------------
    public abstract static class Row {
        final String label, help;
        BooleanSupplier enabled=()->true, shown=()->true;
        Row(String label,String help){this.label=label;this.help=help;}
        /** Desactiva la fila (en gris) mientras la condicion sea falsa. */
        public Row when(BooleanSupplier condition){enabled=condition;return this;}
        /** Oculta la fila mientras la condicion sea falsa. */
        public Row onlyIf(BooleanSupplier condition){shown=condition;return this;}
        int height(){return help==null||help.isEmpty()?24:32;}
    }
    public static final class Header extends Row {
        Header(String title){super(title,null);}
        @Override int height(){return 22;}
    }
    public static final class Info extends Row {
        final Supplier<String> text;
        Info(Supplier<String> text){super("",null);this.text=text;}
        @Override int height(){return 16;}
    }
    public static final class Toggle extends Row {
        final BooleanSupplier get; final Runnable flip;
        Toggle(String l,String h,BooleanSupplier get,Runnable flip){super(l,h);this.get=get;this.flip=flip;}
    }
    public static final class Choice extends Row {
        final Supplier<String> value; final Runnable next, previous;
        IntSupplier swatch;
        Choice(String l,String h,Supplier<String> value,Runnable next,Runnable previous){
            super(l,h);this.value=value;this.next=next;this.previous=previous;
        }
        public Choice swatch(IntSupplier color){swatch=color;return this;}
    }
    public static final class Slider extends Row {
        final int min,max,step; final IntSupplier get; final IntConsumer set; final String suffix;
        Slider(String l,String h,int min,int max,int step,IntSupplier get,IntConsumer set,String suffix){
            super(l,h);this.min=min;this.max=max;this.step=step;this.get=get;this.set=set;this.suffix=suffix;
        }
    }
    public static final class Action extends Row {
        final String button; final Runnable run;
        Action(String l,String h,String button,Runnable run){super(l,h);this.button=button;this.run=run;}
    }

    // Fabricas cortas para AtlasSettingsPages.
    static Header header(String t){return new Header(t);}
    static Info info(Supplier<String> t){return new Info(t);}
    static Toggle toggle(String l,String h,BooleanSupplier g,Runnable f){return new Toggle(l,h,g,f);}
    static Choice choice(String l,String h,String[] names,IntSupplier get,IntConsumer set){
        int n=names.length;
        return new Choice(l,h,()->names[Math.floorMod(get.getAsInt(),n)],
                ()->set.accept(Math.floorMod(get.getAsInt()+1,n)),
                ()->set.accept(Math.floorMod(get.getAsInt()-1,n)));
    }
    static Choice cycle(String l,String h,Supplier<String> value,Runnable next){return new Choice(l,h,value,next,null);}
    static Slider slider(String l,String h,int min,int max,int step,IntSupplier g,IntConsumer s,String suffix){
        return new Slider(l,h,min,max,step,g,s,suffix);
    }
    static Action action(String l,String h,String b,Runnable r){return new Action(l,h,b,r);}

    // ---------------- Pantalla ----------------
    private record Placed(Row row,int y,Button main){}
    private final AtlasSettingsPages.Page page;
    private final Supplier<Screen> parent;
    private final List<Row> rows=new ArrayList<>();
    private final List<Placed> placed=new ArrayList<>();
    private int px,py,pw,ph,listTop,listBottom,controlX,controlW,content,scroll;
    String notice="";

    public AtlasSettingsPageScreen(AtlasSettingsPages.Page page,Supplier<Screen> parent){
        super(Component.literal("Atlas - "+page.title));
        this.page=page;this.parent=parent==null?AtlasSettingsHubScreen::new:parent;
    }

    private void changed(){AtlasMinimapConfig.save();rebuildWidgets();}
    void goBack(){Minecraft.getInstance().gui.setScreen(parent.get());}

    @Override protected void init(){
        AtlasMinimapConfig.load();
        AtlasDisplayConfig.load();
        rows.clear();placed.clear();
        rows.addAll(page.rows(this));
        pw=Math.min(500,width-16);ph=Math.min(height-12,340);
        px=(width-pw)/2;py=(height-ph)/2;
        listTop=py+50;listBottom=py+ph-34;
        controlW=Math.max(110,Math.min(176,pw/2-24));
        controlX=px+pw-16-controlW;
        content=0;
        for(Row r:rows)if(r.shown.getAsBoolean())content+=r.height();
        int viewport=listBottom-listTop;
        scroll=Math.max(0,Math.min(scroll,Math.max(0,content-viewport)));
        int y=listTop-scroll;
        for(Row r:rows){
            if(!r.shown.getAsBoolean())continue;
            int h=r.height();
            if(y>=listTop-1&&y+h<=listBottom+1)placed.add(new Placed(r,y,place(r,y,h)));
            y+=h;
        }
        addRenderableWidget(Button.builder(Component.literal("‹  Volver"),b->goBack())
                .bounds(px+12,py+ph-27,96,20).build());
        addRenderableWidget(Button.builder(Component.literal("Cerrar"),b->Minecraft.getInstance().gui.setScreen(null))
                .bounds(px+pw-12-80,py+ph-27,80,20).build());
    }

    private Button place(Row r,int y,int h){
        int cy=y+(h-CONTROL_H)/2;
        boolean on=r.enabled.getAsBoolean();
        Button main=null;
        if(r instanceof Toggle t){
            boolean value=t.get.getAsBoolean();
            Component label=value
                    ?Component.literal("● Activado").withStyle(ChatFormatting.GREEN)
                    :Component.literal("○ Desactivado").withStyle(ChatFormatting.GRAY);
            main=addRenderableWidget(Button.builder(label,b->{t.flip.run();changed();})
                    .bounds(controlX,cy,controlW,CONTROL_H).build());
        }else if(r instanceof Choice c){
            int arrow=18;
            if(c.previous!=null){
                Button prev=addRenderableWidget(Button.builder(Component.literal("‹"),b->{c.previous.run();changed();})
                        .bounds(controlX,cy,arrow,CONTROL_H).build());
                prev.active=on;
                main=addRenderableWidget(Button.builder(Component.literal(c.value.get()),b->{c.next.run();changed();})
                        .bounds(controlX+arrow+2,cy,controlW-2*arrow-4,CONTROL_H).build());
                Button next=addRenderableWidget(Button.builder(Component.literal("›"),b->{c.next.run();changed();})
                        .bounds(controlX+controlW-arrow,cy,arrow,CONTROL_H).build());
                next.active=on;
            }else{
                main=addRenderableWidget(Button.builder(Component.literal(c.value.get()+"  ›"),b->{c.next.run();changed();})
                        .bounds(controlX,cy,controlW,CONTROL_H).build());
            }
        }else if(r instanceof Slider s){
            AtlasRangeSlider slider=addRenderableWidget(new AtlasRangeSlider(controlX,cy,controlW,CONTROL_H,
                    "",s.min,s.max,s.step,s.get.getAsInt(),s.suffix,s.set));
            slider.active=on;
        }else if(r instanceof Action a){
            main=addRenderableWidget(Button.builder(Component.literal(a.button),b->{a.run.run();rebuildWidgets();})
                    .bounds(controlX,cy,controlW,CONTROL_H).build());
        }
        if(main!=null)main.active=on;
        return main;
    }

    private String fit(String s,int available){
        if(s==null)return "";
        if(font.width(s)<=available)return s;
        while(s.length()>1&&font.width(s+"…")>available)s=s.substring(0,s.length()-1);
        return s+"…";
    }

    @Override public void extractRenderState(GuiGraphicsExtractor g,int mouseX,int mouseY,float delta){
        g.fill(px,py,px+pw,py+ph,BG);
        g.outline(px,py,pw,ph,GOLD);
        g.fill(px+1,py+1,px+pw-1,py+44,HEADER);
        g.text(font,"CONFIGURACIÓN  ›  "+page.title.toUpperCase(),px+14,py+11,GOLD,false);
        g.text(font,fit(page.subtitle,pw-28),px+14,py+26,MUTED,false);
        g.horizontalLine(px+10,px+pw-10,py+44,0xFF6E5C40);
        int labelWidth=controlX-px-28;
        for(Placed p:placed){
            Row r=p.row();
            boolean on=r.enabled.getAsBoolean();
            if(r instanceof Header){
                g.text(font,r.label.toUpperCase(),px+14,p.y()+9,GOLD,false);
                g.horizontalLine(px+14+font.width(r.label.toUpperCase())+6,px+pw-14,p.y()+13,0x66E3BF75);
                continue;
            }
            if(r instanceof Info i){
                g.text(font,fit(i.text.get(),pw-32),px+16,p.y()+4,MUTED,false);
                continue;
            }
            boolean hasHelp=r.help!=null&&!r.help.isEmpty();
            g.text(font,fit(r.label,labelWidth),px+16,p.y()+(hasHelp?6:8),on?TEXT:DIM,false);
            if(hasHelp)g.text(font,fit(r.help,labelWidth),px+16,p.y()+18,on?MUTED:DIM,false);
            g.horizontalLine(px+12,px+pw-12,p.y()+r.height()-1,LINE);
        }
        if(content>listBottom-listTop){
            int track=listBottom-listTop;
            int thumb=Math.max(16,track*track/content);
            int off=(int)Math.round((track-thumb)*scroll/(double)(content-track));
            int sx=px+pw-7;
            g.fill(sx,listTop,sx+3,listBottom,0x44566B7B);
            g.fill(sx-1,listTop+off,sx+4,listTop+off+thumb,0xFFC5AB72);
        }
        if(!notice.isBlank())g.centeredText(font,fit(notice,pw-220),px+pw/2,py+ph-21,GOLD);
        super.extractRenderState(g,mouseX,mouseY,delta);
        // Muestras de color AL FINAL: los botones vanilla las taparian.
        for(Placed p:placed){
            if(p.row() instanceof Choice c&&c.swatch!=null&&p.main()!=null){
                Button b=p.main();
                int sx=b.getX()+6,sy=b.getY()+5;
                g.fill(sx,sy,sx+10,sy+10,c.swatch.getAsInt()|0xFF000000);
                g.outline(sx-1,sy-1,12,12,0xFF1B1B1B);
            }
        }
    }

    @Override public boolean mouseScrolled(double mx,double my,double dx,double dy){
        int max=Math.max(0,content-(listBottom-listTop));
        if(max>0){
            int next=Math.max(0,Math.min(max,scroll+(dy<0?26:-26)));
            if(next!=scroll){scroll=next;rebuildWidgets();}
            return true;
        }
        return super.mouseScrolled(mx,my,dx,dy);
    }

    @Override public boolean keyPressed(KeyEvent ev){
        if(ev.key()==InputConstants.KEY_ESCAPE){goBack();return true;}
        if(ev.key()==InputConstants.KEY_M){Minecraft.getInstance().gui.setScreen(new AtlasWorldMapScreen());return true;}
        return super.keyPressed(ev);
    }
    @Override public boolean isPauseScreen(){return false;}
}
