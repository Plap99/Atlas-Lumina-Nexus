package com.radig.atlasluminanexus.client;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class KeyConflictHud {
    private static final float SCALE = 0.7f;
    private static final int ROW_SPACING = 16;
    private static final long EXIT_DURATION_NANOS = 1_200_000_000L;
    private static final Pattern NAMED_MODIFIERS = Pattern.compile("(?i)(?:(?:ctrl|control|alt|shift|f\\d+)_)+[a-z0-9]+$");
    private static final Pattern DISPLAYED_COMBINATION = Pattern.compile(
            "(?i)(?:^|[\\s(])((?:(?:ctrl|control|alt|shift|f\\d+)\\s*\\+\\s*)+)(?:[a-z0-9]+)?\\s*(?:[-—–:]|\\)|$)");
    private static final Map<String, List<KeyMapping>> SOURCES = new LinkedHashMap<>();
    private static final Map<String, Long> FIRST_SEEN = new LinkedHashMap<>();
    private static final Set<String> EXPIRED = new LinkedHashSet<>();
    private static final Map<String, Integer> NOTICE_MODES = new LinkedHashMap<>();

    private KeyConflictHud() { }

    /** Other Radig mods can register their key mappings here so one HUD owns all notices. */
    public static synchronized void registerExternal(String source, KeyMapping... watched) {
        if (source == null || source.isBlank()) return;
        List<KeyMapping> mappings = new ArrayList<>();
        if (watched != null) {
            for (KeyMapping mapping : watched) if (mapping != null) mappings.add(mapping);
        }
        if (mappings.equals(SOURCES.get(source))) return;
        SOURCES.put(source, List.copyOf(mappings));
    }

    /** Configures notices for integrations. Use 0 to hide, -1 for permanent, or seconds. */
    public static synchronized void configureNoticeMode(String source, int mode) {
        if (source == null || source.isBlank()) return;
        int normalized = mode == 0 || mode == -1 || mode == 3 || mode == 5 || mode == 10 || mode == 30 ? mode : 5;
        Integer previous = NOTICE_MODES.put(source, normalized);
        if (previous == null || previous != normalized) {
            FIRST_SEEN.clear();
            EXPIRED.clear();
        }
    }

    public static void render(GuiGraphicsExtractor graphics, Minecraft client, KeyMapping... watched) {
        if (client.player == null || client.gui.screen() != null || client.font == null) return;

        registerExternal("atlasluminanexus", watched);
        List<KeyMapping> sources;
        synchronized (KeyConflictHud.class) {
            sources = SOURCES.values().stream().flatMap(List::stream).toList();
        }
        if (sources.isEmpty() && watched != null) sources = List.of(watched);
        Set<String> conflicts = new LinkedHashSet<>();
        for (KeyMapping own : sources) {
            if (own == null || own.isUnbound()) continue;
            for (KeyMapping other : client.options.keyMappings) {
                if (other != null && other != own && !other.isUnbound() && sameBinding(own, other)) {
                    conflicts.add(own.getTranslatedKeyMessage().getString());
                    break;
                }
            }
        }
        long now = System.nanoTime();
        int mode;
        synchronized (KeyConflictHud.class) {
            mode = resolveNoticeMode();
            FIRST_SEEN.keySet().removeIf(key -> !conflicts.contains(key));
            for (String key : conflicts) {
            if (EXPIRED.contains(key)) continue;
                if (!FIRST_SEEN.containsKey(key) && !EXPIRED.contains(key)) FIRST_SEEN.put(key, now);
            }
        }
        if (conflicts.isEmpty() || mode == 0) return;

        long noticeLifetime = mode < 0 ? Long.MAX_VALUE : mode * 1_000_000_000L;

        int right = (int) (client.getWindow().getGuiScaledWidth() / SCALE) - 6;
        graphics.pose().pushMatrix();
        graphics.pose().scale(SCALE, SCALE);
        int row = 0;
        for (String key : conflicts) {
            if (EXPIRED.contains(key)) continue;
            long firstSeen;
            synchronized (KeyConflictHud.class) { firstSeen = FIRST_SEEN.getOrDefault(key, now); }
            long age = now - firstSeen;
            if (age >= noticeLifetime) {
                synchronized (KeyConflictHud.class) { EXPIRED.add(key); }
                continue;
            }
            Component text = Component.translatable("keyconflict.duplicate", key);
            int width = client.font.width(text) + 10;
            int y = 6 + row++ * ROW_SPACING;
            double exitProgress = Math.max(0.0, Math.min(1.0,
                    mode < 0 ? 0.0 : (double) (age - (noticeLifetime - Math.min(EXIT_DURATION_NANOS, noticeLifetime / 3)))
                            / Math.min(EXIT_DURATION_NANOS, noticeLifetime / 3)));
            int shift = (int) ((width + 12) * exitProgress);
            int alpha = (int) (255 * (1.0 - exitProgress));
            int x = right - width + shift;
            graphics.fill(x, y, right + shift, y + 12, (Math.min(0x99, alpha) << 24) | 0x00161A20);
            graphics.fill(x, y, x + 2, y + 12, (alpha << 24) | 0x00FFB347);
            graphics.text(client.font, text, x + 5, y + 2, (alpha << 24) | 0x00FFD58A);
        }
        graphics.pose().popMatrix();
    }

    private static boolean sameBinding(KeyMapping first, KeyMapping second) {
        return first.same(second) && bindingModifiers(first).equals(bindingModifiers(second));
    }

    private static int resolveNoticeMode() {
        Integer smartKeyMode = NOTICE_MODES.get("smartmendcraft");
        if (smartKeyMode != null) return smartKeyMode;
        return NOTICE_MODES.getOrDefault("recordcraft", 10);
    }

    private static Set<String> bindingModifiers(KeyMapping mapping) {
        String name = mapping.getName();
        if (name.startsWith("key.debug.") && !name.equals("key.debug.overlay") && !name.equals("key.debug.modifier")) {
            return Set.of("f3");
        }
        String translated = net.minecraft.network.chat.Component.translatable(name).getString();
        Matcher displayed = DISPLAYED_COMBINATION.matcher(translated);
        if (displayed.find()) return parseModifierPrefix(displayed.group(1));
        Matcher named = NAMED_MODIFIERS.matcher(mapping.getName());
        if (!named.find()) return Set.of();
        String[] parts = named.group().toLowerCase(Locale.ROOT).split("_");
        Set<String> modifiers = new TreeSet<>();
        for (int i = 0; i < parts.length - 1; i++) modifiers.add(parts[i].equals("control") ? "ctrl" : parts[i]);
        return Set.copyOf(modifiers);
    }

    private static Set<String> parseModifierPrefix(String combination) {
        String[] parts = combination.toLowerCase(Locale.ROOT).replace(" ", "").split("\\+");
        Set<String> modifiers = new TreeSet<>();
        for (int i = 0; i < parts.length - 1; i++) modifiers.add(parts[i].equals("control") ? "ctrl" : parts[i]);
        return Set.copyOf(modifiers);
    }
}
