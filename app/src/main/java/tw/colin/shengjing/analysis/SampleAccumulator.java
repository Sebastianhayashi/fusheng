package tw.colin.shengjing.analysis;

/** Accumulates timestamped decoder output into the song timeline and whole-song stereo statistics. */
public final class SampleAccumulator {
    public final CorrTimeline timeline;
    public final double[] polar = new double[StereoMath.POLAR_BINS];
    public final StereoMath.Acc total = new StereoMath.Acc();

    private final long durationUs;

    public SampleAccumulator(long durationMs) {
        if (durationMs <= 0) throw new IllegalArgumentException("durationMs must be positive");
        timeline = new CorrTimeline(durationMs);
        durationUs = durationMs * 1000L;
    }

    /** Adds the part of a decoded PCM buffer that falls within the song duration. */
    public int add(float[] pcm, int frameOff, int frames, long presentationTimeUs, int rate) {
        if (rate <= 0 || frames <= 0) return 0;
        int from = presentationTimeUs < 0
                ? (int) Math.min(frames, -presentationTimeUs * rate / 1000000L) : 0;
        long endUs = presentationTimeUs + frames * 1000000L / rate;
        int to = endUs > durationUs
                ? (int) Math.max(from, Math.min(frames, (durationUs - presentationTimeUs) * rate / 1000000L))
                : frames;
        if (to <= from) return 0;

        int count = to - from;
        long firstFrame = presentationTimeUs * rate / 1000000L + from;
        timeline.addFrames(pcm, frameOff + from, count, Math.max(0, firstFrame), rate);
        total.addFrames(pcm, frameOff + from, count);
        StereoMath.addPolar(pcm, frameOff + from, count, polar);
        return count;
    }
}
