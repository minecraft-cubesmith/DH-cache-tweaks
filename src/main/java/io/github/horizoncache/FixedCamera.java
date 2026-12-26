package io.github.horizoncache;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.LinkedHashMap;
import java.util.Map;
import net.irisshaders.iris.uniforms.buffer.FrameUniforms;
import org.joml.Matrix3f;
import org.joml.Vector3f;

/**
 * Changes how the shader pack looks at the terrain while the image that is kept is drawn.
 *
 * <p>Which face of a distant tree a pixel hits depends on the exact place of the pixels. Shader packs
 * move them a little in every frame for their anti-aliasing, and walking and turning move them too. An image that
 * is drawn again because the light has changed must hit the same faces as before, so it is drawn
 * without the offset, and from the place and in the direction of the image that it replaces.
 */
final class FixedCamera {
    private static final String OFFSET = "taaOffset";
    private static final String TURN = "gbufferModelView";
    /** Everything that says where the camera is and where it looks, with the number of bytes. */
    private static final Map<String, Integer> VIEW = new LinkedHashMap<>();
    /** Directions that are given as seen from the camera. The first ones are of Iris, the others of the pack. */
    private static final String[] DIRECTIONS = {"sunPosition", "moonPosition", "shadowLightPosition", "upPosition",
        "endFlashPosition", "lightDirView", "sunDirView", "moonDirView", "upDirView", "cloudLightDirView"};
    private static final int MATRIX = 64;
    private static final int VECTOR = 12;

    static {
        VIEW.put(TURN, MATRIX);
        VIEW.put("gbufferModelViewInverse", MATRIX);
        VIEW.put("dhProjection", MATRIX);
        VIEW.put("dhProjectionInverse", MATRIX);
        VIEW.put("cameraPosition", VECTOR);
        VIEW.put("cameraPositionInt", VECTOR);
        VIEW.put("cameraPositionFract", VECTOR);
        VIEW.put("eyePosition", VECTOR);
    }

    private final ByteBuffer view = ByteBuffer.allocateDirect(VIEW.size() * MATRIX).order(ByteOrder.nativeOrder());
    private ByteBuffer changed;
    private GpuBuffer unused;
    private FrameUniforms current;

    /** Whether the shader pack has an offset that can be taken away. */
    static boolean hasOffset(FrameUniforms uniforms) {
        return place(uniforms, OFFSET) >= 0;
    }

    /** Whether the camera can be moved. */
    static boolean canMove(FrameUniforms uniforms) {
        return place(uniforms, TURN) >= 0 && place(uniforms, "dhProjection") >= 0;
    }

    /** Where a value is in the buffer, or -1. */
    static int place(FrameUniforms uniforms, String name) {
        var uniform = uniforms.getLayout().uniforms().get(name);
        return uniform == null ? -1 : uniform.offset();
    }

    /** Remembers the camera of this frame. */
    void remember(FrameUniforms uniforms) {
        int saved = 0;
        for (var value : VIEW.entrySet()) {
            int place = place(uniforms, value.getKey());
            if (place >= 0) {
                view.put(saved, uniforms.data(), place, value.getValue());
            }
            saved += MATRIX;
        }
    }

    /**
     * What is drawn after this has no offset.
     *
     * @param back whether it is also seen like it was remembered
     */
    void begin(FrameUniforms uniforms, boolean steady, boolean back) {
        if (!steady && !back) {
            return;
        }
        ByteBuffer data = uniforms.data();
        int size = data.capacity();
        if (changed == null || changed.capacity() != size) {
            changed = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
        }
        changed.clear();
        changed.put(0, data, 0, size);
        if (steady) {
            changed.putLong(place(uniforms, OFFSET), 0);
        }
        if (back) {
            goBack(uniforms);
        }
        write(uniforms, changed);
        current = uniforms;
    }

    private void goBack(FrameUniforms uniforms) {
        ByteBuffer data = uniforms.data();
        // From the camera of now to the world, and on to the camera of the image.
        Matrix3f now = rotation(data, place(uniforms, TURN));
        Matrix3f change = rotation(view, 0).mul(now.transpose());
        Vector3f direction = new Vector3f();
        for (String name : DIRECTIONS) {
            int place = place(uniforms, name);
            if (place >= 0) {
                change.transform(direction.set(data.getFloat(place), data.getFloat(place + 4), data.getFloat(place + 8)));
                changed.putFloat(place, direction.x).putFloat(place + 4, direction.y).putFloat(place + 8, direction.z);
            }
        }
        int saved = 0;
        for (var value : VIEW.entrySet()) {
            int place = place(uniforms, value.getKey());
            if (place >= 0) {
                changed.put(place, view, saved, value.getValue());
            }
            saved += MATRIX;
        }
    }

    /** The upper left part of a matrix with four columns. */
    private static Matrix3f rotation(ByteBuffer data, int place) {
        return new Matrix3f(data.getFloat(place), data.getFloat(place + 4), data.getFloat(place + 8),
            data.getFloat(place + 16), data.getFloat(place + 20), data.getFloat(place + 24),
            data.getFloat(place + 32), data.getFloat(place + 36), data.getFloat(place + 40));
    }

    /** Everything after this is seen like the shader pack wants it again. */
    void end() {
        if (current == null) {
            return;
        }
        ByteBuffer data = current.data();
        changed.clear();
        changed.put(0, data, 0, changed.capacity());
        write(current, changed);
        current = null;
    }

    private void write(FrameUniforms uniforms, ByteBuffer data) {
        CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
        if (unused == null) {
            unused = RenderSystem.getDevice().createBuffer(() -> "Horizon Cache / wait", GpuBuffer.USAGE_COPY_DST, 8);
        }
        // The game lets everything finish after a copy, but not before one. Earlier passes may still
        // read the old values, so this copy comes first.
        encoder.writeToBuffer(unused.slice(), ByteBuffer.allocateDirect(8));
        encoder.writeToBuffer(uniforms.snapshot().slice(0, data.capacity()), data);
    }
}
