package com.fischmacro;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntBinaryOperator;
import java.util.stream.IntStream;

/** Finds the fish and control bar. left/right/y describe the middle line of the reel track. */
final class Reel {
    static final String[] RODS = {"Milk", "Normal", "Astraeus", "Black Fairy", "Santa", "Lemonade", "Pinion"};
    // Bar width as a fraction of the track, measured from screenshots.
    private static final float[] SIZES = {.57f, .52f, .74f, .57f, .50f};
    private float learned = SIZES[1];

    /** Returns {fish x, bar centre x, bar width}, or null if no reel is on screen. */
    int[] find(IntBinaryOperator pixel, int rod, int left, int right, int y) {
        int width = right - left;
        float s = width / 1009f; // the offsets below were measured on a 1009px track
        if (width < 100) return null;
        if (rod == 0) return milk(pixel, left, right, y);
        if ((rod == 2 || rod == 3) && !progressBar(pixel, rod, left, y, s)) return null;
        return rod == 6 ? pinion(pixel, left, right, y, s) : other(pixel, rod, left, right, y, s);
    }

    // Busy scenery can look like these two fish markers, so also require their progress bar.
    private static boolean progressBar(IntBinaryOperator pixel, int rod, int left, int y, float s) {
        for (int drop = -3; drop <= 3; drop++) {
            int row = y + Math.round(((rod == 2 ? 60 : 83) + drop) * s), hits = 0;
            for (int i = 0; i < 10; i++) {
                int c = pixel.applyAsInt(left + Math.round((255 + i * 55) * s), row);
                int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                if (rod == 2 ? b > 150 && b - g > 30 : dark(c, 50) && Math.abs(r - g) < 6 && Math.abs(g - b) < 6) hits++;
            }
            if (hits >= 8) return true;
        }
        return false;
    }

    /** Finds the reel on any screen shape from the little progress bar under it, which is always centred:
     *  a white fill, then a dark rest with a pale rim. Returns {left, right, y} of the track, or null. */
    static int[] track(IntBinaryOperator pixel, int w, int h) {
        int middle = w / 2;
        for (int row = (int) (h * .7f); row < h * .97f; row += 3) {
            int x = middle;
            while (x < middle + h * .3f && brightness(pixel.applyAsInt(x, row), false) > 140) x++; // the filled part
            int from = x;
            while (x < middle + h * .3f && dark(pixel.applyAsInt(x, row), 70)) x++;
            int half = x - middle;
            float s = half / 272f; // 1 on the screen everything else was measured on
            if (x - from < 12 || half < h * .09f || half > h * .27f || 1008 * s > w * .55f
                    || brightness(pixel.applyAsInt(x + 1, row), false) <= 90) continue; // the rim
            // The dark end must be a thin strip. The white end must be level with it, unless a bright
            // floor behind hides its shape.
            int[] end = strip(pixel, x - 6, row, s), start = strip(pixel, middle - half + 7, row, s);
            if (end == null || (start == null ? brightness(pixel.applyAsInt(middle - half + 7, row), false) <= 140
                    : Math.abs(end[0] - start[0]) > 4)) continue;
            return new int[] {middle - Math.round(504 * s), middle + Math.round(504 * s), end[0] - Math.round(75 * s)};
        }
        return null;
    }

    // {centre y} of the thin all-white or all-dark strip through this point, or null if there isn't one.
    private static int[] strip(IntBinaryOperator pixel, int x, int row, float s) {
        boolean white = brightness(pixel.applyAsInt(x, row), false) > 140;
        if (!white && !dark(pixel.applyAsInt(x, row), 70)) return null;
        int[] end = new int[2];
        for (int way = 0; way < 2; way++) {
            int d = 0, c;
            do c = pixel.applyAsInt(x, row + (way * 2 - 1) * ++d);
            while (d < 20 * s && (white ? brightness(c, false) > 140 : dark(c, 70)));
            end[way] = row + (way * 2 - 1) * d;
        }
        int height = end[1] - end[0];
        return height < 6 * s || height > 19 * s ? null : new int[] {(end[0] + end[1]) / 2};
    }

