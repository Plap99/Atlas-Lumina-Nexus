package com.radig.atlasluminanexus.client;

import java.util.Arrays;

/**
 * Motor "Realista" de ALN (1.2.0).
 *
 * Renderizado cenital con iluminacion fisica aproximada, 100% CPU y sin
 * acceso a chunks: usa solo las columnas ya guardadas por AtlasMinimapFineStore.
 *
 *  - Luz en espacio lineal (no sRGB): sol calido + cielo azulado + rebote.
 *  - Normales de superficie con filtro Sobel (laderas suaves, no escalones).
 *  - Sombras proyectadas suaves hacia el sureste (sol al noroeste, 38 grados).
 *  - Oclusion ambiental por horizonte: valles, pies de arbol y patios oscurecen.
 *  - Agua con absorcion Beer-Lambert: la costa deja ver el fondo, el mar
 *    profundo se vuelve azul oscuro, espuma suave en la orilla.
 *  - Cartografia antigua/gruesa (sin material ni agua) traducida a la misma
 *    paleta realista, para que el mapa no se vea "combinado".
 *  - Cache por columna: mover el jugador o girar el minimapa reutiliza la luz
 *    ya calculada; solo se calculan las columnas nuevas (equipos sin GPU).
 */
public final class AtlasRealisticTerrain {
    private AtlasRealisticTerrain() {}

    // ---------- Sol ----------
    private static final double SUN_ELEVATION = Math.toRadians(38.0);
    private static final double LH = Math.cos(SUN_ELEVATION) * Math.sqrt(0.5);
    private static final double LX = -LH, LZ = -LH, LY = Math.sin(SUN_ELEVATION);
    /** Caida de la sombra por paso diagonal (x-1,z-1): distancia sqrt(2). */
    private static final double SHADOW_DROP = Math.sqrt(2.0) * Math.tan(SUN_ELEVATION);

    private static final double SUN_R = 1.00, SUN_G = 0.95, SUN_B = 0.86, SUN_K = 0.80;
    private static final double SKY_R = 0.62, SKY_G = 0.74, SKY_B = 1.00, SKY_K = 0.30;
    private static final double BOUNCE = 0.05;
    /** AtlasBlockTextures.aerialTint aclara x255/218 los texeles teñidos; lo deshacemos. */
    private static final double TINT_CORRECTION = 218.0 / 255.0;

