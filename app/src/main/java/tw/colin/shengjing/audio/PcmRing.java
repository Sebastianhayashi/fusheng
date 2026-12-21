package tw.colin.shengjing.audio;

/**
 * The most recent decoded stereo frames, addressed by their frame number in the song, so the analysis
 * can read exactly what the speaker is playing now. Thread-safe.
 */
public final class PcmRing {
    private final int cap;
    private final float[] buf;      // interleaved L R
    private long start;             // song frame of the oldest frame held
    private long end;               // song frame after the newest frame held

    public PcmRing(int capacityFrames) {
        cap = capacityFrames;
        buf = new float[capacityFrames * 2];
    }

    public int capacity() {
        return cap;
    }

    /** Forget everything; the next write starts at song frame {@code frame}. */
    public synchronized void reset(long frame) {
        start = end = frame;
    }

    public synchronized long end() {
        return end;
    }

    public synchronized long start() {
        return start;
    }

    public synchronized void write(float[] lr, int frameOff, int frames) {
        for (int i = 0; i < frames; i++) {
            int p = (int) ((end % cap) * 2);
            buf[p] = lr[(frameOff + i) * 2];
            buf[p + 1] = lr[(frameOff + i) * 2 + 1];
            end++;
        }
        if (end - start > cap) start = end - cap;
    }

    /**
     * Copies frames [from, from+frames) into out (interleaved). Returns how many frames at the start of out
     * were not available (before the oldest held frame), filled with zeros; -1 if the end isn't written yet.
     */
    public synchronized int read(long from, int frames, float[] out) {
        if (from + frames > end) return -1;
        int missing = 0;
        for (int i = 0; i < frames; i++) {
            long f = from + i;
            if (f < start) {
                out[i * 2] = out[i * 2 + 1] = 0;
                missing++;
                continue;
            }
            int p = (int) ((f % cap) * 2);
            out[i * 2] = buf[p];
            out[i * 2 + 1] = buf[p + 1];
        }
        return missing;
    }
}