    /** Finds the SHAKE button by the shape of its thin ring, whatever is behind it. size is the ring radius as a fraction of screen height. */
    static int[] shake(IntBinaryOperator pixel, int w, int h, float size) {
        float radius = h * size;
        int[] dx = new int[48 * 5], dy = new int[48 * 5];
        for (int k = 0; k < 48; k++) // five points across the ring at each angle: outside, ring x3, inside
            for (int j = 0; j < 5; j++) {
                float d = radius + new int[] {-7, -1, 0, 1, 7}[j];
                dx[k * 5 + j] = (int) Math.round(d * Math.cos(k * Math.PI / 24));
                dy[k * 5 + j] = (int) Math.round(d * Math.sin(k * Math.PI / 24));
            }
        // Search rows on all CPU cores at once.
        // (IntStream.iterate would be neater, but Android 14 doesn't have this form of it.)
        int top = (int) (h * .1f), rows = ((int) Math.ceil(h * .8f - top) + 2) / 3;
        return IntStream.range(0, rows).parallel().mapToObj(i -> {
            int y = top + i * 3;
            for (int x = (int) (w * .1f); x < w * (y > h * .55f ? .78f : .9f); x += 3) // skip the cast button
                if (onRing(pixel, x, y, dx, dy, 6, 6) >= 6 && onRing(pixel, x, y, dx, dy, 1, 36) >= 36)
                    return new int[] {x, y};
            return null;
        }).filter(Objects::nonNull).findAny().orElse(null);
    }

    // Counts angles (every step-th) where the ring is brighter than just inside and outside it.
    private static int onRing(IntBinaryOperator pixel, int x, int y, int[] dx, int[] dy, int step, int needed) {
        int hits = 0;
        for (int k = 0, left = 48 / step; k < 48; k += step, left--) {
            if (hits + left < needed) break;
            int[] v = new int[5];
            for (int j = 0; j < 5; j++)
                v[j] = brightness(pixel.applyAsInt(x + dx[k * 5 + j], y + dy[k * 5 + j]), true);
            if (Math.max(v[1], Math.max(v[2], v[3])) - Math.max(v[0], v[4]) > 20) hits++;
        }
        return hits;
    }

    /** Black Fairy timing game: x of the marker on the knife, or -1 if the TAP box or marker isn't showing. */
    static int tapMarker(IntBinaryOperator pixel, int w, int h) {
        boolean wide = w > h * 1.7f; // folded and most phones lay this out differently
        float textY = wide ? .278f : .2035f, markerY = wide ? .439f : .6525f;
        int cream = 0, outline = 0;
        for (int x = (int) (w * .43f); x < w * .574f; x++) {
            int c = pixel.applyAsInt(x, (int) (h * textY)), r = c >> 16 & 255, b = c & 255;
            if (brightness(c, false) > 170 && r - b > 8 && r - b < 60) cream++;
            if (dark(c, 60)) outline++;
        }
        if (cream < w * (wide ? .01f : .02f) || outline < w * .006f) return -1;
        int run = 0;
        for (int x = (int) (w * .375f); x < w * .625f; x++) {
            int c = pixel.applyAsInt(x, (int) (h * markerY)), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            if (wide ? g > 60 && g - r > 6 && g - b > 12 : g > 90 && g - r > 10 && g - b > 25) run++;
            else {
                if (run >= w * .002f && run < w * .008f) return x - run / 2 - 1;
                run = 0;
            }
        }
        return -1;
    }

    /** How full Black Fairy's green progress bar is, from 0 to 1. */
    static float progress(IntBinaryOperator pixel, int left, int right, int y) {
        float s = (right - left) / 1009f;
        int from = left + Math.round(232 * s), to = left + Math.round(779 * s), best = 0;
        for (int dy = -5; dy <= 5; dy++) { // the green line is thin, so try a few rows
            int green = 0, row = y + Math.round((75 + dy) * s);
            for (int x = from; x < to; x++) {
                int c = pixel.applyAsInt(x, row), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                if (g - r > 15 && g - b > 10) green++;
            }
            best = Math.max(best, green);
        }
        return best / (float) (to - from);
    }

