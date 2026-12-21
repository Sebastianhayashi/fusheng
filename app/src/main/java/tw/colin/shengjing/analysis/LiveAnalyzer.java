package tw.colin.shengjing.analysis;

import tw.colin.shengjing.audio.AudioEngine;
import tw.colin.shengjing.audio.PcmRing;

/**
 * ~30 times a second, reads the frames the speaker is playing from the engine's ring and updates: the
 * spectrum, the spectrogram history, the stereo numbers and phase distribution, and the played-correlation
 * timeline. Spectrum / spectrogram / phase only run while someone is looking (uiActive).
 */
public final class LiveAnalyzer {
    public static final int SPEC_COLS = 512;          // spectrum display columns
    public static final int GRAM_ROWS = 192;          // spectrogram rows (0..Nyquist)
    public static final int GRAM_COLS = 600;          // 30 s at 20 columns / s
    public static final long GRAM_STEP_MS = 50;

    /** Latest numbers for the UI. Copy-on-publish: never mutated after it is handed out. */
    public static final class Snapshot {
        public float[] spectrum;      // dB per display column, 0..Nyquist
        public int rate;
        public double corr = Double.NaN, side = Double.NaN, dbL = Double.NEGATIVE_INFINITY,
                dbR = Double.NEGATIVE_INFINITY, balance = Double.NaN;
        public double[] polar;
        public long seq;
    }

    /** Spectrogram history: a ring of columns, newest last. */
    public static final class Gram {
        public final float[][] cols = new float[GRAM_COLS][];
        public long count;            // total columns ever added
        public int rate;
    }

    private final AudioEngine engine;
    private volatile CorrTimeline timeline;
    private volatile boolean uiActive;
    private volatile Snapshot snap = new Snapshot();
    private final Gram gram = new Gram();
    private Thread thread;
    private volatile boolean stop;

    private int fftSize;
    private Spectrum spectrum;
    private float[] lr = new float[0], mono = new float[0], db = new float[0];
    private final double[] polar = new double[StereoMath.POLAR_BINS];
    private final StereoMath.Acc smooth = new StereoMath.Acc();
    private long lastTimelineFrame = -1;
    private int lastEpoch = -1;
    private long lastGramMs;

    public LiveAnalyzer(AudioEngine engine) {
        this.engine = engine;
    }

    public void start() {
        if (thread != null) return;
        stop = false;
        thread = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "analyzer");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        thread.start();
    }

    public void shutdown() {
        stop = true;
        if (thread != null) thread.interrupt();
        thread = null;
    }

    public void setUiActive(boolean on) {
        uiActive = on;
    }

    /** New song: fresh timeline, cleared phase / numbers. */
    public synchronized void reset(CorrTimeline t) {
        timeline = t;
        lastTimelineFrame = -1;
        java.util.Arrays.fill(polar, 0);
        smooth.reset();
        snap = new Snapshot();
    }

    public CorrTimeline timeline() {
        return timeline;
    }

    public Snapshot snapshot() {
        return snap;
    }

    public Gram gram() {
        return gram;
    }

    private void loop() {
        while (!stop) {
            try {
                Thread.sleep(33);
            } catch (InterruptedException e) {
                if (stop) return;
            }
            try {
                tick();
            } catch (RuntimeException ignored) {
            }
        }
    }

    private synchronized void tick() {
        if (!engine.isPlaying()) return;
        int rate = engine.sampleRate();
        long cur = engine.playedFrame();
        if (rate <= 0 || cur < 0) return;
        PcmRing ring = engine.ring;
        int ep = engine.epoch();
        if (ep != lastEpoch) {
            lastEpoch = ep;
            lastTimelineFrame = -1;
        }

        // played-correlation timeline: every frame heard since the last tick
        CorrTimeline tl = timeline;
        if (tl != null) {
            long from = lastTimelineFrame < 0 ? cur : lastTimelineFrame;
            if (cur - from > rate * 2L || from > cur) from = cur;      // jumped: start over from here
            int n = (int) (cur - from);
            if (n > 0) {
                ensure(n);
                int missing = ring.read(from, n, lr);
                if (missing >= 0 && missing < n) tl.addFrames(lr, missing, n - missing, from + missing, rate);
            }
            lastTimelineFrame = cur;
        }
        if (!uiActive) return;

        int size = rate > 64000 ? 8192 : 4096;
        if (spectrum == null || fftSize != size) {
            fftSize = size;
            spectrum = new Spectrum(size);
            db = new float[spectrum.bins()];
        }
        ensure(size);
        if (ring.read(cur - size, size, lr) < 0) return;
        if (mono.length < size) mono = new float[size];
        Spectrum.toMono(lr, 0, size, mono);
        spectrum.compute(mono, 0, db);
        float[] cols = new float[SPEC_COLS];
        Spectrum.columns(db, db.length, cols, SPEC_COLS);

        // stereo numbers over the newest ~85 ms, smoothed
        int win = Math.min(size, rate / 12);
        StereoMath.Acc a = new StereoMath.Acc();
        a.addFrames(lr, size - win, win);
        smooth.scale(0.85);
        smooth.add(a);
        for (int i = 0; i < polar.length; i++) polar[i] *= 0.9;
        StereoMath.addPolar(lr, size - win, win, polar);

        long nowMs = cur * 1000 / rate;
        if (Math.abs(nowMs - lastGramMs) >= GRAM_STEP_MS) {
            float[] g = new float[GRAM_ROWS];
            Spectrum.columns(db, db.length, g, GRAM_ROWS);
            synchronized (gram) {
                gram.cols[(int) (gram.count % GRAM_COLS)] = g;
                gram.count++;
                gram.rate = rate;
            }
            lastGramMs = nowMs;
        }

        Snapshot s = new Snapshot();
        s.spectrum = cols;
        s.rate = rate;
        s.corr = smooth.corr();
        s.side = smooth.sideShare();
        s.dbL = a.dbfsL();
        s.dbR = a.dbfsR();
        s.balance = smooth.balanceDb();
        s.polar = polar.clone();
        s.seq = snap.seq + 1;
        snap = s;
    }

    private void ensure(int frames) {
        if (lr.length < frames * 2) lr = new float[frames * 2];
    }
}