    // ---------- Conversion sRGB <-> lineal ----------
    private static final float[] TO_LINEAR = new float[256];
    private static final int LUT = 4096;
    private static final int[] TO_SRGB = new int[LUT + 1];
    static {
        for (int i = 0; i < 256; i++) {
            double c = i / 255.0;
            TO_LINEAR[i] = (float) (c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4));
        }
        for (int i = 0; i <= LUT; i++) {
            double c = i / (double) LUT;
            double s = c <= 0.0031308 ? c * 12.92 : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
            TO_SRGB[i] = (int) Math.round(Math.max(0, Math.min(1, s)) * 255);
        }
    }
    private static int srgb(double linear) {
        if (linear <= 0) return 0;
        if (linear >= 1) return 255;
        return TO_SRGB[(int) (linear * LUT + 0.5)];
    }

    // ---------- Cache de columnas crudas ----------
    private static final int TILE_SIZE = 1 << 15, TILE_MASK = TILE_SIZE - 1;
    private static final long[] TILE_KEYS = new long[TILE_SIZE];
    private static final long[] TILE_VALUES = new long[TILE_SIZE];

    // ---------- Cache de resultados por columna ----------
    // Valor: color final (zoom >= 1 bloque/pixel) o luz empaquetada (zoom cercano).
    private static final int SHADE_SIZE = 1 << 16, SHADE_MASK = SHADE_SIZE - 1;
    private static final long[] SHADE_KEYS = new long[SHADE_SIZE];
    private static final int[] SHADE_PROFILE = new int[SHADE_SIZE];
    private static final long[] SHADE_VALUES = new long[SHADE_SIZE];

    private static long cachedRevision = Long.MIN_VALUE;
    private static int cachedLayer = Integer.MIN_VALUE;
    private static long lastFlush, lastFullFlush;
    static { flushAll(); }

    private static void flushAll() {
        Arrays.fill(TILE_KEYS, Long.MIN_VALUE);
        Arrays.fill(SHADE_KEYS, Long.MIN_VALUE);
    }

    private static void validate() {
        long revision = AtlasMinimapFineStore.revision();
        int layer = AtlasMinimapFineStore.activeLayer();
        long now = System.nanoTime();
        if (layer != cachedLayer || cachedRevision == Long.MIN_VALUE) {
            flushAll();
        } else if (revision != cachedRevision) {
            // Mientras se explora, la revision cambia en cada tick. Vaciar el
            // cache a cada rato obligaria a recalcular TODO el minimapa; se
            // tolera hasta 1.5 s de luz desactualizada en bloques ya vistos.
            // Las columnas recien exploradas aparecen al instante (los ceros
            // nunca se guardan en cache).
            if (now - lastFlush < 1_500_000_000L) return;
            flushAll();
        } else if (now - lastFullFlush > 12_000_000_000L) {
            flushAll(); // cartografia gruesa y regiones recien abiertas
        } else {
            return;
        }
        cachedRevision = revision;
        cachedLayer = layer;
        lastFlush = lastFullFlush = now;
    }
    /** Vacia los caches, p. ej. al cambiar de mundo o dimension. */
    public static void invalidate() { cachedRevision = Long.MIN_VALUE; }

    private static long tile(int x, int z) {
        long key = ((long) x << 32) | (z & 0xffffffffL);
        int slot = (int) ((x * 0x9E3779B1L) ^ (z * 0x85EBCA77L) ^ ((x * 0x9E3779B1L) >>> 17)) & TILE_MASK;
        if (TILE_KEYS[slot] == key) return TILE_VALUES[slot];
        long value = AtlasMinimapFineStore.data(x, z);
        if (value != 0) { TILE_KEYS[slot] = key; TILE_VALUES[slot] = value; }
        return value;
    }
    private static int heightAt(int x, int z, int fallback) {
        int h = AtlasMinimapFineStore.height(tile(x, z));
        return h == Integer.MIN_VALUE ? fallback : h;
    }

    // ---------- Cartografia antigua / gruesa ----------
    /** Columna sin material registrado: viene de AtlasMinimapStore (2 bloques) o de un formato viejo. */
    private static boolean legacy(long p) {
        return p != 0 && ((p >>> 56) & 255) == 0 && !AtlasMinimapFineStore.water(p);
    }
    /** MapColor.WATER y variantes: azul dominante, sin verde ni rojo apreciables. */
    private static boolean waterColored(int c) {
        int r = (c >>> 16) & 255, g = (c >>> 8) & 255, b = c & 255;
        return b > 120 && b > r * 2.2 && b > g * 1.9;
    }
    private static int material(long p) {
        if (p == 0) return 0;
        if (AtlasMinimapFineStore.water(p)) return AtlasTerrainEngine.WATER;
        int m = (int) ((p >>> 56) & 255);
        if (m != 0) return m;
        int c = (int) p, r = (c >>> 16) & 255, g = (c >>> 8) & 255, b = c & 255;
        if (waterColored(c)) return AtlasTerrainEngine.WATER;
        if (g > 90 && r < 30 && b < 30) return AtlasTerrainEngine.LEAVES; // MapColor.PLANT
        if (r > 210 && g > 210 && b > 210) return AtlasTerrainEngine.SNOW;
        if (r > 200 && g > 190 && b > 110 && b < 190) return AtlasTerrainEngine.SAND;
        if (Math.abs(r - g) < 12 && Math.abs(g - b) < 12 && r < 160) return AtlasTerrainEngine.ROCK;
        return g > r * 1.17 && g > b * 1.12 ? AtlasTerrainEngine.GRASS
                : r > g * 1.35 && g > b * 1.08 ? AtlasTerrainEngine.SOIL : AtlasTerrainEngine.OTHER;
    }
    private static boolean isWater(long p) { return p != 0 && material(p) == AtlasTerrainEngine.WATER; }

    /** Profundidad registrada, o estimada por distancia a la costa en datos gruesos. */
    private static int waterDepth(int x, int z, long t) {
        int depth = AtlasMinimapFineStore.waterDepth(t);
        if (depth > 0) return depth;
        for (int r = 1; r <= 8; r++) {
            int step = r <= 4 ? r : r * 2 - 4;
            if (!isWater(tile(x + step, z)) && tile(x + step, z) != 0
                    || !isWater(tile(x - step, z)) && tile(x - step, z) != 0
                    || !isWater(tile(x, z + step)) && tile(x, z + step) != 0
                    || !isWater(tile(x, z - step)) && tile(x, z - step) != 0)
                return Math.max(1, (int) Math.round(step * 1.4));
        }
        return 16;
    }

    // ---------- Ruido suave (value noise), estable en coordenadas del mundo ----------
    private static int hash(int x, int z) {
        int v = x * 0x7feb352d ^ z * 0x846ca68b;
        v ^= v >>> 16; v *= 0x7feb352d; v ^= v >>> 15; v *= 0x846ca68b;
        return v ^ (v >>> 16);
    }
    private static double lattice(int x, int z) { return ((hash(x, z) >>> 8) & 0xFFFF) / 65535.0; }
    /** Ruido continuo en [0,1]. */
    static double noise(double x, double z) {
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        double fx = x - ix, fz = z - iz;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double a = lattice(ix, iz), b = lattice(ix + 1, iz);
        double c = lattice(ix, iz + 1), d = lattice(ix + 1, iz + 1);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    private static double clamp(double v, double lo, double hi) { return v < lo ? lo : v > hi ? hi : v; }

    // Resultado temporal (solo hilo de render).
    private static double outR, outG, outB;

    // ---------- Albedo ----------
    /** Albedo lineal de una columna de tierra en outR/G/B. */
    private static void albedo(int x, int z, double wx, double wz, double bpp, long tile, int material) {
        int base = (int) tile;
        if (legacy(tile)) {
            // Los MapColor son mucho mas saturados y claros que las texturas
            // reales. Se acercan a la paleta del modo fino y se suaviza el
            // escalonado de 2x2 bloques con los vecinos del mismo tipo.
            double r = TO_LINEAR[(base >>> 16) & 255], g = TO_LINEAR[(base >>> 8) & 255], b = TO_LINEAR[base & 255];
            int n = 1;
            int[] ox = {-1, 1, 0, 0}, oz = {0, 0, -1, 1};
            for (int i = 0; i < 4; i++) {
                long nt = tile(x + ox[i] * 2, z + oz[i] * 2);
                if (!legacy(nt) || material(nt) != material) continue;
                int c = (int) nt;
                r += TO_LINEAR[(c >>> 16) & 255] * 0.5; g += TO_LINEAR[(c >>> 8) & 255] * 0.5; b += TO_LINEAR[c & 255] * 0.5;
                n++;
            }
            double w = 1 + (n - 1) * 0.5;
            r /= w; g /= w; b /= w;
            double luma = r * 0.2126 + g * 0.7152 + b * 0.0722;
            double keep = material == AtlasTerrainEngine.GRASS ? 0.72 : material == AtlasTerrainEngine.LEAVES ? 0.80 : 0.75;
            double dim = material == AtlasTerrainEngine.SNOW || material == AtlasTerrainEngine.SAND ? 0.86
                    : material == AtlasTerrainEngine.GRASS ? 0.90 : material == AtlasTerrainEngine.LEAVES ? 1.0 : 0.75;
            outR = (luma + (r - luma) * keep) * dim;
            outG = (luma + (g - luma) * keep) * dim;
            outB = (luma + (b - luma) * keep) * dim;
            if (material == AtlasTerrainEngine.LEAVES) { outR *= 0.85; outB *= 0.85; }
            return;
        }
        String texture = AtlasMinimapFineStore.texture(x, z);
        int tint = AtlasMinimapFineStore.tint(x, z);
        int color = AtlasBlockTextures.aerialSample(texture, wx, wz, base, tint, material, bpp);
        if (color == 0) color = base | 0xFF000000;
        outR = TO_LINEAR[(color >>> 16) & 255];
        outG = TO_LINEAR[(color >>> 8) & 255];
        outB = TO_LINEAR[color & 255];
        if (tint != 0 && color != (base | 0xFF000000)) {
            // Con el tinte de bioma real la hierba de sabana o desierto se veia
            // mas clara que en el juego: devolvemos el brillo original.
            double k = TINT_CORRECTION * TINT_CORRECTION; // aprox. en lineal
            outR *= k; outG *= k; outB *= k;
        }
    }

    /**
     * Sombra proyectada suave. 1 = sol pleno, 0 = sombra completa.
     * Recorre la diagonal hacia el sol con paso creciente; la penumbra se
     * ensancha con la distancia como en una sombra real.
     */
    private static double sunVisibility(int x, int z, double surface, int step) {
        double shadow = 0;
        int distance = 0;
        for (int i = 1; i <= 22; i++) {
            distance += i <= 10 ? step : 2 * step;
            int h = AtlasMinimapFineStore.height(tile(x - distance, z - distance));
            if (h == Integer.MIN_VALUE) continue;
            double excess = h - (surface + distance * SHADOW_DROP) - 0.35;
            if (excess <= 0) continue;
            double softness = 0.7 + distance * 0.10;
            shadow = Math.max(shadow, clamp(excess / softness, 0, 1));
            if (shadow >= 1) break;
        }
        return 1 - shadow;
    }

    private static final int[] DX = {1, 1, 0, -1, -1, -1, 0, 1};
    private static final int[] DZ = {0, 1, 1, 1, 0, -1, -1, -1};

    /** Oclusion ambiental por horizonte en 8 direcciones y dos radios. */
    private static double ambientOcclusion(int x, int z, int h, int step) {
        double occlusion = 0;
        for (int i = 0; i < 8; i++) {
            for (int ring = 0; ring < 2; ring++) {
                int r = (ring == 0 ? 2 : 5) * step;
                double dist = (DX[i] != 0 && DZ[i] != 0) ? r * 1.414 : r;
                int hs = heightAt(x + DX[i] * r, z + DZ[i] * r, h);
                double rise = hs - h;
                if (rise > 0) occlusion += Math.min(1.0, rise / dist) * (ring == 0 ? 1.0 : 0.6);
            }
        }
        return 1 - clamp(occlusion * 0.075, 0, 0.6);
    }

    /** Una columna visible de la escena. Cero significa "no explorado". */
    public static int sample(double wx, double wz, double blocksPerPixel, boolean smooth) {
        validate();
        int x = (int) Math.floor(wx), z = (int) Math.floor(wz);
        long t = tile(x, z);
        if (t == 0) return 0;
        int step = blocksPerPixel >= 6 ? 4 : blocksPerPixel >= 3 ? 2 : 1;
        int bucket = blocksPerPixel >= 2.5 ? 3 : blocksPerPixel >= 1.5 ? 2 : blocksPerPixel >= 1.0 ? 1 : 0;
        int profile = 1 + (step << 4 | bucket << 1 | (smooth ? 1 : 0));
        long key = ((long) x << 32) | (z & 0xffffffffL);
        int slot = (int) ((x * 0xC2B2AE35L) ^ (z * 0x27D4EB2FL) ^ (profile * 0x165667B1L)) & SHADE_MASK;
        boolean hit = SHADE_KEYS[slot] == key && SHADE_PROFILE[slot] == profile;
        if (hit && (SHADE_VALUES[slot] >>> 62) == 1) return (int) SHADE_VALUES[slot]; // color final
        int material = material(t);
        boolean water = material == AtlasTerrainEngine.WATER;
        if (water) {
            int color = shadeWater(x, z, t, step, blocksPerPixel);
            store(slot, key, profile, (1L << 62) | (color & 0xffffffffL));
            return color;
        }

        // ----- Albedo (lineal) -----
        boolean constant = bucket > 0; // a esta escala la textura no varia dentro del bloque
        double ax = constant ? x + 0.5 : wx, az = constant ? z + 0.5 : wz;
        albedo(x, z, ax, az, blocksPerPixel, t, material);
        double ar = outR, ag = outG, ab = outB;
        if (smooth && blocksPerPixel >= 2.5) {
            double o = blocksPerPixel * 0.3;
            int[] ox = {-1, 1, -1, 1}, oz = {-1, -1, 1, 1};
            double sr = ar * 2, sg = ag * 2, sb = ab * 2; int n = 2;
            for (int i = 0; i < 4; i++) {
                double sx = ax + ox[i] * o, sz = az + oz[i] * o;
                int tx = (int) Math.floor(sx), tz = (int) Math.floor(sz);
                long nt = tile(tx, tz);
                if (nt == 0) continue;
                int nm = material(nt);
                if (nm == AtlasTerrainEngine.WATER) continue;
                albedo(tx, tz, sx, sz, blocksPerPixel, nt, nm);
                sr += outR; sg += outG; sb += outB; n++;
            }
            ar = sr / n; ag = sg / n; ab = sb / n;
        }
        // Variacion natural: praderas con manchas amplias, copas con volumen.
        double v = 1.0;
        if (material == AtlasTerrainEngine.GRASS) {
            v = 0.92 + 0.10 * noise(x / 14.0, z / 14.0) + 0.05 * noise(x / 4.3 + 31, z / 4.3 + 17);
        } else if (material == AtlasTerrainEngine.LEAVES) {
            v = 0.74 + 0.20 * noise(x / 2.6 + 7, z / 2.6 + 3);
        } else if (material == AtlasTerrainEngine.SAND || material == AtlasTerrainEngine.SNOW) {
            v = 0.96 + 0.06 * noise(x / 9.0 + 51, z / 9.0 + 11);
        } else if (material == AtlasTerrainEngine.ROCK || material == AtlasTerrainEngine.ORE) {
            v = 0.92 + 0.12 * noise(x / 5.0 + 91, z / 5.0 + 41);
        }
        ar *= v; ag *= v; ab *= v;
        double saturation = material == AtlasTerrainEngine.GRASS || material == AtlasTerrainEngine.LEAVES ? 0.96 : 1.05;
        int h = AtlasMinimapFineStore.height(t);
        if (h == Integer.MIN_VALUE) {
            int color = finish(ar, ag, ab, saturation);
            store(slot, key, profile, (1L << 62) | (color & 0xffffffffL));
            return color;
        }

        // ----- Luz (cacheada por columna) -----
        double lr, lg, lb;
        if (hit) {
            long packed = SHADE_VALUES[slot];
            lr = (packed & 0xFFFFF) / 65536.0;
            lg = ((packed >>> 20) & 0xFFFFF) / 65536.0;
            lb = ((packed >>> 40) & 0xFFFFF) / 65536.0;
        } else {
            light(x, z, h, material, step);
            lr = outR; lg = outG; lb = outB;
        }

        if (constant) {
            int color = finish(ar * lr, ag * lg, ab * lb, saturation);
            store(slot, key, profile, (1L << 62) | (color & 0xffffffffL));
            return color;
        }
        if (!hit) {
            long packed = (long) Math.min(0xFFFFF, (int) (lr * 65536))
                    | (long) Math.min(0xFFFFF, (int) (lg * 65536)) << 20
                    | (long) Math.min(0xFFFFF, (int) (lb * 65536)) << 40;
            store(slot, key, profile, packed);
        }
        // ----- Bisel de bloque al acercar el zoom -----
        if (blocksPerPixel < 0.7) {
            int hW = heightAt(x - 1, z, h), hE = heightAt(x + 1, z, h);
            int hN = heightAt(x, z - 1, h), hS = heightAt(x, z + 1, h);
            double fx = wx - x, fz = wz - z;
            double edge = 0.13;
            double bevel = 0;
            if (fx < edge && hW < h) bevel += 0.10;
            if (fz < edge && hN < h) bevel += 0.10;
            if (fx > 1 - edge && hE < h) bevel -= 0.16;
            if (fz > 1 - edge && hS < h) bevel -= 0.16;
            if (fx > 1 - edge && hE > h + 1) bevel -= 0.10;
            if (fz > 1 - edge && hS > h + 1) bevel -= 0.10;
            double k = 1 + bevel;
            lr *= k; lg *= k; lb *= k;
        }
        return finish(ar * lr, ag * lg, ab * lb, saturation);
    }

    private static void store(int slot, long key, int profile, long value) {
        SHADE_KEYS[slot] = key;
        SHADE_PROFILE[slot] = profile;
        SHADE_VALUES[slot] = value;
    }

    /** Luz lineal incidente sobre una columna de tierra, en outR/G/B. */
    private static void light(int x, int z, int h, int material, int step) {
        int r = step;
        int hNW = heightAt(x - r, z - r, h), hN = heightAt(x, z - r, h), hNE = heightAt(x + r, z - r, h);
        int hW = heightAt(x - r, z, h), hE = heightAt(x + r, z, h);
        int hSW = heightAt(x - r, z + r, h), hS = heightAt(x, z + r, h), hSE = heightAt(x + r, z + r, h);
        double gx = ((hNE + 2 * hE + hSE) - (hNW + 2 * hW + hSW)) / (8.0 * r);
        double gz = ((hSW + 2 * hS + hSE) - (hNW + 2 * hN + hNE)) / (8.0 * r);
        // Terreno natural: mezclar la pendiente fina con una de radio 3 para
        // que las terrazas de 1 bloque se lean como ladera y no como rayas.
        boolean natural = material == AtlasTerrainEngine.GRASS || material == AtlasTerrainEngine.SAND
                || material == AtlasTerrainEngine.SNOW || material == AtlasTerrainEngine.ROCK
                || material == AtlasTerrainEngine.SOIL || material == AtlasTerrainEngine.ORE
                || material == AtlasTerrainEngine.NETHER || material == AtlasTerrainEngine.SOUL;
        if (natural) {
            int R = 3 * step;
            double bx = (heightAt(x + R, z, h) - heightAt(x - R, z, h)) / (2.0 * R);
            double bz = (heightAt(x, z + R, h) - heightAt(x, z - R, h)) / (2.0 * R);
            gx = gx * 0.35 + bx * 0.65;
            gz = gz * 0.35 + bz * 0.65;
        }
        // El follaje es irregular: pendiente suavizada para que la copa se lea redonda.
        if (material == AtlasTerrainEngine.LEAVES) { gx *= 0.55; gz *= 0.55; }
        gx = clamp(gx, -2.8, 2.8);
        gz = clamp(gz, -2.8, 2.8);
        double nx = -gx, ny = 1, nz = -gz;
        double len = Math.sqrt(nx * nx + ny * ny + nz * nz);
        nx /= len; ny /= len; nz /= len;

        double lr, lg, lb;
        if (AtlasMinimapFineStore.isLayered()) {
            // Bajo tierra no hay sol: luz difusa cenital y oclusion marcada.
            double ao = ambientOcclusion(x, z, h, step);
            double light = (0.50 + 0.50 * ny) * ao;
            double floor = clamp((hN + hS + hE + hW) / 4.0 - h, -4, 4);
            double k = light * (1 - floor * 0.03);
            lr = k * 1.02; lg = k * 0.97; lb = k * 0.90;
        } else {
            double ndl = Math.max(0, nx * LX + ny * LY + nz * LZ);
            double direct = ndl / LY;
            double visibility = sunVisibility(x, z, h, step);
            double ao = ambientOcclusion(x, z, h, step);
            double sky = SKY_K * ao * (0.5 + 0.5 * ny);
            double sun = SUN_K * direct * visibility;
            double bounce = BOUNCE * ao;
            lr = SUN_R * sun + SKY_R * sky + bounce;
            lg = SUN_G * sun + SKY_G * sky + bounce;
            lb = SUN_B * sun + SKY_B * sky + bounce;
            // Perspectiva aerea: lo alto se ve ligeramente mas claro y frio.
            double altitude = clamp((h - 64) / 140.0, -0.35, 0.8);
            double haze = 1 + altitude * 0.05;
            lr *= haze; lg *= haze; lb *= haze * (1 + Math.max(0, altitude) * 0.02);
        }
        outR = lr; outG = lg; outB = lb;
    }

    /**
     * Agua: fondo atenuado por la profundidad (Beer-Lambert), dispersion del
     * propio agua, reflejo del cielo, espuma de orilla y sombras de la costa.
     */
    private static int shadeWater(int x, int z, long tile, int step, double bpp) {
        boolean cave = AtlasMinimapFineStore.isLayered();
        boolean coarse = AtlasMinimapFineStore.waterDepth(tile) == 0;
        int depth = waterDepth(x, z, tile);
        int tint = AtlasMinimapFineStore.tint(x, z);
        if (tint == 0) tint = 0xFF3F76E4;
        double tr = TO_LINEAR[(tint >>> 16) & 255], tg = TO_LINEAR[(tint >>> 8) & 255], tb = TO_LINEAR[tint & 255];
        double sr = 0.010 + tr * 0.05, sg = 0.045 + tg * 0.12, sb = 0.080 + tb * 0.20;
        int floor = coarse ? 0 : AtlasMinimapFineStore.seabedColor(x, z);
        double fr, fg, fb;
        if (floor != 0) {
            fr = TO_LINEAR[(floor >>> 16) & 255]; fg = TO_LINEAR[(floor >>> 8) & 255]; fb = TO_LINEAR[floor & 255];
        } else if (depth <= 4) {
            fr = 0.42; fg = 0.38; fb = 0.25; // arena de orilla (datos gruesos)
        } else { fr = 0.18; fg = 0.17; fb = 0.12; }
        double path = depth * 2.0 - 1.0;
        double ttr = Math.exp(-0.42 * path), ttg = Math.exp(-0.10 * path), ttb = Math.exp(-0.065 * path);
        double r = fr * ttr * 0.85 + sr * (1 - ttr);
        double g = fg * ttg * 0.85 + sg * (1 - ttg);
        double b = fb * ttb * 0.85 + sb * (1 - ttb);
        double wave = noise(x / 5.5 + 13, z / 3.1 + 7) * 0.6 + noise(x / 2.1 + 3, z / 2.7 + 29) * 0.4;
        double ripple = 0.93 + wave * 0.14;
        r *= ripple; g *= ripple; b *= ripple;
        if (!cave) { r += 0.016; g += 0.024; b += 0.036; }
        // Espuma de orilla: tenue, y mas aun de lejos (no debe verse como contorno blanco).
        if (depth <= 2) {
            int land = 0;
            for (int i = 0; i < 8; i++) {
                long n = tile(x + DX[i], z + DZ[i]);
                if (n != 0 && !isWater(n)) land++;
            }
            if (land > 0) {
                double foam = Math.min(0.22, land * 0.045) * (depth == 1 ? 1.0 : 0.5);
                foam *= bpp < 0.7 ? 1.0 : bpp < 1.5 ? 0.55 : 0.30;
                foam *= 0.7 + 0.6 * noise(x / 1.7 + 5, z / 1.7 + 9);
                r += (0.62 - r) * foam; g += (0.68 - g) * foam; b += (0.70 - b) * foam;
            }
        }
        int h = AtlasMinimapFineStore.height(tile);
        if (!cave && h != Integer.MIN_VALUE) {
            double k = 0.55 + 0.45 * sunVisibility(x, z, h, step);
            r *= k; g *= k * 0.99 + 0.01; b *= k * 0.97 + 0.03;
        }
        return finish(r, g, b, 1.0);
    }

    /** Curva tonal suave (hombro tipo pelicula) + saturacion. */
    private static int finish(double r, double g, double b, double sat) {
        r = shoulder(r); g = shoulder(g); b = shoulder(b);
        double luma = r * 0.2126 + g * 0.7152 + b * 0.0722;
        r = luma + (r - luma) * sat;
        g = luma + (g - luma) * sat;
        b = luma + (b - luma) * sat;
        return 0xFF000000 | srgb(r) << 16 | srgb(g) << 8 | srgb(b);
    }
    private static double shoulder(double c) {
        if (c <= 0.80) return c;
        double e = c - 0.80;
        return 0.80 + e / (1 + e * 2.2);
    }
}
