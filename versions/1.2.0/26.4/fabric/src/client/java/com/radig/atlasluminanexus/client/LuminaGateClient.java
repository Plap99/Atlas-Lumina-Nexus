package com.radig.atlasluminanexus.client;

import com.radig.atlasluminanexus.core.Waypoint;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;

import java.util.Locale;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lumina Gate, cliente: partículas, sonido y comando vanilla autorizado.
 * Nunca mueve al jugador localmente ni concede protección de daño.
 */
public final class LuminaGateClient {
    private static final Pattern DIMENSION = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

    private static Journey journey;
    private static int arrivalTicks;
    private static int arrivalAge;
    private static UUID arrivalPlayer;
    // Confirmacion de teletransporte solicitada por ALN (cliente).
    private static int feedbackWindowTicks;
    private static double feedbackX, feedbackY, feedbackZ;

    private LuminaGateClient() { }

    private static final class Journey {
        final String command;
        final String dimension;
        final String name;
        final boolean emergency;
        final double x, y, z;
        int casting;
        int age;
        int waiting = -1;

        Journey(String command, String dimension, Waypoint waypoint, int casting, boolean emergency) {
            this.emergency = emergency;
            this.command = command;
            this.dimension = dimension;
            this.name = waypoint.name();
            this.x = center(waypoint.x());
            this.y = waypoint.y();
            this.z = center(waypoint.z());
            this.casting = casting;
        }
    }

    public static void start(Waypoint point) { start(point, false); }

    /** Solicita el viaje en este tick, sin animación. No bloquea daño ni evade permisos. */
    public static void startEmergency(Waypoint point) { start(point, true); }