    /** True if "+X% Progress Speed" shows under Black Fairy's bar. No text or "-X%" gives false. */
    static boolean bonus(IntBinaryOperator pixel, int left, int right, int y) {
        float s = (right - left) / 1009f;
        int reach = Math.max(1, Math.round(4 * s)), hits = 0;
        for (int row = y + Math.round(99 * s); row < y + Math.round(139 * s); row++)
            for (int x = left + Math.round(373 * s); x < left + Math.round(633 * s); x++) {
                int c = pixel.applyAsInt(x, row), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                if (g - r <= 8 || g - b <= 5) continue;
                for (int dx = -reach; dx <= reach; dx++)
                    if (dark(pixel.applyAsInt(x + dx, row), 80)) { hits++; break; }
            }
        if (hits <= 100 * s * s) return false;
        // Both signs look alike in colour. The first letter's height tells them apart: a minus is flat.
        int top = Integer.MAX_VALUE, bottom = 0, end = left + Math.round(650 * s);
        for (int x = left + Math.round(360 * s); x < end; x++) {
            int found = 0, high = Integer.MAX_VALUE, low = 0;
            for (int row = y + Math.round(104 * s); row < y + Math.round(132 * s); row++)
                if (dark(pixel.applyAsInt(x, row), 60)) { high = Math.min(high, row); low = row; found++; }
            if (end == left + Math.round(650 * s)) {
                if (found < 2) continue;
                end = x + Math.round(8 * s); // the first letter starts here
            }
            if (found > 0) { top = Math.min(top, high); bottom = Math.max(bottom, low); }
        }
        return bottom - top > 8 * s;
    }

    // Pinion's Aria: a pale blue bar that stands taller than its track, and a cyan fish line above both.
    private static int[] pinion(IntBinaryOperator pixel, int left, int right, int y, float s) {
        int width = right - left, fish = -1, run = 0;
        for (int x = left; x <= right && fish < 0; x++) {
            int c = pixel.applyAsInt(x, y - Math.round(38 * s)), r = c >> 16 & 255, g = c >> 8 & 255;
            if (g > 170 && g - r > 60) run++;
            else {
                if (run >= 3 * s && run <= 24 * s) fish = x - run / 2 - 1;
                run = 0;
            }
        }
        if (fish < 0) return null;
        int start = -1, end = -1, best = 0, bestStart = 0;
        for (int x = left; x <= right; x++) {
            int c = pixel.applyAsInt(x, y - Math.round(28 * s)), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            boolean pale = r > 150 && g > 180 && b > 200, flash = r > 195 && b > 95 && r - b > 40; // flashes red
            if (!pale && !flash) continue;
            if (start < 0 || x - end > 35 * s) start = x; // bridge the fish line
            end = x;
            if (end - start > best) { best = end - start; bestStart = start; }
        }
        return best < width * .15f || best > width * .85f ? null : new int[] {fish, bestStart + best / 2, best};
    }

    private List<int[]> before = new ArrayList<>();
    private long glanced;
    private int[] falling;

    /** Pinion's Aria: {x, bottom y} of the lowest falling music note above the reel, or null. Only things
     *  that have moved down count, so white text like the name over your head is ignored. time is in ns. */
    int[] falling(IntBinaryOperator pixel, int left, int right, int y, int h, long time) {
        if (time - glanced < 40_000_000) return falling;
        float s = (right - left) / 1009f;
        List<int[]> notes = notes(pixel, left, right, y, h);
        falling = null;
        for (int[] note : notes) // lowest first
            for (int[] old : before)
                if (falling == null && Math.abs(note[0] - old[0]) < 30 * s && note[1] - old[1] > 18 * s
                        && note[1] - old[1] < 200 * s) falling = note;
        before = notes;
        glanced = time;
        return falling;
    }

