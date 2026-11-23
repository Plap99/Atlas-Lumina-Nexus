# Calidad del mapa: hallazgos y siguiente paso

## Qué hace Lumina hoy

- `AtlasBlockTextures` deriva el nombre de un PNG de bloque a partir del ID.
- Muestrea un píxel real de esa textura, con tinte aproximado del color
  registrado del mapa; si no encuentra PNG, utiliza el color base guardado.
- `AtlasTerrainEngine` agrega sombreado por altura, ruido, contacto y una
  coloración simplificada para agua y vegetación.

## Por qué todavía se ve menos fiel

1. El nombre de la textura superior se infiere, sin consultar siempre el
   modelo realmente horneado (`BakedModel`) y su orientación/variantes.
2. El tinte de pasto y hojas es aproximado; en condiciones complejas no usa
   el proveedor de `BlockColors` y el bioma de forma completa.
3. Un único píxel por bloque y ruido añadido pueden perder detalles finos.
4. El relieve, agua y sombras se combinan con el color base, dificultando
   ajustes de luz sin volver a procesar el terreno.
5. El Nether necesita una vista por capas según la altura del jugador para
   dejar de mostrar el techo de roca madre.

## Referencias técnicas públicas

- Velorise Simple Map (MIT): https://github.com/hungbbdzz/Simple-Map
  Documenta inspección de quads de `BakedModel`, tintes `BlockColors`,
  mapeo 3D de cuevas por bandas y un render optimizado con framebuffer.
- Xaero, registro de cambios de su World Map:
  https://www.minecraftforum.net/forums/mapping-and-modding-java-edition/minecraft-mods/2624027-xaeros-world-map-1-21-11-1-20-x-1-19-4-1-18-2-1-17
  Describe mejoras de sombreado por pendiente y mapas de luz.

## Ruta recomendada (no incluida en este parche)

1. Leer los `BakedModel` + sprites y los tintes de bioma para las caras
   visibles de cada `BlockState`, respetando paquetes de recursos activos.
2. Registrar y mantener caché de colores/alturas/microdetalles por chunk;
   invalidar la caché al cambiar paquete de texturas.
3. Separar los canales de color y luz, añadir sombras de relieve suaves.
4. Selección por capas en el Nether y en cuevas; distintas cachés por Y.
5. Comparar capturas de Xaero/Lumina a idéntico zoom y coordenadas.

No copiamos texturas ni código protegido de otros mods. La iluminación
de Día/Automático/Noche añadida aquí solo cambia la visualización.
