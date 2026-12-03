package village.dev;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.profiling.GLProfiler;

import java.util.Arrays;

public final class FrameMetrics {
    public record Sample(double meanMs, double p95Ms, int minimumDraws, int maximumDraws) {}

    private final GLProfiler profiler = new GLProfiler(Gdx.graphics);
    private final double[] frames;
    private int count;
    private int minDraws;
    private int maxDraws;

    public FrameMetrics(int sampleSize) {
        frames = new double[sampleSize];
        profiler.enable();
        reset();
    }

    public int drawCalls() {
        return profiler.getDrawCalls();
    }

    public long submittedVertices() { return Math.round(profiler.getVertexCount().total); }

    public void startFrame() {
        profiler.reset();
    }

    public boolean addFrame(double ms) {
        frames[count++] = ms;
        minDraws = Math.min(minDraws, drawCalls());
        maxDraws = Math.max(maxDraws, drawCalls());
        return count == frames.length;
    }

    public Sample summary() {
        if (count != frames.length) throw new IllegalStateException("Incomplete frame sample");
        double[] sorted = frames.clone();
        Arrays.sort(sorted);
        return new Sample(Arrays.stream(frames).average().orElseThrow(),
            sorted[(int) Math.ceil(frames.length * 0.95) - 1], minDraws, maxDraws);
    }

    public void reset() {
        count = 0;
        minDraws = Integer.MAX_VALUE;
        maxDraws = 0;
    }

    public void close() {
        profiler.disable();
    }
}
