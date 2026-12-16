package com.radig.atlasluminanexus.client;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

import static com.radig.atlasluminanexus.client.AtlasSettingsPageScreen.*;

/** Contenido de cada pagina de ajustes. Todas las opciones existentes, agrupadas por tema. */
public final class AtlasSettingsPages {
    private AtlasSettingsPages() {}

    static final String[] SHAPES={"Redondo","Cuadrado"};
    static final String[] SIZES={"Pequeño","Compacto","Mediano","Grande","Muy grande"};
    static final String[] ZOOMS={"Muy lejos","Lejos","Normal","Cerca","Muy cerca"};
    static final String[] SIDES={"Izquierda","Derecha"};
    static final String[] STYLES={"Cuerpo completo","Cabeza","Flecha","Punto"};
    static final String[] COLORS={"Dorado","Cian","Morado","Verde","Rojo","Blanco"};
    static final String[] LIGHT={"Siempre de día","Según la hora del mundo","Siempre de noche"};
    static final int[] DEATH_MINUTES={30,60,360,1440,-1};
    static final String[] DEATH_LABELS={"30 minutos","1 hora","6 horas","24 horas","Nunca"};
    static final int[] DEATH_LIMITS={1,3,5,10};

    /** Perfiles rapidos de calidad: {minimapa, mapa mundial}. */
    static final String[] PROFILES={"Rendimiento","Equilibrado","Realista"};
    private static final int[][] PROFILE_VALUES={
            {AtlasTerrainEngine.DETAILED,AtlasTerrainEngine.BALANCED},
            {AtlasTerrainEngine.BALANCED,AtlasTerrainEngine.REALISTIC},
            {AtlasTerrainEngine.REALISTIC,AtlasTerrainEngine.REALISTIC}};
    static int profile(){
        for(int i=0;i<PROFILE_VALUES.length;i++)
            if(AtlasMinimapConfig.terrainMinimap==PROFILE_VALUES[i][0]
                    &&AtlasMinimapConfig.terrainWorldMap==PROFILE_VALUES[i][1])return i;
        return -1;
    }
    static String profileName(){int p=profile();return p<0?"Personalizado":PROFILES[p];}
    private static void applyProfile(int p){
        AtlasMinimapConfig.terrainMinimap=PROFILE_VALUES[p][0];
        AtlasMinimapConfig.terrainWorldMap=PROFILE_VALUES[p][1];
        AtlasMinimapConfig.highDetail=true;
        AtlasMinimapConfig.smoothTerrain=true;
        AtlasMinimapRasterCache.invalidate();
    }
    private static String profileHelp(){
        return switch(profile()){
            case 0 -> "Ideal para equipos sin tarjeta de video.";
            case 1 -> "Minimapa ligero y mapa mundial realista.";
            case 2 -> "Sombras, relieve y agua realistas en ambos mapas.";
            default -> "Combinación elegida a mano en Avanzado.";
        };
    }

    /** La camara 3D solo existe en la version Fabric del mod. */
    static final boolean HAS_3D=classExists("com.radig.atlasluminanexus.client.Atlas3DMeshBuilder");
    private static boolean classExists(String name){
        try{Class.forName(name,false,AtlasSettingsPages.class.getClassLoader());return true;}
        catch(ClassNotFoundException|LinkageError ex){return false;}
    }

    private static int index(int[] values,int value){
        for(int i=0;i<values.length;i++)if(values[i]==value)return i;
        return 0;
    }
    private static boolean minimapOn(){return AtlasMinimapConfig.enabled;}

    public enum Page {
        MINIMAP("Minimapa","Forma, tamaño, posición y lo que se ve en la esquina de la pantalla."),
        WORLD_MAP("Mapa mundial","Cómo se abre y qué muestra el mapa completo (tecla M)."),
        QUALITY("Calidad y rendimiento","Elige un perfil; los detalles quedan en Avanzado."),
        MARKERS("Marcadores","Qué aparece en los mapas: jugadores, criaturas y waypoints."),
        PLAYER("Tu marcador","Cómo te ves tú en el minimapa y en el mapa mundial."),
        WAYPOINTS("Waypoints y muertes","Iconos en el mundo, puntos de muerte y respaldos."),
        LUMINA("Lumina Gate","Efectos del viaje a waypoints.");

