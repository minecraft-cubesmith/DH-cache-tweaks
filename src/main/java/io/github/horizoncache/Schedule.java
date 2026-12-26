package io.github.horizoncache;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Vector4d;

/**
 * Decides how long the saved image of distant terrain is good enough, and what it misses.
 * This class knows neither Iris nor Distant Horizons, so that it can be tested alone.
 */
public final class Schedule {
    /** Why distant terrain is drawn again. */
    public enum Cause {
        /** Nothing is saved, or it belongs to other textures. */
        NEW,
        /** The image was used for as long as the settings allow. */
        AGE,
        /** The sun, the weather or something else that changes the light. */
        LIGHT,
        /** Distant Horizons has other terrain for a place that the image shows. */
        CHANGED,
        /** The camera has moved so far that hills hide other things now. */
        MOVED,
        /** The field of view has changed. */
        ZOOMED,
        /** Too much terrain has appeared that is not in the image, for example after a turn. */
        MISSING
    }

    /** With more than this share of new terrain, saving the rest is not worth it. */
    static final double MOST_MISSING = 0.7;
    /** The same for an image that is not new any more. New ones look a little different, so they should be rare. */
    static final double MOST_MISSING_LATER = 0.35;
    static final long LATER = 500_000_000L;
    /** The same if the camera does not move any more. What is missing is drawn in every frame. */
    static final double MOST_MISSING_STILL = 0.1;
    /** Nanoseconds without movement after which the camera counts as standing still. */
    static final long STILL = 100_000_000L;
    /** Shader packs may calculate their light with a delay, so an image never becomes older. */
    static final long OLDEST = 10_000_000_000L;
    /** Other terrain never waits longer than this, even if the image is refreshed less often. */
    static final long LONGEST_CHANGED = 1_000_000_000L;
    /** The same for sudden changes of the light. */
    static final long LONGEST_JUMP = 100_000_000L;

    /**
     * How long the image is good enough.
     *
     * @param interval in nanoseconds
     * @param needed   whether the light is looked at after the interval, instead of drawing again
     * @param pixels   how far something may move
     * @param start    how far away the closest terrain in the image is, in blocks
     * @param busy     whether this frame already has other work, so that another image should wait for the next one
     */
    public record Limits(long interval, boolean needed, int pixels, double start, boolean busy) {
        /** A frame that waits may show something at most half as far again from its place. */
        double farthest() {
            return busy ? 1.5 * pixels : pixels;
        }
    }

    private final View saved = new View();
    private final Vector4d point = new Vector4d();
    private final Vector4d near = new Vector4d();
    private Object owner;
    private boolean usable;
    /** When the image was drawn, in nanoseconds. */
    private long birth;
    /** How many frames have reused it. */
    private int age;
    /** What the last frame saw, and since when the camera has been there. */
    private final View last = new View();
    private long stillSince;
    /** The light in the image. */
    private final Light light = new Light();
    private Cause cause = Cause.NEW;

    /**
     * Looks at everything except for the terrain itself. Has to be called once per frame.
     *
     * @param time the current time in nanoseconds
     */
    public boolean canReuse(Object owner, View now, Light light, long time, Limits limits) {
        if (now.x != last.x || now.y != last.y || now.z != last.z || !now.screen.equals(last.screen)) {
            stillSince = time;
        }
        last.copyFrom(now);
        if (!usable || owner != this.owner || now.width != saved.width || now.height != saved.height
            || now.shareX != saved.shareX || now.shareY != saved.shareY) {
            cause = Cause.NEW;
            return false;
        }
        if (Math.abs(now.zoomX / saved.zoomX - 1) > 0.01 || Math.abs(now.zoomY / saved.zoomY - 1) > 0.01) {
            cause = Cause.ZOOMED;
            return false;
        }
        double dx = now.x - saved.x;
        double dy = now.y - saved.y;
        double dz = now.z - saved.z;
        double moved = Math.sqrt(dx * dx + dy * dy + dz * dz) * now.zoomY * now.usedHeight() / 2 / limits.start;
        if (!(moved <= limits.farthest())) {
            cause = Cause.MOVED;
            return false;
        }
        if (!limits.needed && light.known() && mayChange(time, limits, LONGEST_JUMP) && light.jumps(this.light)) {
            cause = Cause.LIGHT;
            return false;
        }
        if (!mayChange(time, limits, limits.interval)) {
            return true;
        }
        if (!limits.needed || !light.known()) {
            // The anti-aliasing of shader packs moves the image in a pattern of 8 frames. An even number of
            // frames would only ever show some of its places, so an odd one is waited for.
            cause = Cause.AGE;
            return age % 2 != 0;
        }
        if (time - birth >= OLDEST) {
            cause = Cause.AGE;
            return false;
        }
        if (light.differs(this.light)) {
            cause = Cause.LIGHT;
            return false;
        }
        return true;
    }

