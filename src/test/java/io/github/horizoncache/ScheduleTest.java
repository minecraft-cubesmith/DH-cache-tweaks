package io.github.horizoncache;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Random;
import org.joml.Matrix4f;
import org.joml.Vector3d;
import org.joml.Vector4d;
import org.joml.Vector4f;

/** Runs without a test framework: {@code java ScheduleTest}. */
public final class ScheduleTest {
    private static final Object OWNER = new Object();
    private static final int WIDTH = 1600;
    private static final int HEIGHT = 900;
    /** The clock of Java can start anywhere, even below zero. */
    private static final long START = Long.MAX_VALUE - 1000;
    private static final long TENTH = 100_000_000L;
    private static int checks;

    private static void check(boolean value, String name) {
        checks++;
        if (!value) {
            throw new AssertionError(name);
        }
    }

    private static View view(double x, double y, double z, double pitch, double yaw, float fov, float jitter, float share) {
        Matrix4f rotation = new Matrix4f().rotateX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(yaw));
        Matrix4f projection = new Matrix4f().setPerspective((float) Math.toRadians(fov), 16 / 9f, 40, 6000);
        return new View().set(rotation, projection, x, y, z, WIDTH, HEIGHT, jitter / WIDTH, -jitter / HEIGHT, share, share);
    }

    private static View view(double x, double yaw) {
        return view(x, 90, -7, 10, yaw, 70, 0, 1);
    }

    private static Schedule drawn(View view) {
        Schedule schedule = new Schedule();
        schedule.drawn(OWNER, view, START);
        return schedule;
    }

    private static boolean reuse(Schedule schedule, View now) {
        return schedule.canReuse(OWNER, now, START + 1, TENTH, 3, 256);
    }

    private static void checkReasons() {
        View first = view(100, 0);
        check(!reuse(new Schedule(), first), "nothing is saved");
        check(reuse(drawn(first), first), "nothing has changed");
        check(!drawn(first).canReuse(new Object(), first, START, TENTH, 3, 256), "another pipeline");
        check(framesPerImage(60, 10) == 7, "0.1 seconds are 6 frames, but the number has to be odd");
        check(framesPerImage(60, 100) == 61, "one second");
        check(framesPerImage(144, 10) == 15, "a faster screen");
        check(framesPerImage(10, 10) == 3 && framesPerImage(1, 10) == 3, "three frames are the least");
        Schedule schedule = drawn(first);
        // 3 pixels at 256 blocks with 70 degrees and 900 lines are 1.2 blocks.
        check(reuse(drawn(first), view(101.1, 0)), "walked a little");
        schedule = drawn(first);
        check(!reuse(schedule, view(101.3, 0)) && schedule.cause() == Schedule.Cause.MOVED, "walked further");
        schedule = drawn(first);
        check(!reuse(schedule, view(100, 90, -7, 10, 0, 60, 0, 1)) && schedule.cause() == Schedule.Cause.ZOOMED, "zoomed");
        check(!reuse(drawn(first), view(100, 90, -7, 10, 0, 70, 0, 0.5f)), "other render scale");
        check(!reuse(drawn(first), view(Double.NaN, 0)), "a broken position does not count as close");
        check(reuse(drawn(first), view(100, 90)), "turning is left to the check of the terrain");
        schedule = drawn(first);
        schedule.invalidate();
        check(!reuse(schedule, first), "forgotten");
        schedule = drawn(first);
        check(schedule.follows(view(100, 30)), "pixels are kept after a turn");
        check(!schedule.follows(view(100, 90, -7, 10, 0, 60, 0, 1)), "but not after zooming");
        for (int i = 0; i < SavedImage.ROUNDS; i++) {
            check(schedule.follows(first), "kept pixels are renewed bit by bit");
        }
        check(!schedule.follows(first), "nothing to do after standing still");
    }

    private static int framesPerImage(int rate, int hundredths) {
        Schedule schedule = drawn(view(100, 0));
        int frames = 1;
        while (schedule.canReuse(OWNER, view(100, 0), START + frames * 1_000_000_000L / rate, hundredths * 10_000_000L, 3, 256)) {
            schedule.reused();
            frames++;
        }
        check(schedule.cause() == Schedule.Cause.AGE, "too old");
        return frames;
    }

    /** Places in both images have to belong to the same point in the world. */
    private static void checkMatrices() {
        Random random = new Random(1);
        double worst = 0;
        for (int i = 0; i < 20000; i++) {
            float share = random.nextBoolean() ? 1 : 0.67f;
            double far = random.nextBoolean() ? 0 : 20_000_000;
            View before = view(far + 0.3, 90, -far, random.nextDouble(-80, 80), random.nextDouble(360), 70,
                random.nextFloat(-1, 1), share);
            View now = view(far + 0.3 + random.nextDouble(-1, 1), 90 + random.nextDouble(-1, 1), -far, random.nextDouble(-80, 80),
                random.nextDouble(360), 70, random.nextFloat(-1, 1), share);
            Vector3d world = new Vector3d(random.nextGaussian(), random.nextGaussian() * 0.3, random.nextGaussian())
                .normalize(random.nextDouble(256, 4000)).add(before.x, before.y, before.z);
            Vector4d a = place(before, world);
            Vector4d b = place(now, world);
            if (a == null || b == null) {
                continue;
            }
            Schedule schedule = drawn(before);
            Vector4f there = schedule.toSaved(now).transform(new Vector4f((float) b.x, (float) b.y, (float) b.z, 1));
            Vector4f back = schedule.toNow(now).transform(new Vector4f((float) a.x, (float) a.y, (float) a.z, 1));
            worst = Math.max(worst, Math.abs(there.x / there.w - a.x) * WIDTH / 2);
            worst = Math.max(worst, Math.abs(back.y / back.w - b.y) * HEIGHT / 2);
            check(Math.abs(back.z / back.w - b.z) < 1e-5, "depth " + back.z / back.w + " " + b.z);
            check(b.z > 0 && b.z < 1, "near is 1, far is 0");
            check(b.x <= 2 * share - 1 + 0.01 && b.y <= 2 * share - 1 + 0.01, "inside the used corner");
        }
        check(worst < 0.05, "wrong by " + worst + " pixels");
        System.out.printf("largest error of the matrices: %.4f pixels%n", worst);
    }

    /** What the vertex shader of the pack does. */
    private static Vector4d place(View view, Vector3d world) {
        Vector4d point = view.screen.transform(new Vector4d(world.x - view.x, world.y - view.y, world.z - view.z, 1));
        if (point.w <= 0 || Math.abs(point.x) > point.w || Math.abs(point.y) > point.w) {
            return null;
        }
        point = view.stored.transform(new Vector4d(world.x - view.x, world.y - view.y, world.z - view.z, 1));
        return point.div(point.w);
    }

    /** Compares the quick test of boxes with many points inside of them. */
    private static void checkCoverage() {
        Random random = new Random(2);
        int covered = 0;
        int needless = 0;
        int visible = 0;
        for (int i = 0; i < 6000; i++) {
            double pitch = random.nextDouble(-60, 60);
            double yaw = random.nextDouble(360);
            View before = view(0, 90, 0, pitch, yaw, 70, 0, 1);
            View now = view(0, 90, 0, pitch + random.nextGaussian() * 2, yaw + random.nextGaussian() * 4, 70, 0, 1);
            double size = 64 << random.nextInt(4);
            double angle = random.nextDouble(2 * Math.PI);
            double distance = 256 + random.nextDouble(6) * size;
            double x = Math.cos(angle) * distance;
            double z = Math.sin(angle) * distance;
            boolean result = drawn(before).covers(now, x, -154, z, x + size, 230, z + size, 0);
            boolean seen = false;
            boolean inside = true;
            for (int j = 0; j < 1331; j++) {
                Vector4d point = new Vector4d(x + size * (j % 11) / 10, -154 + 384 * (j / 11 % 11) / 10.0,
                    z + size * (j / 121) / 10, 1);
                if (onScreen(now, point, 1)) {
                    seen = true;
                    inside &= onScreen(before, point, 1.0001);
                }
            }
            check(inside || !result, "terrain would be missing at the border");
            if (seen) {
                visible++;
                covered += result ? 1 : 0;
                needless += inside && !result ? 1 : 0;
            }
        }
        check(covered > visible / 4, "the test is not useless");
        System.out.printf("small turns: %d of %d visible sections reused, %d drawn without need%n", covered, visible, needless);
        View first = view(0, 0);
        check(drawn(first).covers(first, 300, -154, 0, 364, 230, 64, 0), "without a turn everything is covered");
        check(drawn(first).covers(first, -900, -154, -900, 900, 230, 900, 0), "even around the camera");
        check(!drawn(first).covers(view(0, 180), 0, -154, 300, 64, 230, 364, 3), "behind the camera before");
    }

    private static boolean onScreen(View view, Vector4d point, double limit) {
        Vector4d result = view.screen.transform(new Vector4d(point));
        return result.w > 0 && Math.abs(result.x) <= result.w * limit && Math.abs(result.y) <= result.w * limit;
    }

    private static void checkSettings() throws Exception {
        Path file = Files.createTempDirectory("horizoncache").resolve("config/horizon-cache.properties");
        Settings settings = new Settings(file);
        settings.refresh(0);
        check(Files.exists(file) && settings.enabled && settings.start == 256 && settings.interval == 10
            && settings.steady && settings.keep && settings.skipHidden && settings.plants == 0, "defaults");
        Files.writeString(file, "enabled=false\nstart_blocks=400\nseconds=0.37\npixels=99\nmeasure=true\nsteady=false\nkeep=false\nskip_hidden_faces=false\nplants_blocks=300\n");
        Files.setLastModifiedTime(file, FileTime.fromMillis(1));
        settings.refresh(1);
        check(settings.enabled, "not read again at once");
        settings.refresh(2_000_000_000L);
        check(!settings.enabled && settings.start == 384 && settings.interval == 35 && settings.pixels == 10
            && !settings.steady && !settings.keep && !settings.skipHidden && settings.plants == 256 && settings.measure && !settings.show, "steps and limits of the menu");
        Files.writeString(file, "enabled=true\nseconds=abc\n");
        Files.setLastModifiedTime(file, FileTime.fromMillis(2));
        settings.refresh(4_000_000_000L);
        check(!settings.enabled && settings.interval == 35, "a broken file changes nothing");
        settings.save();
        Settings again = new Settings(file);
        again.refresh(0);
        check(again.start == 384 && again.interval == 35 && again.measure && again.plants == 256
            && !again.steady && !again.keep && !again.skipHidden, "saved and read");
        // Version 0.1.0 counted frames, and wrote 1 for "never reuse".
        int[][] old = {{1, 0}, {3, 5}, {5, 10}, {7, 10}, {15, 25}};
        for (int[] pair : old) {
            Files.writeString(file, "frames=" + pair[0] + "\n");
            Settings converted = new Settings(file);
            converted.refresh(0);
            check(converted.interval == pair[1], pair[0] + " frames became " + converted.interval);
        }
        Files.writeString(file, "seconds=9\nframes=3\n");
        Settings limited = new Settings(file);
        limited.refresh(0);
        check(limited.interval == 100, "one second is the most");
    }

    public static void main(String[] arguments) throws Exception {
        checkReasons();
        checkMatrices();
        checkCoverage();
        checkSettings();
        System.out.println(checks + " checks passed");
    }
}
