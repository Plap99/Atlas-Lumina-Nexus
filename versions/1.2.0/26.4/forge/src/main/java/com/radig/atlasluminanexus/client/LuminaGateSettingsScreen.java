package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Acceso directo desde el Atlas a la página Lumina Gate del nuevo menú (1.2.0). */
public final class LuminaGateSettingsScreen extends Screen {
    public LuminaGateSettingsScreen(){super(Component.literal("Lumina Gate - Efectos"));}
    @Override protected void init(){
        Minecraft.getInstance().gui.setScreen(new AtlasSettingsPageScreen(AtlasSettingsPages.Page.LUMINA,AtlasScreen::new));
    }
}
