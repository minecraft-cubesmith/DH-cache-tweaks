package io.github.horizoncache;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Locale;
import java.util.Properties;

/** The settings and their file. Changes of the file are picked up while the game runs. */
public final class Settings {
    private static final long CHECK_INTERVAL = 1_000_000_000L;

    /** The menu has steps of this many hundredths of a second. */
    static final int STEP = 5;
    static final int LONGEST = 100;
    /** What the menu offers for a fixed refresh, in hundredths of a second. 0 redraws when something changes. */
    static final int[] REFRESH = {0, 5, 10, 20, 25, 50, 100, 200, 300, 500, 1000, 2000, 3000};

    private final Path file;
    private FileTime modified;
    private long nextCheck;
    private boolean checked;

    public boolean enabled = true;
    public int start = 256;
    /** Hundredths of a second. */
    public int interval = 25;
    public int pixels = 10;
    /** One of {@link #REFRESH}. */
    public int refresh = 0;
    public boolean steady = true;
    public boolean needed = true;
    public boolean takeTurns = true;
    public boolean water = true;
    public boolean skipHidden = true;
    public boolean skipCovered = true;
    /** In blocks. 0 is without a limit. */
    public int plants = 0;
    public boolean measure = false;
    public boolean show = false;

    public Settings(Path file) {
        this.file = file;
    }

    /** Reads the file again if it has changed. Looks at most once per second. */
    public void refresh(long now) {
        if (checked && now - nextCheck < 0) {
            return;
        }
        checked = true;
        nextCheck = now + CHECK_INTERVAL;
        try {
            if (Files.notExists(file)) {
                save();
                return;
            }
            FileTime current = Files.getLastModifiedTime(file);
            if (!current.equals(modified)) {
                modified = current;
                load();
            }
        } catch (IOException | IllegalArgumentException exception) {
            System.out.println("[Horizon Cache] Cannot read " + file + ": " + exception);
        }
    }

    /** Shortest time between two redraws without a movement, in hundredths of a second. 0 is every frame. */
    int shortest() {
        return refresh > 0 ? refresh : interval;
    }

    /** Whether to draw again only if something has changed. */
    boolean automatic() {
        return refresh == 0 && needed;
    }

    /** Where a time is in the list of the menu, or the closest one. */
    static int refreshStep(int hundredths) {
        int best = 0;
        for (int i = 0; i < REFRESH.length; i++) {
            if (Math.abs(REFRESH[i] - hundredths) < Math.abs(REFRESH[best] - hundredths)) {
                best = i;
            }
        }
        // Only "auto" and 0 mean automatic.
        return hundredths > 0 ? Math.max(best, 1) : 0;
    }

