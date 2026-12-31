package tw.colin.shengjing;

/**
 * The home screen widget's colours, taken from a cover: a dark shade for the lower part and two light tints of the
 * same hue for the text and buttons. Plain arithmetic without Android classes, so the JVM tests can run it.
 */
final class WidgetColors {
    /** How much of the cover is gone at a height of the picture (0 top, 1 bottom): the steps in widget_fade.xml. */
    static final float[][] FADE = {{0, 0}, {.34f, 0}, {.46f, .07f}, {.58f, .22f}, {.70f, .42f}, {.80f, .62f},
            {.90f, .85f}, {.97f, .985f}, {1, 1}};
    /** The same for widget_shade.xml, the extra darkening. */
    static final float[][] SHADE = {{0, 0}, {.22f, 0}, {.40f, .35f}, {.58f, .85f}, {.66f, 1}, {1, 1}};
    /** Lines of text sit about here in the picture; a title of two lines starts at HIGH_AT. */
    static final float HIGH_AT = .56f, TITLE_AT = .72f, ARTIST_AT = .87f;
    /** Contrast the text keeps against the bright spots of the cover behind it. */
    static final double WANT = 3.2;

    final int bg, tint, tint2;
    /** Luminance of the bright spots of the cover behind the text. */
    final float behind;

    WidgetColors(int bg, int tint, int tint2, float behind) {
        this.bg = bg;
        this.tint = tint;
        this.tint2 = tint2;
        this.behind = behind;
    }

    /** Extra darkening behind the text, 0..1: none for a dark cover, a lot for a white one. */
    float shade(boolean twoLines) {
        float x = 0;
        while (x < 1 && (contrast(tint, twoLines ? HIGH_AT : TITLE_AT, x) < WANT || contrast(tint2, ARTIST_AT, x) < WANT)) x += .05f;
        return Math.min(1, x);
    }

    /** Contrast ratio of a text colour at a height of the picture, over the bright spots of the cover. */
    double contrast(int text, float at, float shade) {
        double keep = (1 - step(FADE, at)) * (1 - shade * step(SHADE, at));
        double g = toSrgb(behind) * keep + toSrgb(luminance(bg)) * (1 - keep);
        return (luminance(text) + .05) / (toLinear(g) + .05);
    }

    /** From the pixels (0xRRGGBB, row by row) of a small copy of the cover. */
    static WidgetColors of(int[] px, int w, int h) {
        final int bins = 24;
        double[] weight = new double[bins], sat = new double[bins], sin = new double[bins], cos = new double[bins];
        double all = 0;
        for (int c : px) {
            float[] v = hsv(c);
            double k = v[1] * v[2];
            if (v[1] < .12f || v[2] < .10f) continue;         // greys and near-black have no hue worth counting
            all += k;
            int b = (int) (v[0] / 360 * bins) % bins;
            weight[b] += k;
            sat[b] += k * v[1];
            sin[b] += k * Math.sin(Math.toRadians(v[0]));
            cos[b] += k * Math.cos(Math.toRadians(v[0]));
        }
        int best = 0;
        double bestW = -1;
        for (int b = 0; b < bins; b++) {
            double x = weight[b] + .6 * (weight[(b + 1) % bins] + weight[(b + bins - 1) % bins]);
            if (x > bestW) {
                bestW = x;
                best = b;
            }
        }
        double x = 0, y = 0, s = 0, k = 0;
        for (int d = -1; d <= 1; d++) {
            int b = (best + d + bins) % bins;
            x += cos[b];
            y += sin[b];
            s += sat[b];
            k += weight[b];
        }
        double colourful = all / Math.max(1, px.length);
        float hue = (float) ((Math.toDegrees(Math.atan2(y, x)) + 360) % 360);
        float strength = (float) Math.max(0, Math.min(1, (colourful - .02) / .08));       // almost grey covers stay grey
        float saturation = k <= 0 ? 0 : (float) (s / k) * strength;
        return from(hue, saturation, brightSpots(px, w, h));
    }

