package io.github.horizoncache;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/** Runs without a test framework: {@code java FacesTest}. */
public final class FacesTest {
    /** Corners of a face as Distant Horizons orders them, for down, up, north, south, west and east. */
    private static final int[][][] CORNERS = {
        {{1, 0}, {1, 1}, {0, 1}, {0, 0}}, {{0, 0}, {0, 1}, {1, 1}, {1, 0}},
        {{0, 0}, {0, 1}, {1, 1}, {1, 0}}, {{1, 0}, {1, 1}, {0, 1}, {0, 0}},
        {{1, 0}, {1, 1}, {0, 1}, {0, 0}}, {{0, 0}, {0, 1}, {1, 1}, {1, 0}}};
    private static int checks;

    /** A side of a box, or a leaf of a plant with direction 6. */
    private record Face(int direction, int plane, int a, int b, int sizeA, int sizeB) {
        int axis() {
            return new int[]{1, 2, 0, 1}[direction / 2];
        }

        /** What the graphics card would keep. */
        boolean faces(double x, double y, double z) {
            if (direction == 6) {
                return true;
            }
            double camera = new double[]{x, y, z}[axis()];
            return direction % 2 == 0 ? camera < plane : camera > plane;
        }
    }

    private static void check(boolean value, String name) {
        checks++;
        if (!value) {
            throw new AssertionError(name);
        }
    }

    private static ByteBuffer write(List<Face> faces) {
        ByteBuffer data = ByteBuffer.allocateDirect(faces.size() * 4 * Faces.VERTEX + 8).order(ByteOrder.nativeOrder());
        data.position(8);
        for (Face face : faces) {
            for (int corner = 0; corner < 4; corner++) {
                int[] c = CORNERS[face.direction % 6][corner];
                int[] position = new int[3];
                position[face.axis()] = face.plane + (face.direction == 6 ? c[1] : 0);
                position[(face.axis() + 1) % 3] = face.a + c[0] * face.sizeA;
                position[(face.axis() + 2) % 3] = face.b + c[1] * face.sizeB;
                for (int value : position) {
                    data.putShort((short) value);
                }
                data.put((byte) 0xF0).put((byte) (face.direction == 6 ? 0 : 0b010100));
                data.putInt(-1).put((byte) 1).put((byte) (face.direction % 6)).putShort((short) 0);
                data.putInt(face.direction == 6 ? 1 << 24 : 0).putInt(0);
            }
        }
        data.position(8);
        return data;
    }

    private static List<Face> section(Random random, int size, boolean plants) {
        List<Face> faces = new ArrayList<>();
        for (int direction = 0; direction < (plants ? 7 : 6); direction++) {
            int count = random.nextInt(4) == 0 ? random.nextInt(5) : random.nextInt(50, 900);
            for (int i = 0; i < count; i++) {
                int high = direction < 2 ? 384 : size;
                faces.add(new Face(direction, random.nextInt(high + 1), random.nextInt(size), random.nextInt(size),
                    random.nextInt(1, 17), random.nextInt(1, 17)));
            }
        }
        return faces;
    }

    private static void checkNothingIsLost() {
        Random random = new Random(3);
        int[] ranges = Faces.ranges();
        long all = 0;
        long sent = 0;
        for (int i = 0; i < 3000; i++) {
            int size = 64 << random.nextInt(5);
            List<Face> section = section(random, size, random.nextBoolean());
            ByteBuffer data = write(section);
            int before = data.position();
            Faces faces = Faces.of(data, section.size() * 4);
            check(data.position() == before, "the buffer is still unread");
            if (faces == null) {
                check(section.size() < Faces.SMALLEST_GAP, "a normal section is understood");
                continue;
            }
            for (int j = 0; j < 8; j++) {
                double x = random.nextDouble(-600, 600 + size);
                double y = random.nextDouble(-20, 400);
                double z = random.nextDouble(-600, 600 + size);
                boolean[] drawn = new boolean[section.size()];
                int count = faces.visible((float) x, (float) y, (float) z, ranges);
                int end = 0;
                for (int k = 0; k < count; k++) {
                    check(ranges[2 * k] >= end && ranges[2 * k + 1] > 0, "in order, without overlap");
                    end = ranges[2 * k] + ranges[2 * k + 1];
                    check(end <= section.size(), "inside of the buffer");
                    for (int n = ranges[2 * k]; n < end; n++) {
                        drawn[n] = true;
                    }
                }
                for (int n = 0; n < drawn.length; n++) {
                    check(drawn[n] || !section.get(n).faces(x, y, z), "a face that can be seen is missing");
                    sent += drawn[n] ? 1 : 0;
                }
                all += drawn.length;
            }
        }
        System.out.printf("random boxes: %.0f %% of the faces are sent%n", 100.0 * sent / all);
        check(sent < all * 0.85, "the test is not useless");
    }

