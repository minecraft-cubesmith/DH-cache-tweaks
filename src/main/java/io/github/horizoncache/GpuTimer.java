package io.github.horizoncache;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.commands.GpuQueryPool;
import java.util.OptionalLong;

/** Measures how long the graphics card needs. Results arrive some frames later. */
final class GpuTimer {
    private static final int FRAMES = 8;

    private final int[] kinds = new int[FRAMES];
    private final boolean[] complete = new boolean[FRAMES];
    private final double[] sums = new double[3];
    private final int[] counts = new int[3];
    private GpuQueryPool pool;
    private int frame;
    private boolean running;

    void start() {
        if (pool == null) {
            pool = RenderSystem.getDevice().createTimestampQueryPool(2 * FRAMES);
        }
        frame = (frame + 1) % FRAMES;
        if (complete[frame]) {
            OptionalLong start = pool.getValue(2 * frame);
            OptionalLong end = pool.getValue(2 * frame + 1);
            if (start.isPresent() && end.isPresent()) {
                sums[kinds[frame]] += (end.getAsLong() - start.getAsLong())
                    * (double) RenderSystem.getDevice().getDeviceInfo().timestampPeriod() / 1e6;
                counts[kinds[frame]]++;
            }
        }
        complete[frame] = false;
        RenderSystem.getDevice().createCommandEncoder().writeTimestamp(pool, 2 * frame);
        running = true;
    }

    /** Ends the measurement and files it under one of three kinds. */
    void stop(int kind) {
        if (running) {
            RenderSystem.getDevice().createCommandEncoder().writeTimestamp(pool, 2 * frame + 1);
            kinds[frame] = kind;
            complete[frame] = true;
            running = false;
        }
    }

    int count(int kind) {
        return counts[kind];
    }

    /** Milliseconds. */
    double average(int kind) {
        return counts[kind] == 0 ? 0 : sums[kind] / counts[kind];
    }

    void reset() {
        for (int i = 0; i < 3; i++) {
            sums[i] = 0;
            counts[i] = 0;
        }
    }
}