        final String title,subtitle;
        Page(String title,String subtitle){this.title=title;this.subtitle=subtitle;}

        List<Row> rows(AtlasSettingsPageScreen screen){
            List<Row> r=new ArrayList<>();
            switch(this){
                case MINIMAP -> {
                    r.add(toggle("Mostrar minimapa","Apágalo si solo usas el mapa mundial.",
                            ()->AtlasMinimapConfig.enabled,()->AtlasMinimapConfig.enabled=!AtlasMinimapConfig.enabled));
                    r.add(header("Forma y posición"));
                    r.add(choice("Forma",null,SHAPES,()->AtlasMinimapConfig.round?0:1,
                            n->AtlasMinimapConfig.round=n==0).when(AtlasSettingsPages::minimapOn));
                    r.add(choice("Tamaño",null,SIZES,()->AtlasMinimapConfig.size,
                            n->AtlasMinimapConfig.size=n).when(AtlasSettingsPages::minimapOn));
                    r.add(choice("Esquina","Lado superior de la pantalla.",SIDES,()->AtlasMinimapConfig.left?0:1,
                            n->AtlasMinimapConfig.left=n==0).when(AtlasSettingsPages::minimapOn));
                    r.add(slider("Opacidad del fondo",null,30,100,1,()->AtlasMinimapConfig.opacity,
                            n->{AtlasMinimapConfig.opacity=n;AtlasMinimapConfig.save();},"%").when(AtlasSettingsPages::minimapOn));
                    r.add(header("Vista"));
                    r.add(choice("Zoom","Cuánto terreno abarca.",ZOOMS,()->AtlasMinimapConfig.zoom,
                            n->AtlasMinimapConfig.zoom=n).when(AtlasSettingsPages::minimapOn));
                    r.add(toggle("Girar con el jugador","Si está apagado, el norte siempre queda arriba.",
                            ()->AtlasMinimapConfig.rotate,()->AtlasMinimapConfig.rotate=!AtlasMinimapConfig.rotate).when(AtlasSettingsPages::minimapOn));
                    r.add(toggle("Indicador del norte",null,()->AtlasMinimapConfig.showNorth,
                            ()->AtlasMinimapConfig.showNorth=!AtlasMinimapConfig.showNorth).when(AtlasSettingsPages::minimapOn));
                    r.add(toggle("Coordenadas","Debajo del minimapa.",()->AtlasMinimapConfig.showCoordinates,
                            ()->AtlasMinimapConfig.showCoordinates=!AtlasMinimapConfig.showCoordinates).when(AtlasSettingsPages::minimapOn));
                    r.add(header("Decoración"));
                    r.add(toggle("Marco Lumina","Borde dorado alrededor del minimapa.",()->AtlasMinimapConfig.luminaFrame,
                            ()->AtlasMinimapConfig.luminaFrame=!AtlasMinimapConfig.luminaFrame).when(AtlasSettingsPages::minimapOn));
                    r.add(toggle("Etiqueta ALN",null,()->AtlasMinimapConfig.showBrand,
                            ()->AtlasMinimapConfig.showBrand=!AtlasMinimapConfig.showBrand).when(AtlasSettingsPages::minimapOn));
                    r.add(toggle("Cuadrícula en zonas sin explorar","Ayuda a ver hasta dónde has viajado.",
                            ()->AtlasMinimapConfig.showUnknownGrid,()->AtlasMinimapConfig.showUnknownGrid=!AtlasMinimapConfig.showUnknownGrid));
                }
                case WORLD_MAP -> {
                    if(HAS_3D)r.add(toggle("Abrir en vista 3D","El botón 3D/2D del mapa también la cambia.",
                            ()->AtlasMinimapConfig.worldMap3D,()->AtlasMinimapConfig.worldMap3D=!AtlasMinimapConfig.worldMap3D));
                    r.add(toggle("Mostrar entidades","Criaturas y jugadores cercanos en el mapa.",
                            ()->AtlasMinimapConfig.worldMapEntities,()->AtlasMinimapConfig.worldMapEntities=!AtlasMinimapConfig.worldMapEntities));
                    r.add(slider("Tamaño de iconos","Criaturas en ambos mapas.",3,10,1,()->AtlasMinimapConfig.entityIconSize,
                            n->{AtlasMinimapConfig.entityIconSize=n;AtlasMinimapConfig.save();}," px"));
                    r.add(info(()->"Calidad del terreno: perfil "+profileName()+" (ver Calidad y rendimiento)."));
                    if(!HAS_3D)r.add(info(()->"La cámara 3D está disponible solo en la versión Fabric."));
                }
                case QUALITY -> {
                    r.add(cycle("Perfil",profileHelp(),AtlasSettingsPages::profileName,
                            ()->applyProfile(Math.floorMod(profile()+1,PROFILES.length))));
                    r.add(choice("Luz de los mapas","Oscurece los mapas de noche.",LIGHT,
                            ()->AtlasMinimapConfig.mapLightMode,n->AtlasMinimapConfig.mapLightMode=n));
                    r.add(header("Avanzado"));
                    r.add(choice("Terreno del minimapa","Realista consume más CPU al explorar.",AtlasTerrainEngine.NAMES,
                            ()->AtlasMinimapConfig.terrainMinimap,n->{AtlasMinimapConfig.terrainMinimap=n;AtlasMinimapRasterCache.invalidate();}));
                    r.add(choice("Terreno del mapa mundial",null,AtlasTerrainEngine.NAMES,
                            ()->AtlasMinimapConfig.terrainWorldMap,n->AtlasMinimapConfig.terrainWorldMap=n));
                    r.add(toggle("Suavizado","Reduce el ruido de pixeles al alejar el zoom.",
                            ()->AtlasMinimapConfig.smoothTerrain,()->AtlasMinimapConfig.smoothTerrain=!AtlasMinimapConfig.smoothTerrain));
                    r.add(toggle("Alta definición","Un dato por bloque en vez de uno cada 2.",
                            ()->AtlasMinimapConfig.highDetail,()->AtlasMinimapConfig.highDetail=!AtlasMinimapConfig.highDetail));
                }
                case MARKERS -> {
                    r.add(header("Waypoints"));
                    r.add(toggle("Mostrar waypoints",null,()->AtlasMinimapConfig.waypoints,
                            ()->AtlasMinimapConfig.waypoints=!AtlasMinimapConfig.waypoints));
                    r.add(toggle("Nombres de waypoints",null,()->AtlasMinimapConfig.waypointLabels,
                            ()->AtlasMinimapConfig.waypointLabels=!AtlasMinimapConfig.waypointLabels).when(()->AtlasMinimapConfig.waypoints));
                    r.add(header("Jugadores"));
                    r.add(toggle("Otros jugadores",null,()->AtlasMinimapConfig.players,
                            ()->AtlasMinimapConfig.players=!AtlasMinimapConfig.players));
                    r.add(toggle("Resaltar amigos",null,()->AtlasMinimapConfig.friends,
                            ()->AtlasMinimapConfig.friends=!AtlasMinimapConfig.friends).when(()->AtlasMinimapConfig.players));
                    r.add(toggle("Nombres de amigos",null,()->AtlasMinimapConfig.showFriendNames,
                            ()->AtlasMinimapConfig.showFriendNames=!AtlasMinimapConfig.showFriendNames).when(()->AtlasMinimapConfig.players&&AtlasMinimapConfig.friends));
                    r.add(action("Lista de amigos",AtlasMinimapConfig.friendNames.size()+" guardados.","Editar…",
                            ()->Minecraft.getInstance().gui.setScreen(new AtlasFriendsScreen(()->new AtlasSettingsPageScreen(MARKERS,AtlasSettingsHubScreen::new)))));
                    r.add(header("Criaturas"));
                    r.add(toggle("Hostiles","Zombis, creepers, esqueletos…",()->AtlasMinimapConfig.mobs,
                            ()->AtlasMinimapConfig.mobs=!AtlasMinimapConfig.mobs));
                    r.add(toggle("Animales",null,()->AtlasMinimapConfig.animals,
                            ()->AtlasMinimapConfig.animals=!AtlasMinimapConfig.animals));
                    r.add(toggle("Aldeanos",null,()->AtlasMinimapConfig.villagers,
                            ()->AtlasMinimapConfig.villagers=!AtlasMinimapConfig.villagers));
                    r.add(slider("Tamaño de iconos",null,3,10,1,()->AtlasMinimapConfig.entityIconSize,
                            n->{AtlasMinimapConfig.entityIconSize=n;AtlasMinimapConfig.save();}," px"));
                }
                case PLAYER -> {
                    r.add(choice("Estilo",null,STYLES,()->AtlasMinimapConfig.playerMarkerStyle,n->{
                        AtlasMinimapConfig.playerMarkerStyle=n;AtlasMinimapConfig.animatedAvatar=n==0;}));
                    r.add(toggle("Mostrar equipo","Armadura y objeto en la mano.",()->AtlasMinimapConfig.playerShowEquipment,
                            ()->AtlasMinimapConfig.playerShowEquipment=!AtlasMinimapConfig.playerShowEquipment)
                            .onlyIf(()->AtlasMinimapConfig.playerMarkerStyle<2));
                    r.add(choice("Color",null,COLORS,()->AtlasMinimapConfig.playerMarkerColor,
                            n->AtlasMinimapConfig.playerMarkerColor=n)
                            .swatch(()->AtlasPlayerMarker.COLORS[Math.floorMod(AtlasMinimapConfig.playerMarkerColor,AtlasPlayerMarker.COLORS.length)])
                            .onlyIf(()->AtlasMinimapConfig.playerMarkerStyle>=2));
                    r.add(slider("Tamaño","Mínimo visible: cuerpo 10 px, cabeza 8 px.",1,28,1,()->AtlasMinimapConfig.playerMarkerSize,
                            n->{AtlasMinimapConfig.playerMarkerSize=n;AtlasMinimapConfig.save();}," px"));
                }
                case WAYPOINTS -> {
                    r.add(header("En el mundo"));
                    r.add(slider("Tamaño de iconos","Marcadores flotantes en pantalla.",4,16,1,AtlasDisplayConfig::iconSize,
                            AtlasDisplayConfig::setIconSize," px"));
                    r.add(slider("Tamaño del texto",null,30,150,5,AtlasDisplayConfig::textPercent,
                            AtlasDisplayConfig::setTextPercent,"%"));
                    r.add(header("Puntos de muerte"));
                    r.add(toggle("Crear un punto al morir",null,()->AtlasMinimapConfig.deathPointsEnabled,
                            ()->AtlasMinimapConfig.deathPointsEnabled=!AtlasMinimapConfig.deathPointsEnabled));
                    r.add(choice("Desaparecen tras","Tiempo real, aunque no estés jugando.",DEATH_LABELS,
                            ()->index(DEATH_MINUTES,AtlasMinimapConfig.deathPointMinutes),
                            n->AtlasMinimapConfig.deathPointMinutes=DEATH_MINUTES[n]).when(()->AtlasMinimapConfig.deathPointsEnabled));
                    r.add(choice("Máximo de puntos",null,new String[]{"1","3","5","10"},
                            ()->index(DEATH_LIMITS,AtlasMinimapConfig.deathPointLimit),
                            n->AtlasMinimapConfig.deathPointLimit=DEATH_LIMITS[n]).when(()->AtlasMinimapConfig.deathPointsEnabled));
                    r.add(info(()->"Usa «Conservar» en el Atlas para volver permanente un punto."));
                    r.add(header("Respaldo"));
                    r.add(action("Exportar waypoints","ZIP con fotos e iconos.","Exportar",()->{
                        try{screen.notice="Exportado: "+AtlasWaypointTransfer.exportCurrent(Minecraft.getInstance()).getFileName();}
                        catch(Exception ex){screen.notice="Error al exportar: "+ex.getMessage();}
                    }));
                    r.add(action("Importar waypoints","Omite duplicados idénticos.","Importar…",
                            ()->Minecraft.getInstance().gui.setScreen(new AtlasWaypointImportScreen())));
                    r.add(info(()->"Carpeta: config/atlasluminanexus/exports/"));
                }
                case LUMINA -> {
                    r.add(cycle("Teletransporte","Duración de la animación del viaje.",()->switch(LuminaGateConfig.mode()){
                        case FULL -> "Completo (~3 s)";
                        case FAST -> "Rápido (~0.5 s)";
                        case INSTANT -> "Instantáneo";
                    },LuminaGateConfig::nextMode));
                    r.add(cycle("Partículas",null,()->switch(LuminaGateConfig.density()){
                        case LOW -> "Pocas";
                        case NORMAL -> "Normales";
                        case HIGH -> "Muchas";
                    },LuminaGateConfig::nextDensity));
                    r.add(toggle("Sonido",null,LuminaGateConfig::sound,LuminaGateConfig::toggleSound));
                    r.add(toggle("Mensajes Lumina","Frases al salir y llegar.",LuminaGateConfig::messages,LuminaGateConfig::toggleMessages));
                    r.add(toggle("Avisos del juego","Mensajes vanilla del comando de viaje.",
                            LuminaGateConfig::showVanillaFeedback,LuminaGateConfig::toggleVanillaFeedback));
                    r.add(action("Probar sonido",null,"Reproducir",()->LuminaGateClient.playMagicSound(false)));
                    r.add(info(()->"Los permisos de viaje los decide el servidor."));
                }
            }
            return r;
        }

