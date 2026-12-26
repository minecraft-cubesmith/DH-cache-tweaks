package io.github.horizoncache;

import com.mojang.renderpearl.api.buffers.GpuBuffer;
import java.nio.ByteBuffer;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

/** Leaves out faces of Distant Horizons that point away from the camera, or that chunks cover anyway. */
public final class HiddenFaces {
    /** Draws some of the indices of the current buffer. This is the code of Iris. */
    public interface Original {
        void draw(int count, int first);
    }

    /** What is known about a buffer. Both parts can be null. */
    public record Known(Faces faces, Bounds bounds) {
    }

    private static final int INDICES = 6;
    private static final Map<GpuBuffer, Known> KNOWN = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int[] RANGES = Faces.ranges();

    private HiddenFaces() {
    }

    /** Looks at new vertices. This never stops an upload. */
    public static Known read(ByteBuffer vertices, int count) {
        try {
            return new Known(Faces.of(vertices, count), Bounds.of(vertices, count));
        } catch (RuntimeException exception) {
            return null;
        }
    }

    public static void uploaded(GpuBuffer buffer, Known known) {
        if (buffer == null) {
            return;
        }
        if (known == null) {
            KNOWN.remove(buffer);
        } else {
            KNOWN.put(buffer, known);
        }
    }

    /** Whether the shader pack would throw away every pixel of a buffer. Render thread only. */
    public static boolean isCovered(GpuBuffer buffer, int indices, float x, float y, float z) {
        float radius = HorizonCache.coveredRadius();
        if (radius <= 0) {
            return false;
        }
        Known known = KNOWN.get(buffer);
        if (known == null || known.bounds == null
            || !known.bounds.isWithin(x, y, z, radius, HorizonCache.coveredHeight())) {
            return false;
        }
        HorizonCache.countCovered(indices / INDICES * 4);
        return true;
    }

    /**
     * Draws a buffer. Render thread only.
     *
     * @param x where the corner of the section is, seen from the camera
     */
    public static void draw(GpuBuffer buffer, int indices, float x, float y, float z, Original original) {
        Known known = HorizonCache.SETTINGS.skipHidden ? KNOWN.get(buffer) : null;
        Faces faces = known == null ? null : known.faces;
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
