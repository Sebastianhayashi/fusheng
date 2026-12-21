package tw.colin.shengjing.analysis;

/**
 * L/R correlation over the song in a fixed number of cells (time slots). Cells fill either from what was
 * actually played, or from a whole-song sampled scan. Thread-safe.
 */
public final class CorrTimeline {
    public static final int CELLS = 600;

    private final StereoMath.Acc[] acc = new StereoMath.Acc[CELLS];
    private final long durationMs;

    public CorrTimeline(long durationMs) {
        this.durationMs = Math.max(1, durationMs);
        for (int i = 0; i < CELLS; i++) acc[i] = new StereoMath.Acc();
    }

    public long durationMs() {
        return durationMs;
    }

    public int cellAt(long ms) {
        int c = (int) (Math.max(0, ms) * CELLS / durationMs);
        return Math.min(CELLS - 1, c);
    }

    /** Start time of a cell in ms. */
    public long cellStart(int c) {
        return c * durationMs / CELLS;
    }

    public long cellMid(int c) {
        return (2L * c + 1) * durationMs / (2L * CELLS);
    }

    /** Adds played frames; firstFrame is the song frame of lr[frameOff]. */
    public synchronized void addFrames(float[] lr, int frameOff, int frames, long firstFrame, int rate) {
        if (rate <= 0) return;
        int i = 0;
        while (i < frames) {
            long f = firstFrame + i;
            int c = cellAt(f * 1000 / rate);
            long nextStartMs = cellStart(c + 1);
            long nextFrame = c + 1 >= CELLS ? Long.MAX_VALUE : (nextStartMs * rate + 999) / 1000;
            int n = (int) Math.min(frames - i, Math.max(1, nextFrame - f));
            acc[c].addFrames(lr, frameOff + i, n);
            i += n;
        }
    }

    public synchronized void setCell(int c, StereoMath.Acc a) {
        acc[c].reset();
        acc[c].add(a);
    }

    public synchronized void clear() {
        for (StereoMath.Acc a : acc) a.reset();
    }

    /** Correlation of every cell; NaN = not analysed or silent. */
    public synchronized void values(float[] out) {
        for (int i = 0; i < CELLS; i++) out[i] = (float) acc[i].corr();
    }

    public static final class Summary {
        public int filled;
        public double mean = Double.NaN, min = Double.NaN, negShare = Double.NaN;
        public int minCell = -1;
        public long minMs = -1;
    }

    /** Over the cells with signal: mean correlation, the lowest cell, and the share of negative cells. */
    public synchronized Summary summary() {
        Summary s = new Summary();
        double sum = 0;
        int neg = 0;
        for (int i = 0; i < CELLS; i++) {
            double c = acc[i].corr();
            if (Double.isNaN(c)) continue;
            s.filled++;
            sum += c;
            if (c < 0) neg++;
            if (s.minCell < 0 || c < s.min) {
                s.min = c;
                s.minCell = i;
            }
        }
        if (s.filled > 0) {
            s.mean = sum / s.filled;
            s.negShare = (double) neg / s.filled;
            s.minMs = cellMid(s.minCell);
        }
        return s;
    }

    /** Count of cells that have been looked at (signal or silence). */
    public synchronized int touched() {
        int n = 0;
        for (StereoMath.Acc a : acc) if (a.n > 0) n++;
        return n;
    }
}