        /** Resumen corto del estado actual para la tarjeta del menu principal. */
        String summary(){
            return switch(this){
                case MINIMAP -> AtlasMinimapConfig.enabled
                        ?SHAPES[AtlasMinimapConfig.round?0:1]+" · "+SIZES[AtlasMinimapConfig.size]+" · "+SIDES[AtlasMinimapConfig.left?0:1]
                        :"Desactivado";
                case WORLD_MAP -> (HAS_3D&&AtlasMinimapConfig.worldMap3D?"Abre en 3D":"Abre en 2D")
                        +" · Entidades "+(AtlasMinimapConfig.worldMapEntities?"visibles":"ocultas");
                case QUALITY -> "Perfil: "+profileName();
                case MARKERS -> {
                    List<String> on=new ArrayList<>();
                    if(AtlasMinimapConfig.waypoints)on.add("waypoints");
                    if(AtlasMinimapConfig.players)on.add("jugadores");
                    if(AtlasMinimapConfig.mobs)on.add("hostiles");
                    if(AtlasMinimapConfig.animals)on.add("animales");
                    if(AtlasMinimapConfig.villagers)on.add("aldeanos");
                    String text=on.isEmpty()?"Nada visible":String.join(", ",on);
                    yield Character.toUpperCase(text.charAt(0))+text.substring(1);
                }
                case PLAYER -> STYLES[Math.floorMod(AtlasMinimapConfig.playerMarkerStyle,STYLES.length)]
                        +" · "+AtlasMinimapConfig.playerMarkerSize+" px";
                case WAYPOINTS -> "Puntos de muerte: "+(AtlasMinimapConfig.deathPointsEnabled
                        ?DEATH_LABELS[index(DEATH_MINUTES,AtlasMinimapConfig.deathPointMinutes)]:"no");
                case LUMINA -> "Viaje "+switch(LuminaGateConfig.mode()){
                    case FULL -> "completo";
                    case FAST -> "rápido";
                    case INSTANT -> "instantáneo";
                }+" · sonido "+(LuminaGateConfig.sound()?"sí":"no");
            };
        }
    }
}
