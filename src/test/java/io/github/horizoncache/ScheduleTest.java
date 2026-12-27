package io.github.horizoncache;

import java.nio.ByteBuffer;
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
    private static final Light LIGHT = light(0.2, 0);
    private static final Schedule.Limits LIMITS = new Schedule.Limits(TENTH, true, 3, 256, false);
    private static final Schedule.Limits BUSY = new Schedule.Limits(TENTH, true, 3, 256, true);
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
        schedule.drawn(OWNER, view, LIGHT, START);
        return schedule;
    }

    private static boolean reuse(Schedule schedule, View now) {
        return schedule.canReuse(OWNER, now, LIGHT, START + 1, LIMITS);
    }

    /** What a shader pack knows about the light: the sun and the rain, and the direction of the light if it is there. */
    private static Light light(double sun, double rain) {
        ByteBuffer data = ByteBuffer.allocate(12);
        data.putFloat(4, (float) sun).putFloat(8, (float) rain);
        Light light = new Light();
        light.read(data, name -> name.equals("sunAngle") ? 4 : name.equals("rainStrength") ? 8 : -1);
        return light;
    }

    /** Whether an image that several frames have used is still good enough. */
    private static boolean later(Schedule schedule, Light light, double seconds) {
        return schedule.canReuse(OWNER, view(100, 0), light, START + (long) (seconds * 1e9), LIMITS);
    }

    private static Schedule used() {
        Schedule schedule = drawn(view(100, 0));
        schedule.reused();
        schedule.reused();
        schedule.reused();
        return schedule;
    }

    private static void checkLight() {
        check(!light(0.2, 0).differs(LIGHT) && !light(0.201, 0.01).differs(LIGHT), "too little to see");
        check(light(0.202, 0).differs(LIGHT) && light(0.2, 0.03).differs(LIGHT), "enough to see");
        check(!light(0.9999, 0).differs(light(0.0001, 0)), "the angle starts again after 1");
        check(light(Double.NaN, 0).differs(LIGHT), "a broken value is not the same");
        check(LIGHT.known(), "there is a sun");
        Light dark = new Light();
        dark.read(ByteBuffer.allocate(4), name -> -1);
        check(!dark.known(), "without a sun");

        check(later(used(), LIGHT, 5), "nothing has changed");
        Schedule schedule = used();
        check(!later(schedule, light(0.21, 0), 0.2) && schedule.cause() == Schedule.Cause.LIGHT, "the sun has moved");
        check(schedule.keepsCamera(), "other light, same camera");
        check(later(used(), light(0.21, 0), 0.05), "but not before the interval");
        check(later(drawn(view(100, 0)), light(0.21, 0), 0.2), "and not before three frames");
        schedule = used();
        check(!later(schedule, LIGHT, 11) && schedule.cause() == Schedule.Cause.AGE, "never older than 10 seconds");
        schedule = used();
        schedule.reused();
        check(!later(schedule, dark, 0.2) && schedule.cause() == Schedule.Cause.AGE, "without a sun, only the time counts");
        check(!later(schedule, dark, 0.2) && schedule.keepsCamera(), "with the same camera too");
        schedule.drawnAgain(OWNER, light(0.21, 0), START);
        check(schedule.saved().x == 100 && !schedule.canReuse(OWNER, view(102, 0), LIGHT, START, LIMITS)
            && !schedule.keepsCamera(), "after a movement, the camera of now is used");
    }

    /** A rate that somebody has chosen. */
    private static void checkRates() {
        for (int hundredths : Settings.REFRESH) {
            if (hundredths == 0) {
                continue;
            }
            Schedule schedule = drawn(view(100, 0));
            Light old = LIGHT;
            int redraws = 0;
            for (int frame = 1; frame <= 60 * 60; frame++) {
                long time = START + frame * 1_000_000_000L / 60;
                // The sun needs 20 minutes for a day.
                Light now = light(0.2 + frame / 60.0 / 1200, 0);
                Schedule.Limits limits = new Schedule.Limits(hundredths * 10_000_000L, false, 3, 256, false);
                if (schedule.canReuse(OWNER, view(100, 0), now, time, limits)) {
                    schedule.reused();
                } else {
                    check(schedule.cause() == Schedule.Cause.AGE && schedule.keepsCamera(), "only the time counts");
                    schedule.drawnAgain(OWNER, now, time);
                    redraws++;
                }
            }
            double wanted = 6000.0 / hundredths;
            check(redraws >= 0.78 * wanted - 1 && redraws <= wanted, hundredths + " gives " + redraws + " in a minute");
        }
        Schedule.Limits slow = new Schedule.Limits(30_000_000_000L, false, 3, 256, false);
        check(used().canReuse(OWNER, view(100, 0), light(0.21, 0), START + 10 * TENTH, slow), "the sun waits");
        Schedule schedule = used();
        check(!schedule.canReuse(OWNER, view(100, 0), light(0.7, 0), START + 2 * TENTH, slow)
            && schedule.cause() == Schedule.Cause.LIGHT, "another time of the day does not");
        check(!used().canReuse(OWNER, view(102, 0), LIGHT, START + 1, slow), "nor does a movement");
        check(used().isComplete(0, true, START + 5 * TENTH, slow) && !used().isComplete(0, true, START + 11 * TENTH, slow),
            "other terrain waits for a second at most");
    }

    /** A frame that has drawn the shadows again. */
    private static void checkTurns() {
        Light other = light(0.21, 0);
        long time = START + 2 * TENTH;
        Schedule schedule = used();
        check(schedule.canReuse(OWNER, view(100, 0), other, time, BUSY), "other light waits");
        check(!schedule.canReuse(OWNER, view(100, 0), other, time, LIMITS), "for one frame");
        check(used().isComplete(0, true, time, BUSY) && !used().isComplete(0, true, time, LIMITS), "so does other terrain");
        check(!used().isComplete(0.75, false, time, BUSY), "but nothing that is missing");
        check(!used().canReuse(OWNER, view(100, 90, -7, 10, 0, 60, 0, 1), LIGHT, time, BUSY), "or a zoom");
        check(!new Schedule().canReuse(OWNER, view(100, 0), LIGHT, time, BUSY), "or a first image");
        boolean waited = false;
        for (double x = 100; x < 110; x += 0.01) {
            boolean busy = used().canReuse(OWNER, view(x, 0), LIGHT, time, BUSY);
            boolean usual = used().canReuse(OWNER, view(x, 0), LIGHT, time, LIMITS);
            check(busy || !usual, "never sooner than usual");
            waited |= busy && !usual;
        }
        check(waited && !used().canReuse(OWNER, view(110, 0), LIGHT, time, BUSY), "a movement waits, but not a far one");

        Shadows shadows = new Shadows();
        check(!shadows.changesTo(false) && !shadows.changesTo(false), "never waits for shadows of every frame");
        check(!shadows.changesTo(true) && !shadows.changesTo(true), "nor for old ones");
        check(shadows.changesTo(false) && !shadows.changesTo(false), "waits once if they are new");
        boolean before = false;
        java.util.Random random = new java.util.Random(5);
        for (int i = 0; i < 10_000; i++) {
            boolean now = shadows.changesTo(random.nextBoolean());
            check(!(before && now), "never twice in a row");
            before = now;
        }
    }

    private static void checkMissing() {
        View first = view(100, 0);
        check(drawn(first).isComplete(0.6, false, START + TENTH, LIMITS), "a new image is kept");
        check(!drawn(first).isComplete(0.75, false, START, LIMITS), "unless it is nearly useless");
        check(!drawn(first).isComplete(0.4, false, START + 6 * TENTH, LIMITS), "an older one is not");
        Schedule schedule = drawn(first);
        reuse(schedule, view(100, 5));
        check(schedule.isComplete(0.2, false, START + TENTH / 2, LIMITS), "while turning");
        schedule.canReuse(OWNER, view(100, 5), LIGHT, START + 2 * TENTH, LIMITS);
        check(!schedule.isComplete(0.2, false, START + 2 * TENTH, LIMITS)
            && schedule.cause() == Schedule.Cause.MISSING && !schedule.keepsCamera(), "after turning");
        check(drawn(first).isComplete(0, true, START + 2 * TENTH, LIMITS), "new terrain waits for three frames");
        schedule = used();
        check(!schedule.isComplete(0, true, START + 2 * TENTH, LIMITS) && schedule.cause() == Schedule.Cause.CHANGED
            && schedule.keepsCamera(), "new terrain");
    }

    private static void checkReasons() {
        View first = view(100, 0);
        check(!reuse(new Schedule(), first), "nothing is saved");
        check(reuse(drawn(first), first), "nothing has changed");
        check(!drawn(first).canReuse(new Object(), first, LIGHT, START, LIMITS), "another pipeline");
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
    }

    private static int framesPerImage(int rate, int hundredths) {
        Schedule schedule = drawn(view(100, 0));
        int frames = 1;
        while (schedule.canReuse(OWNER, view(100, 0), LIGHT, START + frames * 1_000_000_000L / rate,
            new Schedule.Limits(hundredths * 10_000_000L, false, 3, 256, false))) {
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
        check(Files.exists(file) && settings.enabled && settings.start == 256 && settings.interval == 25
            && settings.steady && settings.needed && settings.pixels == 10 && settings.skipHidden && settings.plants == 0, "defaults");
        Files.writeString(file, "enabled=false\nstart_blocks=400\nseconds=0.37\npixels=99\nmeasure=true\nsteady=false\nonly_if_needed=false\nskip_hidden_faces=false\nplants_blocks=300\n");
        Files.setLastModifiedTime(file, FileTime.fromMillis(1));
        settings.refresh(1);
        check(settings.enabled, "not read again at once");
        settings.refresh(2_000_000_000L);
        check(!settings.enabled && settings.start == 384 && settings.interval == 35 && settings.pixels == 24
            && !settings.steady && !settings.needed && !settings.skipHidden && settings.plants == 256 && settings.measure && !settings.show, "steps and limits of the menu");
        Files.writeString(file, "enabled=true\nseconds=abc\n");
        Files.setLastModifiedTime(file, FileTime.fromMillis(2));
        settings.refresh(4_000_000_000L);
        check(!settings.enabled && settings.interval == 35, "a broken file changes nothing");
        settings.save();
        Settings again = new Settings(file);
        again.refresh(0);
        check(again.start == 384 && again.interval == 35 && again.measure && again.plants == 256
            && !again.steady && !again.needed && !again.skipHidden, "saved and read");
        // Version 0.1.0 counted frames, and wrote 1 for "never reuse".
        int[][] old = {{1, 0}, {3, 5}, {5, 10}, {7, 10}, {15, 25}};
        for (int[] pair : old) {
            Files.writeString(file, "frames=" + pair[0] + "\n");
            Settings converted = new Settings(file);
            converted.refresh(0);
            check(converted.interval == pair[1], pair[0] + " frames became " + converted.interval);
        }
        int[][] pixels = {{3, 10}, {5, 5}};
        for (int[] pair : pixels) {
            Files.writeString(file, "pixels=" + pair[0] + "\nkeep=true\n");
            Settings converted = new Settings(file);
            converted.refresh(0);
            check(converted.pixels == pair[1] && converted.needed, "the old default was 3");
        }
        Files.writeString(file, "seconds=9\nframes=3\n");
        Settings limited = new Settings(file);
        limited.refresh(0);
        check(limited.interval == 100, "one second is the most");
        check(limited.refresh == 0 && limited.automatic() && limited.shortest() == 100, "automatic by default");
        String[][] rates = {{"auto", "0"}, {"0", "0"}, {"0.01", "5"}, {"0.1", "10"}, {"4", "300"}, {"5", "500"}, {"99", "3000"}};
        for (String[] pair : rates) {
            Files.writeString(file, "refresh_seconds=" + pair[0] + "\nseconds=0\n");
            Settings fixed = new Settings(file);
            fixed.refresh(0);
            check(fixed.refresh == Integer.parseInt(pair[1]), pair[0] + " seconds became " + fixed.refresh);
            check(fixed.automatic() == (fixed.refresh == 0) && fixed.shortest() == fixed.refresh, "the fixed rate wins");
            fixed.save();
            Settings same = new Settings(file);
            same.refresh(0);
            check(same.refresh == fixed.refresh, "the rate is saved");
        }
        for (int i = 0; i < Settings.REFRESH.length; i++) {
            check(Settings.refreshStep(Settings.REFRESH[i]) == i, "every step of the menu is found again");
        }
    }

    public static void main(String[] arguments) throws Exception {
        checkReasons();
        checkLight();
        checkMissing();
        checkTurns();
        checkRates();
        checkMatrices();
        checkCoverage();
        checkSettings();
        System.out.println(checks + " checks passed");
    }
}
