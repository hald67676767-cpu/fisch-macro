package com.fischmacro;

import java.util.function.IntBinaryOperator;

/** Finds the fish and the Milk Rod bar. left/right/y describe the middle line of the purple strip. */
final class Reel {
    static int[] find(IntBinaryOperator pixel, int left, int right, int y) {
        int width = right - left, bar = (int) (width * .57f), fishY = y - (int) (width * .064f);
        if (width < 100 || fishY < width / 80) return null;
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
        return new int[] {fish[found / 2], left + (first + last + bar) / 2};
    }
}
