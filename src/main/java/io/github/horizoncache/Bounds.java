package io.github.horizoncache;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * The box around all vertices of a buffer, relative to the corner of its section. With it, buffers that the shader
 * pack would throw away pixel by pixel do not have to be sent.
 * This class knows neither Iris nor Distant Horizons, so that it can be tested alone.
 */
record Bounds(int lowX, int lowY, int lowZ, int highX, int highY, int highZ) {
    /** For the small offsets that hide seams, and rounding. */
    static final float MARGIN = 2;

    /** Reads vertices without changing the buffer. Returns null if the format is another one. */
    static Bounds of(ByteBuffer source, int vertices) {
        if (vertices <= 0 || source.remaining() != (long) vertices * Faces.VERTEX) {
            return null;
        }
        ByteBuffer data = source.duplicate().order(ByteOrder.nativeOrder());
        int lowX = Integer.MAX_VALUE;
        int lowY = Integer.MAX_VALUE;
        int lowZ = Integer.MAX_VALUE;
        int highX = 0;
        int highY = 0;
        int highZ = 0;
        for (int place = data.position(); place < data.limit(); place += Faces.VERTEX) {
            int x = Short.toUnsignedInt(data.getShort(place));
            int y = Short.toUnsignedInt(data.getShort(place + 2));
            int z = Short.toUnsignedInt(data.getShort(place + 4));
            // Something below the corner of the section would look like a huge number.
            if (y > Short.MAX_VALUE) {
                return null;
            }
            lowX = Math.min(lowX, x);
            lowY = Math.min(lowY, y);
            lowZ = Math.min(lowZ, z);
            highX = Math.max(highX, x);
            highY = Math.max(highY, y);
            highZ = Math.max(highZ, z);
        }
        return new Bounds(lowX, lowY, lowZ, highX, highY, highZ);
    }

    /**
     * Whether everything is less than a distance away from the camera. That space has no dents, so nothing between
     * the corners can be outside of it.
     *
     * @param x where the corner of the section is, seen from the camera
     * @param radius horizontal distance
     * @param height largest difference in height
     */
    boolean isWithin(float x, float y, float z, float radius, float height) {
        float farX = Math.max(Math.abs(x + lowX), Math.abs(x + highX)) + MARGIN;
        float farY = Math.max(Math.abs(y + lowY), Math.abs(y + highY)) + MARGIN;
        float farZ = Math.max(Math.abs(z + lowZ), Math.abs(z + highZ)) + MARGIN;
        return radius > 0 && farY < height && farX * farX + farZ * farZ < radius * radius;
    }
}
