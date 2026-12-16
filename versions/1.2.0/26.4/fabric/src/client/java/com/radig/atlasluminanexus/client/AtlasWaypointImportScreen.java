package com.radig.atlasluminanexus.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import com.radig.atlasluminanexus.core.Waypoint;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Imports ALN backups or selected waypoints from an older CurseForge profile. */
public final class AtlasWaypointImportScreen extends Screen {
    private static final int ROW_HEIGHT = 18;
    private final boolean profileMode;
    private final boolean deleteMode;
    private final boolean waypointDetailMode;
    private final String initialPath;
    private final AtlasWaypointImportScreen sourceParent;
    private final ProfileSource lockedSource;
    private final Set<UUID> selectedWaypoints = new LinkedHashSet<>();
    private EditBox source;
    private Button selectAllButton;
    private Button addButton;
    private Button replaceButton;
    private Button deleteButton;
    private Button viewWaypointsButton;
    private boolean confirmDelete;
    private String status = "";
    private int left, top, panelWidth, panelHeight, listTop, listBottom, visibleRows, scrollOffset;
    private int selectedInstanceIndex, selectedWorldIndex;
    private UUID activePreviewId;
    private List<ProfileSource> profileSources = List.of();
    private List<ProfileWaypoint> currentWaypoints = List.of();

    public AtlasWaypointImportScreen() { this(false, "", false); }
    public AtlasWaypointImportScreen(boolean profileMode) { this(profileMode, "", false); }
    public AtlasWaypointImportScreen(boolean profileMode, boolean deleteMode) { this(profileMode, "", deleteMode); }

    private AtlasWaypointImportScreen(boolean profileMode, String initialPath, boolean deleteMode) {
        super(Component.literal(deleteMode ? "Atlas - Administrar waypoints" : "Atlas - Importar waypoints"));
        this.profileMode = profileMode && !deleteMode;
        this.deleteMode = deleteMode;
        this.waypointDetailMode = false;
        this.initialPath = initialPath == null ? "" : initialPath;
        this.sourceParent = null;
        this.lockedSource = null;
    }

    private AtlasWaypointImportScreen(AtlasWaypointImportScreen parent, ProfileSource selectedSource) {
        super(Component.literal("Atlas - Waypoints de la fuente"));
        this.profileMode = true;
        this.deleteMode = false;
        this.waypointDetailMode = true;
        this.initialPath = "";
        this.sourceParent = parent;
        this.lockedSource = selectedSource;
        this.profileSources = parent.profileSources;
        this.currentWaypoints = selectedSource.waypoints();
        this.activePreviewId = currentWaypoints.isEmpty() ? null : currentWaypoints.get(0).id();
        for (ProfileWaypoint waypoint : currentWaypoints) selectedWaypoints.add(waypoint.id());
    }

