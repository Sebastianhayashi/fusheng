package tw.colin.shengjing.analysis;

import java.util.Locale;

/** Stereo-image numbers: L/R correlation, side energy share, balance, level, and the phase-direction histogram. */
public final class StereoMath {
    private StereoMath() {}

    /** Number of direction bins in the polar distribution (5° each). */
    public static final int POLAR_BINS = 72;
    /** Frames quieter than this (per channel energy, ≈ -60 dBFS) don't count as signal. */
    public static final double SILENCE = 1e-6;
    private static final int POLAR_LUT_SIZE = 1 << 13;
    private static final double[] POLAR_THRESHOLDS = new double[18];
    private static final byte[] POLAR_LUT = new byte[POLAR_LUT_SIZE];
    private static final boolean[] POLAR_LUT_BOUNDARY = new boolean[POLAR_LUT_SIZE];

    static {
        for (int i = 0; i < POLAR_THRESHOLDS.length; i++) {
            POLAR_THRESHOLDS[i] = Math.tan((i + 0.5) * Math.PI / POLAR_BINS);
            int bucket = (int) (POLAR_THRESHOLDS[i] * POLAR_LUT_SIZE);
            if (bucket > 0) POLAR_LUT_BOUNDARY[bucket - 1] = true;
            if (bucket < POLAR_LUT_SIZE) POLAR_LUT_BOUNDARY[bucket] = true;
        }
        for (int i = 0; i < POLAR_LUT_SIZE; i++)
            POLAR_LUT[i] = (byte) quantizeExact((i + 0.5) / POLAR_LUT_SIZE, 1);
    }

    /** Running sums for correlation / energy of a stretch of stereo audio. */
    public static final class Acc {
        public double ll, rr, lr;
        public long n;

        public void add(float l, float r) {
            ll += (double) l * l;
            rr += (double) r * r;
            lr += (double) l * r;
            n++;
        }

        public void addFrames(float[] lrBuf, int frameOff, int frames) {
            for (int i = 0; i < frames; i++) {
                int p = (frameOff + i) * 2;
                add(lrBuf[p], lrBuf[p + 1]);
            }
        }

        public void add(Acc o) {
            ll += o.ll;
            rr += o.rr;
            lr += o.lr;
            n += o.n;
        }

        public void scale(double k) {
            ll *= k;
            rr *= k;
            lr *= k;
            n = (long) (n * k);
        }

        public void reset() {
            ll = rr = lr = 0;
            n = 0;
        }

        /** Mean energy per frame of the louder channel is below the silence floor. */
        public boolean silent() {
            return n == 0 || Math.max(ll, rr) / n < SILENCE;
        }

        /** Pearson-style correlation Σlr / √(Σl²·Σr²) in -1..1; NaN when silent. A single silent channel reads 0. */
        public double corr() {
            if (silent()) return Double.NaN;
            double d = Math.sqrt(ll * rr);
            if (d < 1e-20) return 0;
            return Math.max(-1, Math.min(1, lr / d));
        }

        /** Side (L−R) energy as a share of the total M+S energy, 0..1; NaN when silent. */
        public double sideShare() {
            double tot = ll + rr;
            if (silent() || tot <= 0) return Double.NaN;
            return Math.max(0, Math.min(1, (tot - 2 * lr) / (2 * tot)));
        }

        /** RMS level in dBFS (full-scale sine = -3 dBFS, full-scale square = 0). */
        public double dbfsL() {
            return dbfs(ll);
        }

        public double dbfsR() {
            return dbfs(rr);
        }

        private double dbfs(double e) {
            if (n == 0 || e <= 0) return Double.NEGATIVE_INFINITY;
            return 10 * Math.log10(e / n);
        }

        /** Right minus left energy in dB (+ = right louder); NaN when silent. */
        public double balanceDb() {
            if (silent()) return Double.NaN;
            double l = Math.max(ll, 1e-20), r = Math.max(rr, 1e-20);
            return 10 * Math.log10(r / l);
        }
    }

