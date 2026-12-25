package io.github.horizoncache;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Properties;

/** The settings and their file. Changes of the file are picked up while the game runs. */
public final class Settings {
    private static final long CHECK_INTERVAL = 1_000_000_000L;

    private final Path file;
    private FileTime modified;
    private long nextCheck;
    private boolean checked;

    public boolean enabled = true;
    public int start = 256;
    public int frames = 5;
    public int pixels = 3;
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

                # The saved terrain is drawn again after this many frames. 1 means every frame.
                # Only odd numbers, because the anti-aliasing of shader packs repeats after 8.
                frames=%d

                # It is drawn again earlier if moving has shifted something by this many pixels.
                pixels=%d

                # Writes to the log every 10 seconds how long the graphics card needs for the
                # terrain of Distant Horizons. Works with enabled=false too, to compare.
                measure=%s

                # Colours everything that comes from the saved image.
                show=%s
                """.formatted(enabled, start, frames, pixels, measure, show));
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
        int newFrames = number(values, "frames", frames, 1, 15);
        int newPixels = number(values, "pixels", pixels, 1, 10);
        enabled = flag(values, "enabled", enabled);
        measure = flag(values, "measure", measure);
        show = flag(values, "show", show);
        // The menu has steps of 64 blocks and odd numbers of frames.
        start = newStart / 64 * 64;
        frames = (newFrames - 1) / 2 * 2 + 1;
        pixels = newPixels;
    }

    private static int number(Properties values, String key, int fallback, int low, int high) {
        return Math.clamp(Integer.parseInt(values.getProperty(key, String.valueOf(fallback)).trim()), low, high);
    }

    private static boolean flag(Properties values, String key, boolean fallback) {
        return Boolean.parseBoolean(values.getProperty(key, String.valueOf(fallback)).trim());
    }
}
