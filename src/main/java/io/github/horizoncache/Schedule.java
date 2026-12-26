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
        /** The camera has moved so far that hills hide other things now. */
        MOVED,
        /** The field of view has changed. */
        ZOOMED,
        /** Too much terrain has appeared that is not in the image, for example after a turn. */
        MISSING
    }

    /** With more than this share of new terrain, saving the rest is not worth it. */
    static final double MOST_MISSING = 0.35;

    private final View saved = new View();
    private final Vector4d point = new Vector4d();
    private final Vector4d near = new Vector4d();
    private Object owner;
    private boolean usable;
    /** When the image was drawn, in nanoseconds. */
    private long birth;
    /** How many frames have reused it. */
    private int age;
    /** How many images in a row were drawn from the same place. */
    private int still;
    private Cause cause = Cause.NEW;

    /**
     * Looks at everything except for the terrain itself.
     *
     * @param time   the current time in nanoseconds
     * @param oldest how old the image may become, in nanoseconds
     */
    public boolean canReuse(Object owner, View now, long time, long oldest, int pixels, double start) {
        if (!usable || owner != this.owner || now.width != saved.width || now.height != saved.height
            || now.shareX != saved.shareX || now.shareY != saved.shareY) {
            cause = Cause.NEW;
            return false;
        }
        // The anti-aliasing of shader packs moves the image in a pattern of 8 frames. An even number of
        // frames would only ever show some of its places, so an odd one is waited for. This also keeps
        // the image for two frames if a single frame already takes longer than the interval.
        if (time - birth >= oldest && age >= 2 && age % 2 == 0) {
            cause = Cause.AGE;
            return false;
        }
        if (Math.abs(now.zoomX / saved.zoomX - 1) > 0.01 || Math.abs(now.zoomY / saved.zoomY - 1) > 0.01) {
            cause = Cause.ZOOMED;
            return false;
        }
        double dx = now.x - saved.x;
        double dy = now.y - saved.y;
        double dz = now.z - saved.z;
        double moved = Math.sqrt(dx * dx + dy * dy + dz * dz) * now.zoomY * now.usedHeight() / 2 / start;
        if (!(moved <= pixels)) {
            cause = Cause.MOVED;
            return false;
        }
        return true;
    }

    /**
     * Whether a new image should take over what the last one shows. Without any movement, both are
     * the same, but what was taken over earlier is still replaced bit by bit.
     */
    public boolean follows(View now) {
        if (now.width != saved.width || now.height != saved.height || now.shareX != saved.shareX
            || now.shareY != saved.shareY) {
            return false;
        }
        // After zooming in, the old pixels would be too coarse.
        if (Math.abs(now.zoomX / saved.zoomX - 1) > 0.001 || Math.abs(now.zoomY / saved.zoomY - 1) > 0.001) {
            return false;
        }
        still = now.screen.equals(saved.screen) && now.x == saved.x && now.y == saved.y && now.z == saved.z ? still + 1 : 0;
        return still <= SavedImage.ROUNDS;
    }

    public void drawn(Object owner, View now, long time) {
        this.owner = owner;
        saved.copyFrom(now);
        usable = true;
        birth = time;
        age = 0;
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

    public void tooMuchMissing() {
        cause = Cause.MISSING;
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
