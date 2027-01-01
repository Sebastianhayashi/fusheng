package tw.colin.shengjing;

import java.util.Arrays;
import java.util.Random;

import tw.colin.shengjing.analysis.CorrTimeline;
import tw.colin.shengjing.analysis.Spectrum;
import tw.colin.shengjing.analysis.StereoMath;

/** Reproducible desktop-JVM benchmark for one LiveAnalyzer-sized analysis tick. */
public final class AnalysisPerfBenchmark {
    private static final int SIZE = 4096;
    private static volatile double blackhole;

    public static void main(String[] args) {
        float[] lr = new float[SIZE * 2];
        Random random = new Random(1);
        for (int i = 0; i < lr.length; i++) lr[i] = random.nextFloat() * 2 - 1;
        BenchState referenceState = new BenchState();
        BenchState optimizedState = new BenchState();
        long[] reference = new long[7], optimized = new long[7];
        double sum = 0;

        for (int i = 0; i < 400; i++) {
            sum += tick(lr, referenceState, true, i);
            sum += tick(lr, optimizedState, false, i);
        }
        for (int i = 0; i < reference.length; i++) {
            long start = System.nanoTime();
            for (int n = 0; n < 300; n++) sum += tick(lr, referenceState, true, n);
            reference[i] = System.nanoTime() - start;
            start = System.nanoTime();
            for (int n = 0; n < 300; n++) sum += tick(lr, optimizedState, false, n);
            optimized[i] = System.nanoTime() - start;
        }
        blackhole = sum;
        Arrays.sort(reference);
        Arrays.sort(optimized);
        double oldMs = reference[reference.length / 2] / 300000.0;
        double newMs = optimized[optimized.length / 2] / 300000.0;
        System.out.printf("LiveAnalyzer-sized tick median: reference %.3f ms, optimized %.3f ms (%.2fx)%n",
                oldMs, newMs, oldMs / newMs);

        int durationMs = 180000;
        int sliceMs = Math.max(60, Math.min(400, durationMs / 600));
        System.out.printf("180 s whole-song analysis: seek/flush calls 600 -> 0; sampled decode %.0f s -> one %.0f s pass%n",
                600.0 * sliceMs / 1000, durationMs / 1000.0);
    }

    private static double tick(float[] lr, BenchState state, boolean useReference, int tick) {
        float[] columns = new float[512];
        Spectrum.toMono(lr, 0, SIZE, state.mono);
        state.spectrum.compute(state.mono, 0, state.db);
        Spectrum.columns(state.db, state.db.length, columns, columns.length);

        int window = 4000;
        StereoMath.Acc acc = new StereoMath.Acc();
        acc.addFrames(lr, SIZE - window, window);
        state.timeline.addFrames(lr, 0, 1600, state.timelineFrame, 48000);
        state.timelineFrame += 1600;
        for (int i = 0; i < state.polar.length; i++) state.polar[i] *= 0.9;
        if (useReference) {
            for (int i = 0; i < window; i++) {
                int p = (SIZE - window + i) * 2;
                double l = lr[p], r = lr[p + 1];
                double energy = l * l + r * r;
                if (energy >= 1e-10) state.polar[StereoMath.bin(StereoMath.angle(l, r))] += energy;
            }
        } else {
            StereoMath.addPolar(lr, SIZE - window, window, state.polar);
        }

        float[] gram = null;
        if (tick % 3 != 0) {
            gram = new float[192];
            Spectrum.columns(state.db, state.db.length, gram, gram.length);
        }
        Snapshot snapshot = new Snapshot(columns, state.polar.clone(), gram);
        return snapshot.spectrum[0] + snapshot.polar[0] + acc.ll + (snapshot.gram == null ? 0 : snapshot.gram[0]);
    }

    private static final class BenchState {
        final Spectrum spectrum = new Spectrum(SIZE);
        final float[] mono = new float[SIZE];
        final float[] db = new float[spectrum.bins()];
        final double[] polar = new double[StereoMath.POLAR_BINS];
        final CorrTimeline timeline = new CorrTimeline(180000);
        long timelineFrame;
    }

    private static final class Snapshot {
        final float[] spectrum;
        final double[] polar;
        final float[] gram;

        Snapshot(float[] spectrum, double[] polar, float[] gram) {
            this.spectrum = spectrum;
            this.polar = polar;
            this.gram = gram;
        }
    }
}