    /** Writes the current values. */
    public void save() {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Files.writeString(file, """
                # Horizon Cache. Changes apply within a second, no restart needed.
                # The same settings are in the video settings.

                enabled=%s

                # Terrain of Distant Horizons beyond this many blocks is saved. Terrain within
                # the normal render distance never is.
                start_blocks=%d

                # How often the saved terrain and water are drawn again. auto uses the two settings below.
                # A number of seconds is a fixed rate instead: 0.05, 0.1, 0.2, 0.25, 0.5, 1, 2, 3, 5, 10,
                # 20 or 30. Moving still draws them again when needed.
                refresh_seconds=%s

                # Draws the terrain again only if the light or the terrain has changed, or if you have
                # moved. Without this, it is drawn again after the time below.
                only_if_needed=%s

                # The saved terrain is not drawn again before this many seconds, up to 1, unless you
                # move. 0 means every frame. An image is always used for at least three frames.
                seconds=%s

                # It is drawn again earlier if moving has shifted something by this many pixels.
                pixels=%d

                # Draws the terrain without the small offset that shader packs give each frame, and
                # in the same direction again if only the light has changed. Without this, every
                # redraw hits other faces, and distant trees and hills flicker.
                steady=%s

                # Waits one frame if the mod Shadow Pause has just drawn the shadows again, so that
                # one frame does not have to do both.
                take_turns=%s

                # Saves the image of distant water too. If the water of the shader pack has waves, they
                # move in steps beyond start_blocks. Needs a pack made by vanilla-plus-dh-patcher.
                water=%s

                # Does not send faces of distant terrain that point away from you. Does not change
                # the image. Works with enabled=false too.
                skip_hidden_faces=%s

                # Does not send terrain and water of Distant Horizons where the shader pack shows only
                # chunks. Does not change the image. Needs a pack made by vanilla-plus-dh-patcher.
                # Works with enabled=false too.
                skip_covered=%s

                # Grass and flowers of Distant Horizons are only drawn up to this many blocks.
                # 0 means no limit. Works with enabled=false too.
                plants_blocks=%d

                # Writes to the log every 10 seconds how long the graphics card needs for the
                # terrain of Distant Horizons. Works with enabled=false too, to compare.
                measure=%s

                # Colours everything that comes from the saved image.
                show=%s
                """.formatted(enabled, start, refresh == 0 ? "auto" : seconds(refresh), needed, seconds(interval), pixels, steady, takeTurns, water,
                    skipHidden, skipCovered, plants, measure, show));
            modified = Files.getLastModifiedTime(file);
        } catch (IOException exception) {
            System.out.println("[Horizon Cache] Cannot write " + file + ": " + exception);
        }
    }

    private void load() throws IOException {
        Properties values = new Properties();
        try (Reader reader = Files.newBufferedReader(file)) {
            values.load(reader);
        }
        int newStart = number(values, "start_blocks", start, 128, 1024);
        int newInterval = interval(values);
        int newRefresh = refresh(values);
        int newPixels = number(values, "pixels", pixels, 1, 24);
        int newPlants = number(values, "plants_blocks", plants, 0, 1024);
        steady = flag(values, "steady", steady);
        needed = flag(values, "only_if_needed", needed);
        takeTurns = flag(values, "take_turns", takeTurns);
        water = flag(values, "water", water);
        skipHidden = flag(values, "skip_hidden_faces", skipHidden);
        skipCovered = flag(values, "skip_covered", skipCovered);
        enabled = flag(values, "enabled", enabled);
        measure = flag(values, "measure", measure);
        show = flag(values, "show", show);
        // The menu has steps of 64 blocks.
        start = newStart / 64 * 64;
        plants = newPlants / 64 * 64;
        interval = newInterval;
        refresh = newRefresh;
        // Up to version 0.5.0, 3 was the default. It drew again more often than anyone can see.
        boolean old = !values.containsKey("only_if_needed") && newPixels == 3;
        pixels = old ? 10 : newPixels;
    }

    private int refresh(Properties values) {
        String text = values.getProperty("refresh_seconds");
        if (text == null) {
            return refresh;
        }
        return text.trim().equalsIgnoreCase("auto") ? 0
            : REFRESH[refreshStep((int) Math.clamp(Math.round(Double.parseDouble(text.trim()) * 100), 0, 3000))];
    }

    private int interval(Properties values) {
        String seconds = values.getProperty("seconds");
        double hundredths = interval;
        if (seconds != null) {
            hundredths = Double.parseDouble(seconds.trim()) * 100;
        } else if (values.getProperty("frames") != null) {
            // Version 0.1.0 counted frames. Most people run into the limit of 60 per second.
            int frames = number(values, "frames", 1, 1, 15);
            hundredths = frames < 2 ? 0 : Math.max(STEP, frames * 100 / 60.0);
        }
        return Math.clamp(Math.round(hundredths / STEP) * STEP, 0, LONGEST);
    }

    /** The way a number of hundredths is written in the file and in the menu. */
    static String seconds(int hundredths) {
        return String.format(Locale.ROOT, "%.2f", hundredths / 100.0);
    }

    private static int number(Properties values, String key, int fallback, int low, int high) {
        return Math.clamp(Integer.parseInt(values.getProperty(key, String.valueOf(fallback)).trim()), low, high);
    }

    private static boolean flag(Properties values, String key, boolean fallback) {
        return Boolean.parseBoolean(values.getProperty(key, String.valueOf(fallback)).trim());
    }
}