    static WidgetColors from(float hue, float sat, double behindText) {
        float s = sat < .06f ? 0 : Math.max(.35f, Math.min(.92f, sat * 1.05f));
        if (sat >= .06f && sat < .35f) s = Math.max(.18f, sat);
        float v = .10f;
        while (v < .45f && luminance(rgb(hue, s, v)) < .009) v += .005f;
        float least = s == 0 ? v : .21f;                       // red and brown look black any darker than this
        while (least > v && luminance(rgb(hue, s, least)) > .02) least -= .005f;
        int bg = rgb(hue, s, Math.max(least, v));

        // a pure blue turns violet when it gets lighter: lean the light shades towards sky blue
        hue = (hue - 12 * (float) Math.exp(-Math.pow((hue - 234) / 16, 2)) + 360) % 360;
        float ts = s == 0 ? 0 : Math.max(.16f, Math.min(.62f, sat * .74f)), tv = 1;
        while (ts > .02f && luminance(rgb(hue, ts, tv)) < .34) ts -= .01f;
        while (tv > .5f && luminance(rgb(hue, ts, tv)) > .64) tv -= .01f;
        int tint = rgb(hue, ts, tv);
        double lt = luminance(tint);
        float t2 = Math.min(1, ts * 1.18f), v2 = 1;
        while (v2 > .4f && luminance(rgb(hue, t2, v2)) > lt * .74) v2 -= .01f;
        int tint2 = rgb(hue, t2, v2);

        return new WidgetColors(bg, tint, tint2, (float) behindText);
    }

    static float step(float[][] s, float y) {
        for (int i = 1; i < s.length; i++) {
            if (y <= s[i][0]) return s[i - 1][1] + (y - s[i - 1][0]) / (s[i][0] - s[i - 1][0]) * (s[i][1] - s[i - 1][1]);
        }
        return 1;
    }

    /** Luminance that only a tenth of the cover behind the text goes over. */
    private static double brightSpots(int[] px, int w, int h) {
        int y0 = Math.round(h * .45f), y1 = Math.max(y0 + 1, Math.round(h * .74f));
        int x0 = Math.round(w * .1f), x1 = Math.max(x0 + 1, Math.round(w * .9f));
        double[] l = new double[(y1 - y0) * (x1 - x0)];
        int n = 0;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) l[n++] = luminance(px[y * w + x]);
        java.util.Arrays.sort(l);
        return l[Math.min(n - 1, (int) (n * .9))];
    }

    static double luminance(int c) {
        return .2126 * toLinear((c >> 16 & 255) / 255.0) + .7152 * toLinear((c >> 8 & 255) / 255.0) + .0722 * toLinear((c & 255) / 255.0);
    }

    private static double toLinear(double v) {
        return v <= .04045 ? v / 12.92 : Math.pow((v + .055) / 1.055, 2.4);
    }

    private static double toSrgb(double v) {
        return v <= .0031308 ? v * 12.92 : 1.055 * Math.pow(v, 1 / 2.4) - .055;
    }

    static float[] hsv(int c) {
        float r = (c >> 16 & 255) / 255f, g = (c >> 8 & 255) / 255f, b = (c & 255) / 255f;
        float max = Math.max(r, Math.max(g, b)), min = Math.min(r, Math.min(g, b)), d = max - min;
        float h = 0;
        if (d > 0) {
            if (max == r) h = (g - b) / d + (g < b ? 6 : 0);
            else if (max == g) h = (b - r) / d + 2;
            else h = (r - g) / d + 4;
        }
        return new float[]{h * 60, max == 0 ? 0 : d / max, max};
    }

    static int rgb(float h, float s, float v) {
        float c = v * s, m = v - c, k = (h % 360) / 60, x = c * (1 - Math.abs(k % 2 - 1));
        float r = 0, g = 0, b = 0;
        switch ((int) k) {
            case 0: r = c; g = x; break;
            case 1: r = x; g = c; break;
            case 2: g = c; b = x; break;
            case 3: g = x; b = c; break;
            case 4: r = x; b = c; break;
            default: r = c; b = x;
        }
        return 0xFF000000 | Math.round((r + m) * 255) << 16 | Math.round((g + m) * 255) << 8 | Math.round((b + m) * 255);
    }
}
