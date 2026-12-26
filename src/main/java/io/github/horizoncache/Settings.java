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

    private final Path file;
    private FileTime modified;
    private long nextCheck;
    private boolean checked;

    public boolean enabled = true;
    public int start = 256;
    /** Hundredths of a second. */
    public int interval = 10;
    public int pixels = 3;
    public boolean steady = true;
    public boolean keep = true;
    public boolean skipHidden = true;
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

                # The saved terrain is drawn again after this many seconds, up to 1. 0 means every
                # frame. An image is always used for at least three frames.
                seconds=%s

                # It is drawn again earlier if moving has shifted something by this many pixels.
                pixels=%d

                # Draws the terrain without the small offset that shader packs give each frame. Without
                # this, every redraw hits other faces, and distant trees and hills flicker.
                steady=%s

                # When you move, a redraw keeps the pixels that the last image already has of the same
                # terrain. Without this, distant faces flicker while you move. Needs steady=true.
                keep=%s

                # Does not send faces of distant terrain that point away from you. Does not change
                # the image. Works with enabled=false too.
                skip_hidden_faces=%s

                # Grass and flowers of Distant Horizons are only drawn up to this many blocks.
                # 0 means no limit. Works with enabled=false too.
                plants_blocks=%d

                # Writes to the log every 10 seconds how long the graphics card needs for the
                # terrain of Distant Horizons. Works with enabled=false too, to compare.
                measure=%s

                # Colours everything that comes from the saved image.
                show=%s
                """.formatted(enabled, start, seconds(interval), pixels, steady, keep, skipHidden, plants, measure, show));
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
        int newPixels = number(values, "pixels", pixels, 1, 10);
        int newPlants = number(values, "plants_blocks", plants, 0, 1024);
        steady = flag(values, "steady", steady);
        keep = flag(values, "keep", keep);
        skipHidden = flag(values, "skip_hidden_faces", skipHidden);
        enabled = flag(values, "enabled", enabled);
        measure = flag(values, "measure", measure);
        show = flag(values, "show", show);
        // The menu has steps of 64 blocks.
        start = newStart / 64 * 64;
        plants = newPlants / 64 * 64;
        interval = newInterval;
        pixels = newPixels;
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