    private static void start(Waypoint point, boolean emergency) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null || mc.player.connection == null) return;
        if (journey != null) {
            if (emergency) journey = null; // el rescate tiene prioridad sobre la animación
            else {
                info(mc, "Un portal ya se está formando.", ChatFormatting.YELLOW);
                return;
            }
        }
        String target = dimensionId(point.dimension());
        String here = dimensionId(mc.level.dimension().toString());
        if (target == null || here == null) {
            mc.gui.setScreen(null);
            info(mc, "Este destino no tiene una dimensión reconocida.", ChatFormatting.RED);
            return;
        }
        // 26.4 no expone el árbol de comandos del servidor en el listener del cliente.
        // El servidor sigue validando permisos al recibir el comando.
        String tp = "teleport";
        if (!Double.isFinite(point.x()) || !Double.isFinite(point.y()) || !Double.isFinite(point.z())) {
            mc.gui.setScreen(null);
            info(mc, "Las coordenadas del waypoint no son válidas.", ChatFormatting.RED);
            return;
        }
        if (target.equals(here) && Math.abs(mc.player.getX() - center(point.x())) < 0.8
                && Math.abs(mc.player.getY() - point.y()) < 1.4
                && Math.abs(mc.player.getZ() - center(point.z())) < 0.8) {
            mc.gui.setScreen(null);
            info(mc, "¡Ya estás en ese destino! El Nexo no necesita despertarse.", ChatFormatting.GOLD);
            return;
        }

        String coordinates = String.format(Locale.ROOT, "%.3f %.3f %.3f",
                center(point.x()), point.y(), center(point.z()));
        String command = target.equals(here) ? tp + " @s " + coordinates
                : "execute in " + target + " run " + tp + " @s " + coordinates;
        int cast = emergency ? 0 : switch (LuminaGateConfig.mode()) {
            case FULL -> 60;
            case FAST -> 9;
            case INSTANT -> 0;
        };
        journey = new Journey(command, target, point, cast, emergency);
        arrivalTicks = 0;
        mc.gui.setScreen(null);
        if (LuminaGateConfig.messages()) {
            info(mc, LuminaPhrases.starting(mc,point,emergency), ChatFormatting.LIGHT_PURPLE);
        }
        if (LuminaGateConfig.sound()) {
            playMagicSound(false);
        }
        if (cast == 0) sendCommand(mc);
    }

    /** Sonido local de Lumina Gate, independiente de la distancia al jugador. */
    public static void playMagicSound(boolean arrival) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.getSoundManager() == null) return;
        mc.getSoundManager().play(SimpleSoundInstance.forUI(
                BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.AMETHYST_BLOCK_CHIME),
                arrival ? 1.48f : 1.05f, 1.0f));
        mc.getSoundManager().play(SimpleSoundInstance.forUI(
                BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.ENCHANTMENT_TABLE_USE),
                arrival ? 1.3f : 0.95f, 0.55f));
    }

    /** Se llama una sola vez por tick cliente, desde el loader correspondiente. */
    public static void tick(Minecraft mc) {
        if (mc.level == null || mc.player == null) {
            journey = null;
            arrivalTicks = 0;
            arrivalPlayer = null;
            feedbackWindowTicks = 0;
            return;
        }
        if (feedbackWindowTicks > 0) feedbackWindowTicks--;
        if (journey != null) {
            Journey j = journey;
            if (j.casting > 0) {
                circle(mc, j.age++, LuminaGateConfig.mode() == LuminaGateConfig.Mode.FULL);
                j.casting--;
                if (j.casting == 0) { burst(mc); sendCommand(mc); }
            } else if (j.waiting >= 0) {
                j.waiting++;
                String current = dimensionId(mc.level.dimension().toString());
                boolean correctDimension = j.dimension.equals(current);
                boolean reached = correctDimension && j.waiting > 1
                        && Math.abs(mc.player.getX() - j.x) < 3.0
                        && Math.abs(mc.player.getY() - j.y) < 4.0
                        && Math.abs(mc.player.getZ() - j.z) < 3.0;
                if (reached) {
                    journey = null;
                    if (!j.emergency && LuminaGateConfig.mode() != LuminaGateConfig.Mode.INSTANT) {
                        arrivalTicks = LuminaGateConfig.mode() == LuminaGateConfig.Mode.FAST ? 8 : 28;
                        arrivalAge = 0;
                        arrivalPlayer = mc.player.getUUID();
                        burst(mc);
                    }
                    if (LuminaGateConfig.sound()) {
                        playMagicSound(true);
                    }
                    if (LuminaGateConfig.messages()) {
                        info(mc, LuminaPhrases.arrived(j.name,j.dimension), ChatFormatting.GOLD);
                    }
                } else if (j.waiting > 100) {
                    journey = null;
                    info(mc, "El portal no pudo completarse. Comprueba los permisos del servidor.", ChatFormatting.RED);
                }
            }
        }
        if (arrivalTicks > 0) {
            if (arrivalPlayer == null || arrivalPlayer.equals(mc.player.getUUID())) {
                circle(mc, arrivalAge++, false);
            }
            arrivalTicks--;
        }
    }

    private static void sendCommand(Minecraft mc) {
        if (journey == null) return;
        if (mc.player == null || mc.player.connection == null) {
            journey = null;
            return;
        }
        journey.waiting = 0;
        feedbackX = journey.x;
        feedbackY = journey.y;
        feedbackZ = journey.z;
        feedbackWindowTicks = 100;
        mc.player.connection.sendCommand(journey.command);
    }

    /**
     * Filtra la confirmacion de la posicion especifica que ALN acaba de solicitar.
     * No deshabilita comentarios ni mensajes ordinarios del servidor.
     */
    public static boolean shouldHideVanillaTeleportMessage(Component message) {
        if (LuminaGateConfig.showVanillaFeedback() || feedbackWindowTicks <= 0 || message == null) {
            return false;
        }
        if (message.getContents() instanceof TranslatableContents contents
                && "commands.teleport.success.location.single".equals(contents.getKey())) {
            Object[] args = contents.getArgs();
            if (args.length < 4) return false;
            try {
                double x = messageNumber(args[1]);
                double y = messageNumber(args[2]);
                double z = messageNumber(args[3]);
                boolean ownTrip = Math.abs(x - feedbackX) < 0.06
                        && Math.abs(y - feedbackY) < 0.06
                        && Math.abs(z - feedbackZ) < 0.06;
                if (ownTrip) feedbackWindowTicks = 0;
                return ownTrip;
            } catch (NumberFormatException ex) {
                return false;
            }
        }
        return false;
    }

    private static double messageNumber(Object value) {
        String number = value instanceof Component component ? component.getString() : String.valueOf(value);
        return Double.parseDouble(number);
    }

    // ---------------- Sello Lumina (1.2.0) ----------------
    // Particulas "glow" del juego: brillan solas (no dependen de la luz del
    // lugar), son pequeñas y permanecen quietas 10-40 ticks si nacen sin
    // velocidad. Asi el sello se ve fino y luminoso incluso bajo tierra.
    private static final ParticleOptions LINE_GOLD = ParticleTypes.WAX_ON;   // dorado
    private static final ParticleOptions LINE_LIGHT = ParticleTypes.WAX_OFF; // blanco rosado
    private static final ParticleOptions LINE_AZURE = ParticleTypes.SCRAPE;  // celeste
    private static final ParticleOptions SPARK = ParticleTypes.ELECTRIC_SPARK;

    /**
     * Sello magico de inspiracion "card captor", con diseño propio de ALN:
     * doble aro con runas, estrella de ocho puntas formada por dos cuadrados,
     * aro celeste interior que gira en sentido contrario, luces que suben,
     * petalos de cerezo y runas del encantamiento que convergen al centro.
     */
    private static void circle(Minecraft mc, int t, boolean full) {
        int interval = switch (LuminaGateConfig.density()) {
            case LOW -> 5;
            case NORMAL -> 4;
            case HIGH -> 3;
        };
        double spacing = switch (LuminaGateConfig.density()) {
            case LOW -> 0.14;
            case NORMAL -> 0.10;
            case HIGH -> 0.075;
        };
        double px = mc.player.getX(), py = mc.player.getY() + 0.06, pz = mc.player.getZ();
        boolean quick = !full || LuminaGateConfig.mode() == LuminaGateConfig.Mode.FAST;
        double reveal = Math.min(1.0, (t + 1) / (quick ? 5.0 : 16.0));
        double spin = t * 0.012;           // aros y runas: horario
        double counter = -t * 0.018;       // aro celeste interior: antihorario
        double breathe = 1.0 + 0.015 * Math.sin(t * 0.25);

        if (t % interval == 0) {
            double outer = 1.78 * breathe, band = 1.58 * breathe;
            // 1) Doble aro exterior dorado, trazado en sentido horario.
            arc(mc, px, py, pz, outer, spin, spin + 2 * Math.PI * reveal, LINE_GOLD, spacing);
            arc(mc, px, py, pz, band, -spin, -spin + 2 * Math.PI * reveal, LINE_GOLD, spacing * 1.15);
            // 2) Runas entre ambos aros: 24 marcas finas que giran con el sello.
            if (reveal > 0.25) {
                int marks = (int) Math.ceil(24 * Math.min(1, (reveal - .25) / .5));
                for (int i = 0; i < marks; i++) {
                    double a = spin + i * Math.PI / 12;
                    rune(mc, px, py, pz, a, (outer + band) / 2, i, spacing);
                }
            }
            // 3) Estrella de ocho puntas: dos cuadrados inscritos a 45 grados.
            if (reveal > 0.35) {
                double p = Math.min(1, (reveal - .35) / .45);
                double r = 1.42 * breathe;
                polygon(mc, px, py + .004, pz, r, 4, spin * .6, p, LINE_LIGHT, spacing);
                polygon(mc, px, py + .006, pz, r, 4, spin * .6 + Math.PI / 4, p, LINE_LIGHT, spacing);
            }
            // 4) Aro celeste interior con doce destellos y un nucleo.
            if (reveal > 0.55) {
                double r = .62 * breathe;
                arc(mc, px, py + .008, pz, r, counter, counter + 2 * Math.PI * Math.min(1, (reveal - .55) / .35),
                        LINE_AZURE, spacing);
                if (reveal >= 1.0) {
                    for (int i = 0; i < 12; i++) {
                        double a = counter + i * Math.PI / 6;
                        line(mc, px + Math.cos(a) * r, py + .009, pz + Math.sin(a) * r,
                                px + Math.cos(a) * (r + .14), pz + Math.sin(a) * (r + .14), LINE_GOLD, spacing);
                    }
                    arc(mc, px, py + .01, pz, .22 * breathe, 0, 2 * Math.PI, LINE_LIGHT, spacing);
                }
            }
        }

        // Luces que ascienden desde el borde (finas, no las esferas blancas grandes).
        int motes = switch (LuminaGateConfig.density()) {case LOW -> 1; case NORMAL -> 2; case HIGH -> 3;};
        if (t % 2 == 0) {
            for (int i = 0; i < motes; i++) {
                double a = t * .37 + i * 2.39996;
                double r = 1.62 + (java.util.concurrent.ThreadLocalRandom.current().nextDouble() - .5) * .25;
                // WAX_OFF: velocidad vertical = vy * 0.01 por tick.
                mc.level.addParticle(LINE_LIGHT, px + Math.cos(a) * r, py + .05, pz + Math.sin(a) * r,
                        0, 3.5 + java.util.concurrent.ThreadLocalRandom.current().nextDouble() * 2.5, 0);
            }
        }
        // Columna de luz suave alrededor del jugador durante la invocacion.
        if (full && t % 3 == 0) {
            double a = t * .5;
            mc.level.addParticle(LINE_GOLD, px + Math.cos(a) * .5, py + .1, pz + Math.sin(a) * .5, 0, 4.0, 0);
        }
        // Petalos de cerezo que caen sobre el sello.
        if (t % (full ? 5 : 7) == 0) {
            double a = java.util.concurrent.ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
            double r = .4 + java.util.concurrent.ThreadLocalRandom.current().nextDouble() * 1.5;
            mc.level.addParticle(ParticleTypes.CHERRY_LEAVES,
                    px + Math.cos(a) * r, py + 2.3 + java.util.concurrent.ThreadLocalRandom.current().nextDouble(), pz + Math.sin(a) * r, 0, 0, 0);
        }
        // Runas del encantamiento que viajan desde el aro hacia el centro.
        if (full && reveal >= 1.0 && t % 2 == 0) {
            double a = java.util.concurrent.ThreadLocalRandom.current().nextDouble() * Math.PI * 2;
            mc.level.addParticle(ParticleTypes.ENCHANT, px, py + .9, pz,
                    Math.cos(a) * 1.7, -.8, Math.sin(a) * 1.7);
        }
    }

    /** Destello final: anillo de chispas que se expande al abrirse el portal. */
    private static void burst(Minecraft mc) {
        double px = mc.player.getX(), py = mc.player.getY() + 0.1, pz = mc.player.getZ();
        int n = switch (LuminaGateConfig.density()) {case LOW -> 16; case NORMAL -> 28; case HIGH -> 40;};
        for (int i = 0; i < n; i++) {
            double a = i * 2 * Math.PI / n;
            mc.level.addParticle(SPARK, px + Math.cos(a) * .6, py, pz + Math.sin(a) * .6,
                    Math.cos(a) * .9, .05, Math.sin(a) * .9);
        }
        for (int i = 0; i < n / 2; i++) {
            double h = i * 0.12;
            mc.level.addParticle(LINE_LIGHT, px + (java.util.concurrent.ThreadLocalRandom.current().nextDouble() - .5) * .5, py + h,
                    pz + (java.util.concurrent.ThreadLocalRandom.current().nextDouble() - .5) * .5, 0, 6.0, 0);
        }
    }

    private static void arc(Minecraft mc, double x, double y, double z, double r,
                            double start, double end, ParticleOptions type, double spacing) {
        int count = Math.max(1, (int) Math.ceil(Math.abs(end - start) * r / spacing));
        for (int i = 0; i <= count; i++) {
            double a = start + (end - start) * i / count;
            emit(mc, x + r * Math.cos(a), y, z + r * Math.sin(a), type);
        }
    }

    private static void line(Minecraft mc, double x1, double y, double z1, double x2, double z2,
                             ParticleOptions type, double spacing) {
        double length = Math.hypot(x2 - x1, z2 - z1);
        int count = Math.max(1, (int) Math.ceil(length / spacing));
        for (int i = 0; i <= count; i++) {
            double u = (double) i / count;
            emit(mc, x1 + (x2 - x1) * u, y, z1 + (z2 - z1) * u, type);
        }
    }

    /** Poligono regular inscrito, revelado lado por lado. */
    private static void polygon(Minecraft mc, double x, double y, double z, double r, int sides,
                                double rotation, double progress, ParticleOptions type, double spacing) {
        double total = sides * progress;
        for (int i = 0; i < sides && i < total; i++) {
            double a = rotation + i * 2 * Math.PI / sides, b = rotation + (i + 1) * 2 * Math.PI / sides;
            double part = Math.min(1, total - i);
            double ex = Math.cos(a) * r + (Math.cos(b) - Math.cos(a)) * r * part;
            double ez = Math.sin(a) * r + (Math.sin(b) - Math.sin(a)) * r * part;
            line(mc, x + Math.cos(a) * r, y, z + Math.sin(a) * r, x + ex, z + ez, type, spacing);
        }
    }

    /** Runa propia: alterna punto, trazo radial y pequeño rombo. */
    private static void rune(Minecraft mc, double x, double y, double z, double a, double r, int kind,
                             double spacing) {
        double ca = Math.cos(a), sa = Math.sin(a);
        double cx = x + ca * r, cz = z + sa * r;
        switch (kind % 3) {
            case 0 -> emit(mc, cx, y + .005, cz, LINE_LIGHT);
            case 1 -> line(mc, cx - ca * .07, y + .005, cz - sa * .07, cx + ca * .07, cz + sa * .07, LINE_GOLD, spacing * .6);
            default -> {
                double t = .05;
                emit(mc, cx + ca * t, y + .005, cz + sa * t, LINE_AZURE);
                emit(mc, cx - ca * t, y + .005, cz - sa * t, LINE_AZURE);
                emit(mc, cx - sa * t, y + .005, cz + ca * t, LINE_AZURE);
                emit(mc, cx + sa * t, y + .005, cz - ca * t, LINE_AZURE);
            }
        }
    }

    private static void emit(Minecraft mc, double x, double y, double z, ParticleOptions type) {
        mc.level.addParticle(type, x, y, z, 0, 0, 0);
    }

    private static void info(Minecraft mc, String message, ChatFormatting color) {
        if (mc.player != null) {
            mc.player.sendSystemMessage(Component.literal("✦ [Lumina] " + message).withStyle(color));
        }
    }

    private static double center(double value) {
        return Math.abs(value - Math.rint(value)) < 0.00001 ? value + 0.5 : value;
    }

    /** Reconoce los ResourceKey serializados usados por el sistema de waypoints de 26.2. */
    private static String dimensionId(String value) {
        if (value == null) return null;
        Matcher m = DIMENSION.matcher(value.toLowerCase(Locale.ROOT));
        String id = null;
        while (m.find()) id = m.group();
        if (id != null && !id.equals("minecraft:dimension")) return id;
        return switch (value.toLowerCase(Locale.ROOT).trim()) {
            case "overworld" -> "minecraft:overworld";
            case "nether" -> "minecraft:the_nether";
            case "end" -> "minecraft:the_end";
            default -> null;
        };
    }
}