    @Override
    protected void init() {
        panelWidth = Math.min(700, width - 20);
        panelHeight = Math.min(430, height - 12);
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        int contentLeft = left + 18;
        int contentWidth = panelWidth - 36;
        int third = (contentWidth - 20) / 3;

        if (waypointDetailMode) {
            int thirdWidth = (contentWidth - 20) / 3;
            listTop = top + 70;
            int statusTop = top + panelHeight - 78;
            listBottom = statusTop - 7;
            visibleRows = Math.max(1, (listBottom - listTop) / ROW_HEIGHT);
            addButton = addRenderableWidget(Button.builder(Component.literal("Agregar seleccionados"), b -> apply(false))
                    .bounds(contentLeft, top + panelHeight - 55, thirdWidth, 21).build());
            replaceButton = addRenderableWidget(Button.builder(Component.literal("Reemplazar seleccionados"), b -> apply(true))
                    .bounds(contentLeft + thirdWidth + 10, top + panelHeight - 55, thirdWidth, 21).build());
            selectAllButton = addRenderableWidget(Button.builder(Component.literal("Quitar selección"), b -> toggleAll())
                    .bounds(contentLeft + 2 * (thirdWidth + 10), top + panelHeight - 55, thirdWidth, 21).build());
            addRenderableWidget(Button.builder(Component.literal("Volver a instancias y mundos"), b -> Minecraft.getInstance().gui.setScreen(sourceParent))
                    .bounds(contentLeft, top + panelHeight - 29, contentWidth, 20).build());
            refreshButtons();
            return;
        }

        addRenderableWidget(Button.builder(Component.literal("ZIP"), b -> switchMode(false))
                .bounds(contentLeft, top + 31, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("CurseForge"), b -> switchMode(true))
                .bounds(contentLeft + third + 10, top + 31, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Eliminar"), b -> switchDelete())
                .bounds(contentLeft + 2 * (third + 10), top + 31, third, 20).build());

        int half = (contentWidth - 10) / 2;
        if (deleteMode) {
            currentWaypoints = AtlasWaypointClient.all(Minecraft.getInstance()).stream()
                    .map(w -> new ProfileWaypoint(w.id(), w.name(), w.dimension(), w.x(), w.y(), w.z(), null)).toList();
            selectAllButton = addRenderableWidget(Button.builder(Component.literal("Seleccionar todos"), b -> toggleAll())
                    .bounds(contentLeft, top + 59, contentWidth, 20).build());
            listTop = top + 85;
            int statusTop = top + panelHeight - 78;
            listBottom = statusTop - 7;
            visibleRows = Math.max(1, (listBottom - listTop) / ROW_HEIGHT);
            deleteButton = addRenderableWidget(Button.builder(Component.literal("Eliminar seleccionados"), b -> deleteSelected())
                    .bounds(contentLeft, top + panelHeight - 55, contentWidth, 21).build());
            addRenderableWidget(Button.builder(Component.literal("Volver"), b -> Minecraft.getInstance().gui.setScreen(new AtlasMinimapSettingsScreen(4)))
                    .bounds(contentLeft, top + panelHeight - 29, contentWidth, 20).build());
            refreshButtons();
            return;
        }

        int browseWidth = profileMode ? 88 : 112;
        int detectWidth = profileMode ? 92 : 0;
        int gaps = profileMode ? 16 : 8;
        source = new EditBox(font, contentLeft, top + 68, contentWidth - browseWidth - detectWidth - gaps, 20,
                Component.literal(profileMode ? "Carpeta del perfil de CurseForge" : "Archivo ZIP de ALN"));
        source.setMaxLength(900);
        source.setHint(Component.literal(profileMode ? "Carpeta de la instancia anterior" : "Ruta del respaldo .zip"));
        source.setValue(initialPath);
        source.setResponder(value -> {
            if (profileMode) {
                Path candidate = resolveWaypointDirectory(safePath(value));
                if (candidate != null && Files.isDirectory(candidate)) scanProfile();
            }
        });
        addRenderableWidget(source);
        if (profileMode) {
            addRenderableWidget(Button.builder(Component.literal("Detectar"), b -> detectProfiles())
                    .bounds(contentLeft + contentWidth - browseWidth - detectWidth - 8, top + 68, detectWidth, 20).build());
        }
        addRenderableWidget(Button.builder(Component.literal(profileMode ? "Elegir" : "Buscar ZIP"), b -> browse())
                .bounds(contentLeft + contentWidth - browseWidth, top + 68, browseWidth, 20).build());

        if (profileMode) {
            addRenderableWidget(Button.builder(Component.literal("‹"), b -> moveInstance(-1))
                    .bounds(contentLeft, top + 98, 25, 19).build());
            addRenderableWidget(Button.builder(Component.literal("›"), b -> moveInstance(1))
                    .bounds(contentLeft + contentWidth - 25, top + 98, 25, 19).build());
            addRenderableWidget(Button.builder(Component.literal("‹"), b -> moveSource(-1))
                    .bounds(contentLeft, top + 126, 25, 19).build());
            addRenderableWidget(Button.builder(Component.literal("›"), b -> moveSource(1))
                    .bounds(contentLeft + contentWidth - 25, top + 126, 25, 19).build());
            viewWaypointsButton = addRenderableWidget(Button.builder(Component.literal("Ver waypoints"), b -> {
                ProfileSource selected = currentProfileSource();
                if (selected != null) Minecraft.getInstance().gui.setScreen(new AtlasWaypointImportScreen(this, selected));
            }).bounds(contentLeft, top + panelHeight - 55, contentWidth, 21).build());
            addRenderableWidget(Button.builder(Component.literal("Cancelar"), b -> Minecraft.getInstance().gui.setScreen(new AtlasMinimapSettingsScreen(4)))
                    .bounds(contentLeft, top + panelHeight - 29, contentWidth, 20).build());
            scanProfile();
            refreshButtons();
            return;
        } else {
            addRenderableWidget(Button.builder(Component.literal("Importar todos los waypoints del ZIP"), b -> { })
                    .bounds(contentLeft, top + 86, contentWidth, 19).build()).active = false;
        }

        listTop = top + (profileMode ? 170 : 111);
        int statusTop = top + panelHeight - 78;
        listBottom = statusTop - 7;
        visibleRows = Math.max(1, (listBottom - listTop) / ROW_HEIGHT);

        addButton = addRenderableWidget(Button.builder(Component.literal("Agregar seleccionados"), b -> apply(false))
                .bounds(contentLeft, top + panelHeight - 55, half, 21).build());
        replaceButton = addRenderableWidget(Button.builder(Component.literal("Reemplazar seleccionados"), b -> apply(true))
                .bounds(contentLeft + half + 10, top + panelHeight - 55, half, 21).build());
        addRenderableWidget(Button.builder(Component.literal("Cancelar"), b -> Minecraft.getInstance().gui.setScreen(new AtlasMinimapSettingsScreen(4)))
                .bounds(contentLeft, top + panelHeight - 29, contentWidth, 20).build());
        refreshButtons();

        if (!profileMode && initialPath.isBlank()) suggestLatestZip();
    }

    private void switchMode(boolean profile) {
        Minecraft.getInstance().gui.setScreen(new AtlasWaypointImportScreen(profile, source.getValue(), false));
    }

    private void switchDelete() {
        Minecraft.getInstance().gui.setScreen(new AtlasWaypointImportScreen(false, "", true));
    }

    private void browse() {
        Path initial = source.getValue().isBlank()
                ? Minecraft.getInstance().gameDirectory.toPath().getParent()
                : safePath(source.getValue());
        AtlasDirectoryPicker.pick(Minecraft.getInstance(), profileMode, initial, selected -> {
            if (selected == null) {
                status = "No se seleccionó ninguna ruta";
                return;
            }
            source.setValue(selected.toAbsolutePath().toString());
            status = "";
            if (profileMode) scanProfile();
        });
    }

    private void detectProfiles() {
        Path selected = safePath(source.getValue());
        if (selected == null || !Files.isDirectory(selected)) {
            Path game = Minecraft.getInstance().gameDirectory.toPath().toAbsolutePath().normalize();
            selected = game.getParent() == null ? game : game.getParent();
        }
        Path cursor = selected.toAbsolutePath().normalize();
        for (int i = 0; i < 8 && cursor != null; i++, cursor = cursor.getParent()) {
            if ("Instances".equalsIgnoreCase(String.valueOf(cursor.getFileName()))) {
                selected = cursor;
                break;
            }
        }
        source.setValue(selected.toAbsolutePath().normalize().toString());
        scanProfile();
    }

    private Path safePath(String value) {
        try { return Path.of(value.trim()); } catch (Exception ignored) { return null; }
    }

    private Path resolveWaypointDirectory(Path selected) {
        if (selected == null) return null;
        Path path = selected.toAbsolutePath().normalize();
        if ("waypoints".equalsIgnoreCase(String.valueOf(path.getFileName()))) return path;
        Path direct = path.resolve("config").resolve("atlasluminanexus").resolve("waypoints");
        if (Files.isDirectory(direct)) return direct;
        Path nested = path.resolve("atlasluminanexus").resolve("waypoints");
        if (Files.isDirectory(nested)) return nested;
        if ("config".equalsIgnoreCase(String.valueOf(path.getFileName()))) {
            Path fromConfig = path.resolve("atlasluminanexus").resolve("waypoints");
            if (Files.isDirectory(fromConfig)) return fromConfig;
        }
        return direct;
    }

    private void scanProfile() {
        List<Path> directories = findWaypointDirectories(safePath(source.getValue()));
        List<ProfileSource> found = new ArrayList<>();
        for (Path directory : directories) {
            try (var files = Files.list(directory)) {
                for (Path file : files.filter(Files::isRegularFile)
                        .filter(p -> p.getFileName().toString().matches("[a-fA-F0-9]{20}\\.json"))
                        .sorted().toList()) {
                    ProfileSource entry = inspect(file, directory);
                    if (entry != null && !entry.waypoints().isEmpty()) found.add(entry);
                }
            } catch (Exception exception) {
                status = "No pude leer la carpeta seleccionada: " + exception.getMessage();
            }
        }
        profileSources = found.stream().sorted(java.util.Comparator
                .comparing(ProfileSource::instanceName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(ProfileSource::worldName, String.CASE_INSENSITIVE_ORDER)).toList();
        selectedInstanceIndex = Math.max(0, Math.min(selectedInstanceIndex, instanceNames().size() - 1));
        selectedWorldIndex = 0;
        if (!profileSources.isEmpty()) {
            status = "";
            loadCurrentSource();
        } else {
            currentWaypoints = List.of();
            selectedWaypoints.clear();
            refreshButtons();
            if (!source.getValue().isBlank()) status = "No encontré waypoints. Elige el perfil 26.3 Fabric o la carpeta Instances";
        }
    }

    private List<Path> findWaypointDirectories(Path selected) {
        if (selected == null) return List.of();
        Path path = selected.toAbsolutePath().normalize();
        Set<Path> directories = new LinkedHashSet<>();
        Path direct = resolveWaypointDirectory(path);
        if (direct != null && Files.isDirectory(direct)) directories.add(direct);
        List<Path> roots = new ArrayList<>();
        roots.add(path);
        Path instances = path.resolve("Instances");
        if (Files.isDirectory(instances)) roots.add(instances);
        Path ancestor = path;
        for (int i = 0; i < 8 && ancestor != null; i++, ancestor = ancestor.getParent()) {
            if ("Instances".equalsIgnoreCase(String.valueOf(ancestor.getFileName()))) {
                roots.add(ancestor);
                break;
            }
        }
        for (Path root : roots) {
            try (var children = Files.list(root)) {
                for (Path child : children.filter(Files::isDirectory).toList()) {
                    Path candidate = resolveWaypointDirectory(child);
                    if (candidate != null && Files.isDirectory(candidate)) directories.add(candidate);
                }
            } catch (Exception ignored) { }
        }
        return List.copyOf(directories);
    }

    private ProfileSource inspect(Path file, Path directory) {
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            JsonArray points = root.getAsJsonArray("waypoints");
            if (points == null) return null;
            List<ProfileWaypoint> parsed = new ArrayList<>();
            for (JsonElement element : points) {
                try {
                    JsonObject point = element.getAsJsonObject();
                    UUID id = UUID.fromString(point.get("id").getAsString());
                    String hash = file.getFileName().toString().replaceFirst("\\.json$", "");
                    Path preview = directory.resolve("previews").resolve(hash).resolve(id + ".png");
                    parsed.add(new ProfileWaypoint(id,
                            point.get("name").getAsString(), point.get("dimension").getAsString(),
                            point.get("x").getAsDouble(), point.get("y").getAsDouble(), point.get("z").getAsDouble(),
                            Files.isRegularFile(preview) ? preview : null));
                } catch (RuntimeException ignored) { }
            }
            String instance = directory.getParent() != null && directory.getParent().getParent() != null
                    && directory.getParent().getParent().getParent() != null
                    ? directory.getParent().getParent().getParent().getFileName().toString() : "Perfil";
            String world = file.getFileName().toString().replaceFirst("\\.json$", "");
            Path profileRoot = directory.getParent().getParent().getParent();
            return new ProfileSource(file, List.copyOf(parsed), instance, resolveWorldName(profileRoot, world), world);
        } catch (Exception ignored) { return null; }
    }

    private String resolveWorldName(Path profileRoot, String hash) {
        Path serverFile = profileRoot.resolve("servers.dat");
        if (Files.isRegularFile(serverFile)) {
            try {
                CompoundTag root = NbtIo.readCompressed(serverFile, NbtAccounter.create(2_000_000));
                ListTag servers = root.getListOrEmpty("servers");
                for (int i = 0; i < servers.size(); i++) {
                    CompoundTag server = servers.getCompoundOrEmpty(i);
                    String ip = server.getStringOr("ip", "");
                    if (!ip.isBlank() && worldHash("server:" + ip).equals(hash))
                        return "Servidor: " + server.getStringOr("name", ip);
                }
            } catch (Exception ignored) { }
        }
        Path saves = profileRoot.resolve("saves");
        if (Files.isDirectory(saves)) {
            try (var worlds = Files.list(saves)) {
                for (Path world : worlds.filter(Files::isDirectory).limit(100).toList()) {
                    Path levelFile = world.resolve("level.dat");
                    if (!Files.isRegularFile(levelFile)) continue;
                    try {
                        CompoundTag level = NbtIo.readCompressed(levelFile, NbtAccounter.create(2_000_000));
                        String name = level.getCompoundOrEmpty("Data").getStringOr("LevelName", world.getFileName().toString());
                        if (worldHash("singleplayer:" + name).equals(hash)) return "Mundo: " + name;
                    } catch (Exception ignored) { }
                }
            } catch (Exception ignored) { }
        }
        return "Mundo o servidor #" + hash.substring(0, Math.min(6, hash.length()));
    }

    private static String worldHash(String identity) {
        try {
            byte[] hash = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return java.util.HexFormat.of().formatHex(hash).substring(0, 20);
        } catch (Exception exception) { return ""; }
    }

    private void loadCurrentSource() {
        List<ProfileSource> sources = currentInstanceSources();
        if (sources.isEmpty()) {
            currentWaypoints = List.of();
            selectedWaypoints.clear();
        } else {
            selectedWorldIndex = Math.max(0, Math.min(selectedWorldIndex, sources.size() - 1));
            currentWaypoints = sources.get(selectedWorldIndex).waypoints();
            activePreviewId = currentWaypoints.isEmpty() ? null : currentWaypoints.get(0).id();
            selectedWaypoints.clear();
            for (ProfileWaypoint waypoint : currentWaypoints) selectedWaypoints.add(waypoint.id());
        }
        scrollOffset = 0;
        refreshButtons();
    }

    private void refreshButtons() {
        if (viewWaypointsButton != null) {
            ProfileSource selected = currentProfileSource();
            viewWaypointsButton.active = selected != null;
            viewWaypointsButton.setMessage(Component.literal(selected == null ? "Selecciona un mundo o servidor"
                    : "Ver " + selected.waypoints().size() + " waypoints de esta fuente"));
        }
        if (selectAllButton != null) {
            boolean allSelected = !currentWaypoints.isEmpty() && selectedWaypoints.size() == currentWaypoints.size();
            selectAllButton.setMessage(Component.literal(allSelected ? "Quitar selección" : "Seleccionar todos"));
            selectAllButton.active = !currentWaypoints.isEmpty();
        }
        if (addButton != null) addButton.active = !profileMode || !selectedWaypoints.isEmpty();
        if (replaceButton != null) replaceButton.active = !profileMode || !selectedWaypoints.isEmpty();
        if (deleteButton != null) {
            deleteButton.active = !selectedWaypoints.isEmpty();
            deleteButton.setMessage(Component.literal(confirmDelete
                    ? "Confirmar eliminación (" + selectedWaypoints.size() + ")"
                    : "Eliminar seleccionados (" + selectedWaypoints.size() + ")"));
        }
    }

    private void toggleAll() {
        if (currentWaypoints.isEmpty()) return;
        confirmDelete = false;
        if (selectedWaypoints.size() == currentWaypoints.size()) selectedWaypoints.clear();
        else for (ProfileWaypoint waypoint : currentWaypoints) selectedWaypoints.add(waypoint.id());
        refreshButtons();
    }

    private void deleteSelected() {
        if (selectedWaypoints.isEmpty()) return;
        if (!confirmDelete) {
            confirmDelete = true;
            status = "Pulsa otra vez para eliminar estos " + selectedWaypoints.size() + " waypoints";
            refreshButtons();
            return;
        }
        try {
            int count = AtlasWaypointClient.deleteMany(Minecraft.getInstance(), Set.copyOf(selectedWaypoints));
            currentWaypoints = AtlasWaypointClient.all(Minecraft.getInstance()).stream()
                    .map(w -> new ProfileWaypoint(w.id(), w.name(), w.dimension(), w.x(), w.y(), w.z(), null)).toList();
            selectedWaypoints.clear();
            confirmDelete = false;
            scrollOffset = 0;
            status = "Eliminados " + count + " waypoints";
            refreshButtons();
        } catch (Exception exception) {
            confirmDelete = false;
            status = "No se pudieron eliminar: " + exception.getMessage();
            refreshButtons();
        }
    }

    private void moveSource(int delta) {
        List<ProfileSource> sources = currentInstanceSources();
        if (sources.isEmpty()) return;
        selectedWorldIndex = Math.floorMod(selectedWorldIndex + delta, sources.size());
        loadCurrentSource();
    }

    private void moveInstance(int delta) {
        List<String> names = instanceNames();
        if (names.isEmpty()) return;
        selectedInstanceIndex = Math.floorMod(selectedInstanceIndex + delta, names.size());
        selectedWorldIndex = 0;
        loadCurrentSource();
    }

    private List<String> instanceNames() {
        return profileSources.stream().map(ProfileSource::instanceName).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
    }

    private List<ProfileSource> currentInstanceSources() {
        List<String> names = instanceNames();
        if (names.isEmpty()) return List.of();
        String name = names.get(Math.max(0, Math.min(selectedInstanceIndex, names.size() - 1)));
        return profileSources.stream().filter(source -> source.instanceName().equals(name)).toList();
    }

    private ProfileSource currentProfileSource() {
        List<ProfileSource> sources = currentInstanceSources();
        return sources.isEmpty() ? null : sources.get(Math.max(0, Math.min(selectedWorldIndex, sources.size() - 1)));
    }

    private void suggestLatestZip() {
        Path folder = Minecraft.getInstance().gameDirectory.toPath().resolve("config/atlasluminanexus/exports");
        try (var list = Files.list(folder)) {
            list.filter(p -> p.toString().endsWith(".zip")).max((a, b) -> {
                try { return Files.getLastModifiedTime(a).compareTo(Files.getLastModifiedTime(b)); }
                catch (Exception ignored) { return 0; }
            }).ifPresent(p -> source.setValue(p.toAbsolutePath().toString()));
        } catch (Exception ignored) { }
    }

    private void apply(boolean replace) {
        try {
            if (profileMode) {
                if (profileSources.isEmpty()) { status = "Selecciona una carpeta de perfil con waypoints"; return; }
                if (selectedWaypoints.isEmpty()) { status = "Selecciona al menos un waypoint"; return; }
                ProfileSource selected = waypointDetailMode ? lockedSource : currentProfileSource();
                if (selected == null) { status = "Selecciona una fuente de waypoints"; return; }
                status = AtlasWaypointTransfer.importProfileFile(Minecraft.getInstance(),
                        selected.file(), Set.copyOf(selectedWaypoints), replace);
            } else {
                String path = source.getValue().trim();
                if (path.isEmpty()) { status = "Selecciona un ZIP de ALN"; return; }
                status = AtlasWaypointTransfer.importArchive(Minecraft.getInstance(), Path.of(path), replace);
            }
        } catch (Exception exception) {
            status = "Error: " + exception.getMessage();
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        int listWidth = waypointDetailMode ? panelWidth - 175 : panelWidth;
        if ((waypointDetailMode || deleteMode) && event.x() >= left + 14 && event.x() <= left + listWidth - 12
                && event.y() >= listTop && event.y() < listBottom) {
            int row = (int) ((event.y() - listTop) / ROW_HEIGHT);
            int index = scrollOffset + row;
            if (index >= 0 && index < currentWaypoints.size()) {
                UUID id = currentWaypoints.get(index).id();
                activePreviewId = id;
                if (!selectedWaypoints.remove(id)) selectedWaypoints.add(id);
                confirmDelete = false;
                refreshButtons();
                return true;
            }
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double deltaX, double deltaY) {
        int listWidth = waypointDetailMode ? panelWidth - 175 : panelWidth;
        if ((waypointDetailMode || deleteMode) && mouseX >= left + 14 && mouseX <= left + listWidth - 12
                && mouseY >= listTop && mouseY <= listBottom) {
            int max = Math.max(0, currentWaypoints.size() - visibleRows);
            scrollOffset = Math.max(0, Math.min(max, scrollOffset + (deltaY < 0 ? 3 : -3)));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, deltaX, deltaY);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics) {
        int contentLeft = left + 18;
        int contentWidth = panelWidth - 36;
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xFA0E1728);
        graphics.outline(left, top, panelWidth, panelHeight, 0xFFE0BA72);
        String title = deleteMode ? "ADMINISTRAR WAYPOINTS" : waypointDetailMode ? "WAYPOINTS DE LA FUENTE" : "IMPORTAR WAYPOINTS";
        graphics.text(font, title, contentLeft, top + 12, 0xFFE0BA72, false);
        if (waypointDetailMode) {
            String subtitle = lockedSource.instanceName() + " · " + lockedSource.worldName();
            graphics.text(font, fit(subtitle, contentWidth), contentLeft, top + 34, 0xFFB6AD99, false);
            graphics.text(font, currentWaypoints.size() + " waypoints · seleccionados " + selectedWaypoints.size(),
                    contentLeft, top + 61, 0xFFB6AD99, false);
        } else if (deleteMode) {
            graphics.text(font, "Selecciona waypoints para eliminarlos de este mundo", contentLeft, top + 51, 0xFFB6AD99, false);
            graphics.text(font, currentWaypoints.size() + " waypoints en este mundo · seleccionados " + selectedWaypoints.size(),
                    contentLeft, top + 70, 0xFFB6AD99, false);
        } else if (profileMode) {
            graphics.text(font, "Detecta instancias de CurseForge o elige una carpeta", contentLeft, top + 51, 0xFFB6AD99, false);
                List<String> names = instanceNames();
                ProfileSource sourceInfo = currentProfileSource();
                String instance = names.isEmpty() ? "Pulsa Detectar para buscar todas las versiones de CurseForge"
                        : "Instancia " + (selectedInstanceIndex + 1) + "/" + names.size() + " · " + names.get(selectedInstanceIndex);
                String world = sourceInfo == null ? "Selecciona una instancia con datos de waypoints"
                        : "Mundo/servidor " + (selectedWorldIndex + 1) + "/" + currentInstanceSources().size()
                        + " · " + sourceInfo.worldName() + " · " + currentWaypoints.size() + " waypoints";
                graphics.text(font, fit(instance, contentWidth - 44), contentLeft + 31, top + 101, 0xFFB6AD99, false);
                graphics.text(font, fit(world, contentWidth - 44), contentLeft + 31, top + 129, 0xFFB6AD99, false);
        } else {
            graphics.text(font, "Selecciona un respaldo ZIP de Atlas", contentLeft, top + 51, 0xFFB6AD99, false);
            graphics.text(font, "Todos los waypoints del ZIP se importarán.", contentLeft, top + 91, 0xFFB6AD99, false);
        }

        if (waypointDetailMode || deleteMode) {
            int rowsWidth = waypointDetailMode ? contentWidth - 157 : contentWidth;
            graphics.outline(contentLeft, listTop - 3, rowsWidth, Math.max(1, listBottom - listTop + 5), 0xFF725F42);
            int rows = Math.min(visibleRows, Math.max(0, currentWaypoints.size() - scrollOffset));
            for (int i = 0; i < rows; i++) {
                ProfileWaypoint waypoint = currentWaypoints.get(scrollOffset + i);
                int rowTop = listTop + i * ROW_HEIGHT;
                int rowBottom = rowTop + ROW_HEIGHT - 1;
                graphics.fill(contentLeft + 2, rowTop, contentLeft + rowsWidth - 2, rowBottom,
                        (i & 1) == 0 ? 0x66343B4A : 0x66434A58);
                int boxX = contentLeft + 7, boxY = rowTop + 4;
                graphics.outline(boxX, boxY, 10, 10, 0xFFD8C89E);
                if (selectedWaypoints.contains(waypoint.id())) {
                    graphics.fill(boxX + 2, boxY + 2, boxX + 8, boxY + 8, 0xFFE0BA72);
                    graphics.text(font, "✓", boxX + 1, boxY - 1, 0xFF172233, false);
                }
                String details = waypoint.name();
                graphics.text(font, fit(details, rowsWidth - 36), boxX + 17, rowTop + 4, 0xFFE9E2D2, false);
            }
            if (waypointDetailMode) drawWaypointPreview(graphics, contentLeft + rowsWidth + 12, listTop + 3, currentWaypoints);
            if (currentWaypoints.size() > visibleRows) {
                graphics.text(font, "Desplázate en la lista para ver más waypoints", contentLeft, listBottom + 1,
                        0xFFB6AD99, false);
            }
        }

        if (!status.isBlank()) {
            String shown = status.length() > 100 ? status.substring(0, 97) + "..." : status;
            graphics.text(font, shown, contentLeft, top + panelHeight - 76, 0xFFFFD46A, false);
        }
        super.extractRenderState(graphics);
    }

    private String fit(String value, int available) {
        String text = value == null ? "" : value;
        while (text.length() > 1 && font.width(text + "…") > available)
            text = text.substring(0, text.length() - 1);
        return font.width(text) <= available ? text : text + "…";
    }

    private void drawWaypointPreview(GuiGraphicsExtractor graphics, int x, int y, List<ProfileWaypoint> waypoints) {
        graphics.fill(x, y, x + 145, y + 112, 0x77343B4A);
        graphics.outline(x, y, 145, 112, 0xFF725F42);
        ProfileWaypoint selected = waypoints.stream().filter(w -> w.id().equals(activePreviewId)).findFirst().orElse(null);
        if (selected == null) {
            graphics.centeredText(font, "Sin waypoints", x + 72, y + 48, 0xFFB6AD99);
            return;
        }
        graphics.text(font, fit(selected.name(), 133), x + 6, y + 5, 0xFFE9E2D2, false);
        Identifier texture = selected.previewPath() == null ? null
                : AtlasPreviewClient.textureFromFile(Minecraft.getInstance(), selected.previewPath());
        if (texture != null) graphics.blit(texture, x + 6, y + 23, x + 139, y + 98, 0f, 1f, 0f, 1f);
        else graphics.centeredText(font, "Sin captura", x + 72, y + 54, 0xFFB6AD99);

    }

    private static String coord(double value) { return Long.toString(Math.round(value)); }
    private static String dimensionName(String dimension) {
        return switch (dimension) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "Nether";
            case "minecraft:the_end" -> "End";
            default -> dimension;
        };
    }

    @Override public boolean isPauseScreen() { return false; }

    private record ProfileSource(Path file, List<ProfileWaypoint> waypoints, String instanceName, String worldName, String worldId) { }
    private record ProfileWaypoint(UUID id, String name, String dimension, double x, double y, double z, Path previewPath) { }
}
