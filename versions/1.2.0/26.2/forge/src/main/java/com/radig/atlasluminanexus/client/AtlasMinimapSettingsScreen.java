package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * Compatibilidad: la antigua pantalla de pestañas se sustituyó en 1.2.0 por
 * AtlasSettingsHubScreen y sus páginas. Cada pestaña vieja abre su página nueva.
 */
public final class AtlasMinimapSettingsScreen extends Screen {
    private final int tab;
    public AtlasMinimapSettingsScreen(){this(0);}
    public AtlasMinimapSettingsScreen(boolean markers){this(markers?1:0);}
    public AtlasMinimapSettingsScreen(int selectedTab){
        super(Component.literal("Atlas - Configuración"));
        tab=selectedTab;
    }
    @Override protected void init(){
        AtlasSettingsPages.Page page=switch(tab){
            case 1 -> AtlasSettingsPages.Page.MARKERS;
            case 2 -> AtlasSettingsPages.Page.PLAYER;
            case 3, 4 -> AtlasSettingsPages.Page.WAYPOINTS;
            default -> AtlasSettingsPages.Page.MINIMAP;
        };
        Minecraft.getInstance().gui.setScreen(new AtlasSettingsPageScreen(page,AtlasSettingsHubScreen::new));
    }
}