    /**
     * Whether the image is old enough for another one without a movement. This also keeps it for two
     * frames if a single frame already takes longer than the interval, and for one more in a busy frame.
     */
    private boolean mayChange(long time, Limits limits, long longest) {
        return !limits.busy && time - birth >= Math.min(limits.interval, longest) && age >= 2;
    }

    /**
     * Looks at the terrain that the image does not have.
     *
     * @param missing share of the distant terrain that is not in the image
     * @param changed whether the image shows a place where the terrain is another one now
     */
    public boolean isComplete(double missing, boolean changed, long time, Limits limits) {
        if (missing > MOST_MISSING || missing > MOST_MISSING_LATER && time - birth >= LATER
            || missing > MOST_MISSING_STILL && time - stillSince >= STILL) {
            cause = Cause.MISSING;
            return false;
        }
        if (changed && mayChange(time, limits, LONGEST_CHANGED)) {
            cause = Cause.CHANGED;
            return false;
        }
        return true;
    }

    /**
     * Whether the next image should have the camera of the last one. Its pixels hit the same faces then,
     * and only what has changed gets another colour.
     */
    public boolean keepsCamera() {
        return cause == Cause.AGE || cause == Cause.LIGHT || cause == Cause.CHANGED;
    }

    /** Remembers a new image. */
    public void drawn(Object owner, View now, Light light, long time) {
        saved.copyFrom(now);
        drawnAgain(owner, light, time);
    }

    /** Remembers a new image with the camera of the last one. */
    public void drawnAgain(Object owner, Light light, long time) {
        this.owner = owner;
        this.light.copyFrom(light);
        usable = true;
        birth = time;
        age = 0;
    }

    /** The camera of the image. */
    View saved() {
        return saved;
    }

    public void reused() {
        age++;
    }

    public void invalidate() {
        usable = false;
        owner = null;
    }

    public Cause cause() {
        return cause;
    }

    /** From a place in the textures of now to the place in the saved ones. */
    public Matrix4f toSaved(View now) {
        return new Matrix4f(new Matrix4d(saved.stored)
            .translate(now.x - saved.x, now.y - saved.y, now.z - saved.z)
            .mul(now.storedInverse));
    }

    /** The other way round. */
    public Matrix4f toNow(View now) {
        return new Matrix4f(new Matrix4d(now.stored)
            .translate(saved.x - now.x, saved.y - now.y, saved.z - now.z)
            .mul(saved.storedInverse));
    }

    /**
     * Whether the saved image shows all of a box that is on the screen now. The coordinates
     * are relative to the camera of now.
     *
     * @param pixels how much may be missing at the border
     */
    public boolean covers(View now, double x0, double y0, double z0, double x1, double y1, double z1, int pixels) {
        double left = Double.POSITIVE_INFINITY;
        double bottom = Double.POSITIVE_INFINITY;
        double right = Double.NEGATIVE_INFINITY;
        double top = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i++) {
            now.screen.transform(point.set((i & 1) == 0 ? x0 : x1, (i & 2) == 0 ? y0 : y1, (i & 4) == 0 ? z0 : z1, 1));
            if (point.w < 1e-3) {
                // The box reaches behind the camera, so its borders are unknown.
                left = bottom = -1;
                right = top = 1;
                break;
            }
            left = Math.min(left, point.x / point.w);
            right = Math.max(right, point.x / point.w);
            bottom = Math.min(bottom, point.y / point.w);
            top = Math.max(top, point.y / point.w);
        }
        left = Math.max(left, -1);
        bottom = Math.max(bottom, -1);
        right = Math.min(right, 1);
        top = Math.min(top, 1);
        if (left >= right || bottom >= top) {
            return true;
        }
        double limitX = 1 + 1e-6 + 2.0 * pixels / now.usedWidth();
        double limitY = 1 + 1e-6 + 2.0 * pixels / now.usedHeight();
        return wasVisible(now, left, bottom, limitX, limitY) && wasVisible(now, right, bottom, limitX, limitY)
            && wasVisible(now, left, top, limitX, limitY) && wasVisible(now, right, top, limitX, limitY);
    }

    /** Whether the saved image reaches to this direction. */
    private boolean wasVisible(View now, double x, double y, double limitX, double limitY) {
        now.screenInverse.transform(near.set(x, y, -1, 1));
        now.screenInverse.transform(point.set(x, y, 1, 1));
        saved.screen.transform(point.set(point.x / point.w - near.x / near.w, point.y / point.w - near.y / near.w,
            point.z / point.w - near.z / near.w, 0));
        return point.w > 0 && Math.abs(point.x) <= point.w * limitX && Math.abs(point.y) <= point.w * limitY;
    }
}