    private static List<int[]> notes(IntBinaryOperator pixel, int left, int right, int y, int h) {
        float s = (right - left) / 1009f;
        int step = Math.max(2, Math.round(6 * s)), size = Math.round(48 * s);
        List<int[]> notes = new ArrayList<>();
        for (int row = y - Math.round(150 * s); row > h * .08f && notes.size() < 10; row -= step)
            search:
            for (int x = left; x <= right; x += step) {
                if (!white(pixel.applyAsInt(x, row))) continue;
                for (int[] n : notes)
                    if (Math.abs(x - n[0]) < size * 2 && n[1] - row < size * 2) continue search;
                int hits = 0, sum = 0; // a note is a whole cluster, not a speck
                for (int yy = row - size; yy <= row; yy += step)
                    for (int xx = x - size / 2; xx <= x + size; xx += step)
                        if (white(pixel.applyAsInt(xx, yy))) { hits++; sum += xx; }
                if (hits >= 5 && hits <= 75) notes.add(new int[] {sum / hits, row}); // a single note is thin
            }
        return notes;
    }

    private static boolean white(int c) {
        return (c >> 16 & 255) > 180 && (c >> 8 & 255) > 172 && (c & 255) > 225; // white to pale pink
    }

    private int[] other(IntBinaryOperator pixel, int rod, int left, int right, int y, float s) {
        int width = right - left, fish = -1, run = 0;
        for (int x = left + (rod == 3 ? Math.round(18 * s) : 0); x <= right && fish < 0; x++) {
            boolean match = isFish(pixel, rod, x, y, s);
            if (match) run++;
            else {
                if (run >= Math.max(1, (rod == 2 || rod == 3 || rod == 5 ? 2 : 5) * s - 1) && run <= 22 * s + 1) fish = x - run / 2 - 1;
                run = 0;
            }
        }
        if (fish < 0) return null;

        if (rod == 5) { // Lemonade: a yellow bar whose length we read directly
            int start = -1, end = -1, best = 0, bestStart = 0;
            for (int x = left; x <= right; x++) {
                int c = pixel.applyAsInt(x, y), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
                if (r <= 225 || g <= 175 || r - b <= 60) continue;
                if (start < 0 || x - end > 70 * s) start = x; // bridge the arrow and fish line
                end = x;
                if (end - start > best) { best = end - start; bestStart = start; }
            }
            return best < width * .25f || best > width * .9f ? null : new int[] {fish, bestStart + best / 2, best};
        }

        if (rod == 1) { // a normal bar is often solid white, which also tells us its width
            int start = -1, end = -1, best = 0, bestStart = 0;
            for (int x = left; x <= right; x++) {
                if (brightness(pixel.applyAsInt(x, y), false) <= 225) continue;
                if (start < 0 || x - end > 45 * s) start = x;
                end = x;
                if (end - start > best) { best = end - start; bestStart = start; }
            }
            if (best > width * .15f && best < width * .85f) {
                learned = best / (float) width;
                return new int[] {fish, bestStart + best / 2, best};
            }
        }

        // Otherwise find the two vertical edges that are one bar-width apart.
        int[] edge = new int[width + 1];
        int gap = Math.max(1, Math.round(3 * s)); // edge sample distance
        int[] rows = {-15, -11, -6, 2, 9, 15};
        for (int i = 0; i <= width; i++) {
            if (Math.abs(left + i - fish) < 16 * s) continue;
            int[] change = new int[rows.length];
            for (int r = 0; r < rows.length; r++) {
                int row = y + Math.round(rows[r] * s);
                change[r] = Math.abs(brightness(pixel.applyAsInt(left + i + gap, row), true)
                        - brightness(pixel.applyAsInt(left + i - gap, row), true));
            }
            java.util.Arrays.sort(change);
            edge[i] = change[2];
        }
        float size = rod == 1 ? learned : SIZES[rod];
        int best = 0, centre = 0, bar = 0;
        for (int w = (int) (width * (size - .02f)); w <= width * (size + .02f); w += gap)
            for (int i = 0; i + w <= width; i++) {
                int score = near(edge, i, gap) + near(edge, i + w, gap);
                if (score > best) { best = score; centre = left + i + w / 2; bar = w; }
            }
        return best < 45 ? null : new int[] {fish, centre, bar};
    }