    /**
     * Direction of a stereo sample on the phase circle, radians in [0, 2π): 0 = mono / in phase (top),
     * π/2 = right only, π = anti-phase (bottom), 3π/2 = left only. Polarity doesn't matter (L=R=-x is still 0).
     */
    public static double angle(double l, double r) {
        double a = 2 * Math.atan2(r - l, l + r);
        a %= 2 * Math.PI;
        if (a < 0) a += 2 * Math.PI;
        return a;
    }

    public static int bin(double angle) {
        int b = (int) Math.floor(angle / (2 * Math.PI) * POLAR_BINS + 0.5);
        return ((b % POLAR_BINS) + POLAR_BINS) % POLAR_BINS;
    }

    /** Adds the energy of each frame to the bin of its direction. */
    public static void addPolar(float[] lr, int frameOff, int frames, double[] bins) {
        for (int i = 0; i < frames; i++) {
            int p = (frameOff + i) * 2;
            double l = lr[p], r = lr[p + 1];
            double e = l * l + r * r;
            if (e < 1e-10) continue;
            double x = l + r, y = r - l;
            double ax = Math.abs(x), ay = Math.abs(y);
            if (Double.isNaN(ax) || Double.isNaN(ay)) {
                bins[0] += e;
                continue;
            }
            int acute = ay <= ax ? quantize(ay, ax) : 36 - quantize(ax, ay);
            int b = (x < 0) == (y < 0) ? acute : POLAR_BINS - acute;
            if (b == POLAR_BINS) b = 0;
            bins[b] += e;
        }
    }

    private static int quantize(double numerator, double denominator) {
        double ratio = numerator / denominator;
        if (Double.isNaN(ratio)) return quantizeExact(numerator, denominator);
        if (ratio >= 1) return 18;
        int bucket = (int) (ratio * POLAR_LUT_SIZE);
        if (bucket >= 0 && bucket < POLAR_LUT_SIZE && !POLAR_LUT_BOUNDARY[bucket])
            return POLAR_LUT[bucket] & 0xFF;
        return quantizeExact(numerator, denominator);
    }

    private static int quantizeExact(double numerator, double denominator) {
        int low = 0, high = POLAR_THRESHOLDS.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (numerator >= denominator * POLAR_THRESHOLDS[mid]) low = mid + 1;
            else high = mid;
        }
        return low;
    }

    /**
     * Energy-weighted mean direction of a histogram: {angle (radians), concentration 0..1}.
     * Concentration is 1 when everything points one way, 0 when spread evenly.
     */
    public static double[] meanDirection(double[] bins) {
        double x = 0, y = 0, tot = 0;
        for (int i = 0; i < bins.length; i++) {
            double a = 2 * Math.PI * i / bins.length;
            x += bins[i] * Math.sin(a);
            y += bins[i] * Math.cos(a);
            tot += bins[i];
        }
        if (tot <= 0) return new double[]{0, 0};
        double ang = Math.atan2(x, y);
        if (ang < 0) ang += 2 * Math.PI;
        return new double[]{ang, Math.sqrt(x * x + y * y) / tot};
    }

    /**
     * Display radii 0..1 for the histogram. normalise: the largest direction reaches the outer ring.
     * Otherwise an even spread over all directions reads 0.3 × zoom, so a narrow image sticks out further.
     */
    public static void radii(double[] bins, boolean normalise, float zoom, float[] out) {
        double max = 0, tot = 0;
        for (double b : bins) {
            max = Math.max(max, b);
            tot += b;
        }
        for (int i = 0; i < bins.length; i++) {
            double v;
            if (tot <= 0) v = 0;
            else if (normalise) v = Math.sqrt(bins[i] / max) * 0.92;
            else v = Math.sqrt(bins[i] / tot * bins.length) * 0.3 * zoom;
            out[i] = (float) Math.min(1, v);
        }
    }

    public static String balanceLabel(double db) {
        if (Double.isNaN(db)) return "—";
        if (Math.abs(db) < 0.5) return "居中";
        return String.format(Locale.US, db > 0 ? "偏右 %.1f dB" : "偏左 %.1f dB", Math.abs(db));
    }

    public static String corrLabel(double c) {
        if (Double.isNaN(c)) return "—";
        return String.format(Locale.US, "%+.2f", c);
    }
}