    /** The rule of the shader pack, for one place. */
    private static boolean thrownAway(double x, double y, double z, double radius, double height) {
        return Math.hypot(x, z) < radius && Math.abs(y) < height;
    }

    private static void checkCovered() {
        Random random = new Random(5);
        int covered = 0;
        int possible = 0;
        for (int i = 0; i < 1500; i++) {
            int size = 64 << random.nextInt(2);
            List<Face> section = section(random, size, random.nextBoolean());
            if (section.isEmpty()) {
                continue;
            }
            Bounds bounds = Bounds.of(write(section), section.size() * 4);
            for (int j = 0; j < 40; j++) {
                double height = 16 * random.nextInt(2, 33);
                double radius = height - 8 * random.nextInt(9);
                double x = random.nextDouble(-300, 300);
                double y = random.nextDouble(-450, 50);
                double z = random.nextDouble(-300, 300);
                boolean all = true;
                for (Face face : section) {
                    for (int corner = 0; corner < 4 && all; corner++) {
                        int[] c = CORNERS[face.direction % 6][corner];
                        double[] p = new double[3];
                        p[face.axis()] = face.plane + (face.direction == 6 ? c[1] : 0);
                        p[(face.axis() + 1) % 3] = face.a + c[0] * face.sizeA;
                        p[(face.axis() + 2) % 3] = face.b + c[1] * face.sizeB;
                        all = thrownAway(x + p[0], y + p[1], z + p[2], radius, height);
                    }
                }
                boolean skipped = bounds.isWithin((float) x, (float) y, (float) z, (float) radius, (float) height);
                check(all || !skipped, "something that can be seen is skipped");
                covered += skipped ? 1 : 0;
                possible += all ? 1 : 0;
            }
        }
        System.out.printf("covered sections: %d of %d are skipped%n", covered, possible);
        check(covered > 0.7 * possible && possible > 100, "the test is not useless");
        check(!new Bounds(0, 0, 0, 1, 1, 1).isWithin(0, 0, 0, 0, 100), "an unknown distance skips nothing");
        check(!new Bounds(0, 0, 0, 1, 1, 1).isWithin(0, 0, 0, -16, 100), "a negative distance skips nothing");
        check(Bounds.of(ByteBuffer.allocate(40), 2) == null, "another vertex format is not measured");
        // A flower that begins one block before the corner of its section, and one that begins below it.
        ByteBuffer flower = ByteBuffer.allocate(4 * Faces.VERTEX).order(ByteOrder.nativeOrder());
        for (int corner = 0; corner < 4; corner++) {
            flower.putShort(corner * Faces.VERTEX, (short) (corner % 2 == 0 ? -1 : 1));
            flower.putShort(corner * Faces.VERTEX + 2, (short) (corner < 2 ? -3 : 70));
            flower.putShort(corner * Faces.VERTEX + 4, (short) (corner % 2 == 0 ? -1 : 2));
        }
        Bounds small = Bounds.of(flower, 4);
        check(small.equals(new Bounds(-1, -3, -1, 1, 70, 2)), "places before the corner are negative");
        check(small.isWithin(20, -60, 20, 176, 192), "such a buffer can be covered");
        check(!small.isWithin(-175, -60, 0, 176, 192), "the part before the corner counts");
    }

    private static void checkOddData() {
        Random random = new Random(4);
        List<Face> mixed = section(random, 64, true);
        Collections.shuffle(mixed, random);
        check(Faces.of(write(mixed), mixed.size() * 4) == null, "an unknown order is drawn completely");
        List<Face> section = section(random, 64, false);
        while (section.size() < 200) {
            section = section(random, 64, false);
        }
        check(Faces.of(write(section), section.size() * 4 - 4) == null, "another vertex format is drawn completely");
        // A sloped surface and an error that claims to point down are not trusted.
        ByteBuffer data = write(section);
        for (int face = 0; face < section.size(); face++) {
            data.put(data.position() + face * 4 * Faces.VERTEX + 13, (byte) 9);
        }
        int[] ranges = Faces.ranges();
        int count = Faces.of(data, section.size() * 4).visible(0, 0, 0, ranges);
        check(count == 1 && ranges[0] == 0 && ranges[1] == section.size(), "unknown directions are always drawn");
    }

    public static void main(String[] arguments) {
        checkNothingIsLost();
        checkOddData();
        checkCovered();
        System.out.println(checks + " checks passed");
    }
}
