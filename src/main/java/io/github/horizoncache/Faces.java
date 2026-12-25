package io.github.horizoncache;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/**
 * Where the faces of each direction are in a vertex buffer of Distant Horizons. It writes all
 * faces that point down, then up, north, south, west and east, and plants at the end. The
 * graphics card throws away faces that point away from the camera, but only after it has
 * calculated their vertices. With this, they do not have to be sent.
 * This class knows neither Iris nor Distant Horizons, so that it can be tested alone.
 */
public final class Faces {
    /** Bytes of a vertex: position and light, colour, material and direction, offset, texture and normal. */
    static final int VERTEX = 24;
    /** More parts than this means that the order is not the expected one. */
    private static final int MOST_PARTS = 12;
    /** A gap of fewer faces than this is drawn too, because another call costs more. */
    static final int SMALLEST_GAP = 64;
    /** For the small offsets that hide seams, and rounding. */
    private static final float MARGIN = 0.1f;
    private static final int ALWAYS = 6;

    /** Consecutive faces with the same direction. */
    private record Part(int direction, int first, int count, float limit) {
        boolean visible(float x, float y, float z) {
            float camera = switch (direction / 2) {
                case 0 -> y;
                case 1 -> z;
                default -> x;
            };
            // Down, north and west are even. They are seen from lower coordinates.
            return direction == ALWAYS || (direction % 2 == 0 ? camera < limit : camera > limit);
        }
    }

    private final Part[] parts;

    private Faces(List<Part> parts) {
        this.parts = parts.toArray(new Part[0]);
    }

    /** Reads vertices without changing the buffer. Returns null if everything has to be drawn. */
    public static Faces of(ByteBuffer source, int vertices) {
        if (vertices < 4 * SMALLEST_GAP || vertices % 4 != 0 || source.remaining() != (long) vertices * VERTEX) {
            return null;
        }
        ByteBuffer data = source.duplicate().order(ByteOrder.nativeOrder());
        List<Part> parts = new ArrayList<>();
        int direction = -1;
        int first = 0;
        int limit = 0;
        for (int face = 0; face <= vertices / 4; face++) {
            int place = data.position() + face * 4 * VERTEX;
            int now = face == vertices / 4 ? -1 : direction(data, place);
            if (now != direction) {
                if (direction >= 0) {
                    if (parts.size() == MOST_PARTS) {
                        return null;
                    }
                    // A lowered corner is stored as a part of the next block, hence the whole block.
                    parts.add(new Part(direction, first, face - first,
                        direction % 2 == 0 ? limit + 1 + MARGIN : limit - MARGIN));
                }
                direction = now;
                first = face;
                limit = now % 2 == 0 ? Integer.MIN_VALUE : Integer.MAX_VALUE;
            }
            if (now >= 0 && now < ALWAYS) {
                int plane = coordinate(data, place, now);
                limit = now % 2 == 0 ? Math.max(limit, plane) : Math.min(limit, plane);
            }
        }
        return new Faces(parts);
    }

    /** The direction of a face, or ALWAYS if it is not a flat side of a box. */
    private static int direction(ByteBuffer data, int place) {
        int direction = data.get(place + 13);
        // Only boxes have the small offsets in the upper half of the light.
        if (direction < 0 || direction >= ALWAYS || data.get(place + 7) == 0) {
            return ALWAYS;
        }
        int plane = coordinate(data, place, direction);
        for (int corner = 1; corner < 4; corner++) {
            if (coordinate(data, place + corner * VERTEX, direction) != plane) {
                return ALWAYS;
            }
        }
        return plane > Short.MAX_VALUE ? ALWAYS : direction;
    }

    private static int coordinate(ByteBuffer data, int place, int direction) {
        int axis = switch (direction / 2) {
            case 0 -> 1;
            case 1 -> 2;
            default -> 0;
        };
        return Short.toUnsignedInt(data.getShort(place + 2 * axis));
    }

    /**
     * Finds what has to be drawn. The camera position is relative to the corner of the section.
     *
     * @param ranges gets the first face and the number of faces of each range
     * @return the number of ranges
     */
    public int visible(float x, float y, float z, int[] ranges) {
        int count = 0;
        for (Part part : parts) {
            if (!part.visible(x, y, z)) {
                continue;
            }
            int end = count == 0 ? 0 : ranges[2 * count - 2] + ranges[2 * count - 1];
            if (count > 0 && part.first - end < SMALLEST_GAP) {
                ranges[2 * count - 1] = part.first + part.count - ranges[2 * count - 2];
            } else {
                ranges[2 * count] = part.first;
                ranges[2 * count + 1] = part.count;
                count++;
            }
        }
        return count;
    }

    /** Room for the ranges of any buffer. */
    public static int[] ranges() {
        return new int[2 * MOST_PARTS];
    }
}