    private static int near(int[] edge, int i, int gap) {
        int max = 0;
        for (int j = Math.max(0, i - gap); j <= Math.min(edge.length - 1, i + gap); j++) max = Math.max(max, edge[j]);
        return max;
    }

    private static int brightness(int c, boolean average) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return average ? (r + g + b) / 3 : Math.min(r, Math.min(g, b));
    }

    private static boolean isFish(IntBinaryOperator pixel, int rod, int x, int y, float s) {
        int above = y - Math.round(36 * s), top = y - Math.round(26 * s), below = y + Math.round(31 * s);
        if (rod == 5) { // Lemonade: slate line, with looser colours
            return bluish(pixel.applyAsInt(x, y - Math.round(24 * s))) && bluish(pixel.applyAsInt(x, y + Math.round(16 * s)));
        }
        if (rod == 2) { // Astraeus: dark line with a gold border
            int side = Math.round(8 * s);
            for (int row : new int[] {above, top})
                if (dark(pixel.applyAsInt(x, row), 80) && gold(pixel.applyAsInt(x - side, row))
                        && gold(pixel.applyAsInt(x + side, row))) return true;
            return false;
        }
        if (rod == 3) { // Black Fairy: grey blade on a black background
            int side = Math.round(12 * s);
            for (int drop : new int[] {17, 24, 31}) { // the blade must show at all three heights
                int row = y + Math.round(drop * s), c = brightness(pixel.applyAsInt(x, row), true);
                if (c - brightness(pixel.applyAsInt(x - side, row), true) < 38
                        || c - brightness(pixel.applyAsInt(x + side, row), true) < 38) return false;
            }
            return true;
        }
        // Normal and Santa: a solid slate-blue line sticking out above and below the track.
        return slate(pixel.applyAsInt(x, below))
                && (slate(pixel.applyAsInt(x, above)) || slate(pixel.applyAsInt(x, top)));
    }

    private static boolean dark(int c, int limit) {
        return (c >> 16 & 255) < limit && (c >> 8 & 255) < limit && (c & 255) < limit;
    }

    private static boolean gold(int c) {
        return (c >> 16 & 255) > 100 && (c >> 16 & 255) - (c & 255) > 12;
    }

    private static boolean bluish(int c) {
        int r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
        return r > 55 && r < 100 && g > 55 && g < 100 && b < 115 && b - r >= -8 && b - g >= -5;
    }

    private static boolean slate(int c) {
        return Math.abs((c >> 16 & 255) - 0x43) < 10 && Math.abs((c >> 8 & 255) - 0x4a) < 10
                && Math.abs((c & 255) - 0x5a) < 10;
    }

    private int[] milk(IntBinaryOperator pixel, int left, int right, int y) {
        int width = right - left, bar = (int) (width * .57f), fishY = y - (int) (width * .064f);
        if (fishY < width / 80) return null;
        int[] purple = new int[width + 1], fish = new int[width];
        int found = 0;
        for (int i = 0; i < width; i++) {
            int c = pixel.applyAsInt(left + i, y), r = c >> 16 & 255, g = c >> 8 & 255, b = c & 255;
            purple[i + 1] = purple[i] + (b > g + 40 && r > g + 10 ? 1 : 0);
            // Check three heights, so the calibration dots don't need to be exact.
            for (int dy = -width / 80; dy <= width / 80; dy += width / 80) {
                c = pixel.applyAsInt(left + i, fishY + dy);
                r = c >> 16 & 255; g = c >> 8 & 255; b = c & 255;
                if (b > 215 && g > 160 && b - r > 40) { fish[found++] = left + i; break; }
            }
        }
        if (purple[width] < width * .15f || found < 5) return null; // no reel on screen
        // The bar is where a bar-sized window covers the least purple.
        int best = width, first = 0, last = 0;
        for (int i = 0; i + bar <= width; i++) {
            int score = purple[i + bar] - purple[i];
            if (score < best - 3) { best = score; first = i; }
            if (score <= best + 3) last = i;
        }
        return new int[] {fish[found / 2], left + (first + last + bar) / 2, bar};
    }
}
