package io.github.horizoncache;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Leaves out faces of Distant Horizons that point away from the camera. */
public final class HiddenFaces {
    /** Draws some of the indices of the current buffer. This is the code of Iris. */
    public interface Original {
        void draw(int count, int first);
    }

    private static final int INDICES = 6;
    private static final Map<GpuBuffer, Faces> KNOWN = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int[] RANGES = Faces.ranges();

    private HiddenFaces() {
    }

    /** Looks at new vertices. This never stops an upload. */
    public static Faces read(ByteBuffer vertices, int count) {
        try {
            return Faces.of(vertices, count);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    public static void uploaded(GpuBuffer buffer, Faces faces) {
        if (buffer == null) {
            return;
        }
        if (faces == null) {
            KNOWN.remove(buffer);
        } else {
            KNOWN.put(buffer, faces);
        }
    }

    /**
     * Draws a buffer. Render thread only.
     *
     * @param x where the corner of the section is, seen from the camera
     */
    public static void draw(GpuBuffer buffer, int indices, float x, float y, float z, Original original) {
        Faces faces = HorizonCache.SETTINGS.skipHidden ? KNOWN.get(buffer) : null;
        if (faces == null) {
            original.draw(indices, 0);
            HorizonCache.countDrawn(indices / INDICES * 4);
            return;
        }
        int ranges = faces.visible(-x, -y, -z, RANGES);
        for (int i = 0; i < ranges; i++) {
            int count = RANGES[2 * i + 1];
            original.draw(count * INDICES, RANGES[2 * i] * INDICES);
            HorizonCache.countDrawn(count * 4);
        }
    }
}
