package tw.colin.shengjing.analysis;

/** Hann-windowed magnitude spectrum in dBFS: a full-scale sine reads 0 dB at its bin. */
public final class Spectrum {
    public static final float FLOOR_DB = -140f;

    public final int size;
    private final Fft fft;
    private final double[] win, re, im;
    private final double scale;

    public Spectrum(int size) {
        this.size = size;
        fft = new Fft(size);
        win = Fft.hann(size);
        double sum = 0;
        for (double w : win) sum += w;
        scale = 2.0 / sum;
        re = new double[size];
        im = new double[size];
    }

    public int bins() {
        return size / 2 + 1;
    }

    /** Mono samples [off, off+size) → dB for bins 0..size/2 into out. */
    public void compute(float[] mono, int off, float[] out) {
        for (int i = 0; i < size; i++) {
            re[i] = mono[off + i] * win[i];
            im[i] = 0;
        }
        fft.transform(re, im);
        int bins = bins();
        for (int k = 0; k < bins; k++) {
            double mag = Math.sqrt(re[k] * re[k] + im[k] * im[k]) * scale;
            if (k == 0 || k == size / 2) mag *= 0.5;   // DC / Nyquist are not mirrored
            out[k] = mag < 1e-7 ? FLOOR_DB : (float) Math.max(FLOOR_DB, 20 * Math.log10(mag));
        }
    }

    /** Stereo interleaved frames → mono (L+R)/2. */
    public static void toMono(float[] lr, int frameOff, int frames, float[] out) {
        for (int i = 0; i < frames; i++) {
            int p = (frameOff + i) * 2;
            out[i] = (lr[p] + lr[p + 1]) * 0.5f;
        }
    }

    /** Reduce bins to cols display columns over 0..nyquist, taking the max of the bins in each column. */
    public static void columns(float[] db, int bins, float[] out, int cols) {
        for (int c = 0; c < cols; c++) {
            int a = (int) ((long) c * (bins - 1) / cols);
            int b = (int) ((long) (c + 1) * (bins - 1) / cols);
            if (b <= a) b = a + 1;
            float m = FLOOR_DB;
            for (int k = a; k < b && k < bins; k++) if (db[k] > m) m = db[k];
            out[c] = m;
        }
    }
}
