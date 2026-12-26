package io.github.horizoncache;

import org.joml.Matrix4d;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3d;
import org.joml.Vector4d;

/** Where the camera is in a frame, and how the shader pack puts the image into its textures. */
public final class View {
    /** Rotation and projection only: from the surroundings of the camera to the screen. */
    final Matrix4d screen = new Matrix4d();
    final Matrix4d screenInverse = new Matrix4d();
    /** The same, but to the place in the texture and to the depth that is stored there. */
    final Matrix4d stored = new Matrix4d();
    final Matrix4d storedInverse = new Matrix4d();
    /** The same as "stored", but without the offset of the anti-aliasing. */
    final Matrix4d steady = new Matrix4d();
    final Matrix4d steadyInverse = new Matrix4d();
    double x;
    double y;
    double z;
    float zoomX;
    float zoomY;
    int width;
    int height;
    float shareX;
    float shareY;

    /**
     * @param offsetX how far the pack moves the image for its anti-aliasing, 2 is the whole screen
     * @param shareX  part of the texture that the pack uses, for upscaling
     */
    public View set(Matrix4fc modelView, Matrix4fc projection, double x, double y, double z, int width, int height,
                    float offsetX, float offsetY, float shareX, float shareY) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.width = width;
        this.height = height;
        this.shareX = shareX;
        this.shareY = shareY;
        zoomX = projection.m00();
        zoomY = projection.m11();
        screen.set(new Matrix4f(projection)).mul(new Matrix4d(new Matrix4f(modelView)));
        screen.invert(screenInverse);
        // Near is 1 and far is 0 in the depth textures of Iris.
        stored.identity()
            .m00(shareX).m11(shareY)
            .m30(shareX * offsetX + shareX - 1).m31(shareY * offsetY + shareY - 1)
            .m22(-0.5).m32(0.5)
            .mul(screen);
        stored.invert(storedInverse);
        steady.identity()
            .m00(shareX).m11(shareY)
            .m30(shareX - 1).m31(shareY - 1)
            .m22(-0.5).m32(0.5)
            .mul(screen);
        steady.invert(steadyInverse);
        return this;
    }

    void copyFrom(View other) {
        screen.set(other.screen);
        screenInverse.set(other.screenInverse);
        stored.set(other.stored);
        storedInverse.set(other.storedInverse);
        steady.set(other.steady);
        steadyInverse.set(other.steadyInverse);
        x = other.x;
        y = other.y;
        z = other.z;
        zoomX = other.zoomX;
        zoomY = other.zoomY;
        width = other.width;
        height = other.height;
        shareX = other.shareX;
        shareY = other.shareY;
    }

    /** From a place in this image to the same point in another one, both without anti-aliasing offsets. */
    Matrix4f steadyTo(View other) {
        return new Matrix4f(new Matrix4d(other.steady)
            .translate(x - other.x, y - other.y, z - other.z)
            .mul(steadyInverse));
    }

    /** The stored depth of a point this many blocks away in the middle of the screen. */
    float depthOf(double distance) {
        Vector4d far = screenInverse.transform(new Vector4d(0, 0, 1, 1));
        Vector4d near = screenInverse.transform(new Vector4d(0, 0, -1, 1));
        Vector3d direction = new Vector3d(far.x / far.w - near.x / near.w, far.y / far.w - near.y / near.w,
            far.z / far.w - near.z / near.w).normalize(distance);
        Vector4d result = steady.transform(new Vector4d(direction, 1));
        return (float) (result.z / result.w);
    }

    /** Whether the images use the same pixels. Another field of view is fine: sprinting changes it all the time. */
    boolean fits(View other) {
        return width == other.width && height == other.height && shareX == other.shareX && shareY == other.shareY;
    }

    int usedWidth() {
        return Math.max(1, Math.round(width * shareX));
    }

    int usedHeight() {
        return Math.max(1, Math.round(height * shareY));
    }
}
