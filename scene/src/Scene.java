import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.device.GpuDebugOptions;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.pipeline.*;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.*;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3i;
import com.seibel.distanthorizons.api.objects.util.IDhApiReadOnlyList;
import io.github.horizoncache.HorizonCache;
import java.awt.image.BufferedImage;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import net.irisshaders.iris.compat.dh.DHCompat;
import net.irisshaders.iris.compat.dh.IrisDhVertexBuffer;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.targets.RenderFramebuffer;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.minecraft.client.Camera;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;

/**
 * Runs the mod with the graphics code of the game and compares every frame that reuses the
 * saved image with one that draws everything. Iris, Distant Horizons and the window are
 * replaced by "fakes". See scene.sh.
 */
public final class Scene {
    static final int W = 1600, H = 900, COLUMNS = 32;
    static final double CHUNKS = 192;
    static final String VERTEX = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        layout(std140) uniform Section { mat4 Screen; vec4 Corner; ivec4 Place; };
        layout(std140) uniform Frame { vec4 Jitter; vec4 Sun; mat4 Turn; mat4 Back; mat4 Projection; };
        layout(location = 0) out vec3 scene;
        layout(location = 1) flat out vec3 normal;
        layout(location = 2) flat out vec3 tint;
        float height(ivec2 cell) {
            vec2 p = (vec2(cell) + 0.5) * Corner.w + vec2(Place.xy);
            float h = 62.0 + 26.0 * sin(p.x / 97.0) * cos(p.y / 83.0) + 13.0 * sin(p.x / 31.0 + p.y / 43.0)
                + 110.0 * pow(max(0.0, sin(p.x / 610.0 + 1.0) * sin(p.y / 530.0 + 2.0)), 3.0);
            return floor(h);
        }
        float random(ivec2 p) { return fract(sin(dot(vec2(p % 4096), vec2(12.9898, 78.233))) * 43758.5453); }
        void main() {
            int quad = gl_VertexIndex / 6;
            int corner = int[](0, 1, 2, 2, 1, 3)[gl_VertexIndex % 6];
            vec2 c = vec2(corner & 1, corner >> 1);
            ivec2 cell = ivec2(quad / 5 % 32, quad / 160);
            int side = quad % 5;
            float size = Corner.w;
            float top = height(cell);
            float bottom = top;
            vec3 p;
            tint = top > 125.0 ? vec3(0.55) : vec3(0.25, 0.5, 0.15);
            tint *= 0.8 + 0.4 * random(cell + Place.xy);
            bool tree = Place.z == 1;
            if (tree) {
                // Trunks one block wide, which are the hardest to keep.
                bottom = top;
                top += random(cell * 7 + Place.xy) > 0.94 ? 14.0 : 0.0;
                size = 1.0 * max(1.0, Corner.w / 2.0);
                tint = vec3(0.35, 0.22, 0.1);
            }
            vec2 base = vec2(cell) * Corner.w;
            ivec2 d = ivec2[](ivec2(0), ivec2(1, 0), ivec2(-1, 0), ivec2(0, 1), ivec2(0, -1))[side];
            normal = side == 0 ? vec3(0, 1, 0) : vec3(d.x, 0, d.y);
            if (side == 0) p = vec3(base.x + c.x * size, top, base.y + c.y * size);
            else {
                float low = tree ? bottom : min(top, height(cell + d));
                vec2 along = vec2(abs(d.y), abs(d.x)) * c.x + max(vec2(d), 0.0);
                p = vec3(base.x + along.x * size, mix(low, top, c.y), base.y + along.y * size);
            }
            scene = p + vec3(Corner.x, Corner.y, Corner.z);
            gl_Position = Projection * (Turn * vec4(scene, 1.0));
            gl_Position.xy += gl_Position.w * Jitter.xy;
            gl_Position.xy = gl_Position.xy * Jitter.zw + (Jitter.zw - 1.0) * gl_Position.w;
            gl_Position.z = 0.5 * (gl_Position.w - gl_Position.z);
        }
        """;
    static final String FRAGMENT = """
        #version 330
        #extension GL_ARB_separate_shader_objects : require
        layout(std140) uniform Section { mat4 Screen; vec4 Corner; ivec4 Place; };
        layout(std140) uniform Frame { vec4 Jitter; vec4 Sun; mat4 Turn; mat4 Back; mat4 Projection; };
        layout(location = 0) in vec3 scene;
        layout(location = 1) flat in vec3 normal;
        layout(location = 2) flat in vec3 tint;
        layout(location = 0) out vec4 a;
        layout(location = 1) out vec4 b;
        layout(location = 2) out vec4 c;
        void main() {
            if (length(scene.xz) < 192.0 - 16.0) discard;
            vec3 light = vec3(0.35 + 0.65 * Sun.x * max(0.0, dot(normal, normalize(vec3(0.5, 0.8, 0.3)))));
            a = vec4(tint * light, 1.0);
            b = vec4(normal * 0.5 + 0.5, 1.0);
            c = vec4(1.0, 0.5, 0.25, 1.0);
        }
        """;

    static final class Section implements IDhApiTerrainBufferContainer {
        final int x, z, detail;
        final IrisDhVertexBuffer[] ground = {new IrisDhVertexBuffer(COLUMNS * COLUMNS * 5 * 6)};
        final IrisDhVertexBuffer[] trees = {new IrisDhVertexBuffer(COLUMNS * COLUMNS * 5 * 6)};
        Section(int x, int z, int detail) { this.x = x; this.z = z; this.detail = detail; }
        int size() { return 64 << detail; }
        public IDhApiVertexBufferWrapper[] getVboOpaqueWrappers() { return ground; }
        public IDhApiVertexBufferWrapper[] getVboWithoutSsaoWrappers() { return trees; }
        public byte getDetailLevel() { return (byte) detail; }
        public DhApiVec3i getMinCornerBlockPos() {
            DhApiVec3i v = new DhApiVec3i(); v.x = x; v.y = -64; v.z = z; return v;
        }
    }

    record Terrain(List<Section> all) implements IDhApiReadOnlyList<Section> {
        public Section get(int i) { return all.get(i); }
        public int size() { return all.size(); }
    }

    static GpuDevice device;
    static CompiledRenderPipeline pipeline;
    static RenderPassLayout layout;
    static final RenderFramebuffer TARGET = new RenderFramebuffer();
    static final IrisRenderingPipeline IRIS = new IrisRenderingPipeline();
    static final List<Section> WORLD = new ArrayList<>();
    static GpuBuffer readColor, readDepth;
    static Matrix4f screen;
    static long drawn;
    /** How much the camera enlarges the image. */
    static float zoom = 1;
    static float sun = 1;

    static void split(int x, int z, int detail) {
        int size = 64 << detail;
        double dx = Math.max(0, Math.max(x, -x - size)), dz = Math.max(0, Math.max(z, -z - size));
        double distance = Math.hypot(dx, dz);
        if (distance > 2048) return;
        if (detail > 0 && distance < 192 * (1 << detail)) {
            for (int i = 0; i < 4; i++) split(x + (i & 1) * size / 2, z + (i >> 1) * size / 2, detail - 1);
        } else WORLD.add(new Section(x, z, detail));
    }

    static void original(EDhApiTerrainRenderPass kind, IDhApiReadOnlyList<?> terrain) {
        if (terrain.size() == 0) return;
        int stride = 256;
        Vec3 at = HorizonCache.position(Camera.at);
        ByteBuffer data = ByteBuffer.allocateDirect(stride * terrain.size()).order(ByteOrder.nativeOrder());
        for (int i = 0; i < terrain.size(); i++) {
            Section s = (Section) terrain.get(i);
            int o = i * stride;
            screen.get(o, data);
            data.putFloat(o + 64, (float) (s.x - at.x)).putFloat(o + 68, (float) -at.y)
                .putFloat(o + 72, (float) (s.z - at.z)).putFloat(o + 76, s.size() / (float) COLUMNS);
            data.putInt(o + 80, s.x).putInt(o + 84, s.z).putInt(o + 88, kind == EDhApiTerrainRenderPass.OPAQUE ? 0 : 1);
        }
        RenderPassDescriptor.Builder pass = RenderPassDescriptor.builder(() -> "terrain", layout);
        HorizonCache.colors(TARGET.colors).forEach(pass::withAttachment);
        pass.withAttachment(HorizonCache.depth(TARGET.depth));
        try (GpuBuffer buffer = device.createBuffer(() -> "sections", GpuBuffer.USAGE_UNIFORM, data);
             RenderPass p = device.createCommandEncoder().createRenderPass(pass.build(new RenderPass.RenderArea(0, 0, W, H)))) {
            p.setPipeline(pipeline);
            p.setUniform("Frame", IRIS.uniforms.snapshot());
            for (int i = 0; i < terrain.size(); i++) {
                p.setUniform("Section", buffer.slice(i * stride, 96));
                p.draw(COLUMNS * COLUMNS * 30, 1, 0, 0);
                drawn += COLUMNS * COLUMNS * 30;
            }
        }
    }

    static boolean visible(Section s) {
        Vector4f p = new Vector4f();
        int l = 0, r = 0, b = 0, t = 0, w = 0;
        for (int i = 0; i < 8; i++) {
            p.set((float) (s.x + (i & 1) * s.size() - Camera.at.x), (float) (-64 + (i >> 1 & 1) * 384 - Camera.at.y),
                (float) (s.z + (i >> 2) * s.size() - Camera.at.z), 1);
            screen.transform(p);
            if (p.x < -p.w) l++;
            if (p.x > p.w) r++;
            if (p.y < -p.w) b++;
            if (p.y > p.w) t++;
            if (p.w < 0) w++;
        }
        return l < 8 && r < 8 && b < 8 && t < 8 && w < 8;
    }

    record Image(float[] depth, int[] color) { }

    /** The time that has passed for the mod, at 60 frames per second. */
    static long time;

    static Image frame(boolean cache) throws Exception {
        if (cache) time += 16_666_667;
        var encoder = device.createCommandEncoder();
        for (int i = 0; i < 3; i++) encoder.clearColorTexture(TARGET.colors.get(i).texture(), new Vector4f(0.55f, 0.7f, 0.95f, 1));
        encoder.clearDepthTexture(TARGET.depth.texture(), 0);
        List<Section> list = new ArrayList<>();
        for (Section s : WORLD) if (visible(s)) list.add(s);
        Terrain terrain = new Terrain(list);
        drawn = 0;
        for (var pass : List.of(EDhApiTerrainRenderPass.OPAQUE, EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO)) {
            if (cache) HorizonCache.draw(IRIS, TARGET, pass, terrain, Scene::original);
            else original(pass, terrain);
        }
        encoder.copyTextureToBuffer(TARGET.depth.texture(), readDepth, 0, 0);
        encoder.copyTextureToBuffer(TARGET.colors.get(0).texture(), readColor, 0, 0);
        var fence = encoder.createFence();
        encoder.submit();
        fence.awaitCompletion(-1);
        float[] depth = new float[W * H];
        int[] color = new int[W * H];
        try (var view = readDepth.map(true, false)) { view.data().order(ByteOrder.nativeOrder()).asFloatBuffer().get(depth); }
        try (var view = readColor.map(true, false)) {
            var shorts = view.data().order(ByteOrder.nativeOrder()).asShortBuffer();
            for (int i = 0; i < W * H; i++) {
                int c = 0;
                for (int j = 0; j < 3; j++) c = c << 8 | Math.clamp(Math.round(Float.float16ToFloat(shorts.get(4 * i + j)) * 255), 0, 255);
                color[i] = c;
            }
        }
        return new Image(depth, color);
    }

    static void write(Path file, int[] color) throws Exception {
        BufferedImage image = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < H; y++) image.setRGB(0, H - 1 - y, W, 1, color, y * W, W);
        javax.imageio.ImageIO.write(image, "png", file.toFile());
    }

    static final double[][] JITTER = {{.125, -.375}, {-.125, .375}, {.625, .125}, {.375, -.625}, {-.625, .625}, {-.875, -.125}, {.375, -.875}, {.875, .875}};

    static void place(double x, double y, double z, double pitch, double yaw, int frame, boolean jitter, float share) {
        Camera.at = new Vec3(x, y, z);
        CapturedRenderingState.INSTANCE.view = new Matrix4f().rotateX((float) Math.toRadians(pitch)).rotateY((float) Math.toRadians(yaw));
        DHCompat.projection = new Matrix4f().setPerspective(2 * (float) Math.atan(Math.tan(Math.toRadians(35)) / zoom), W / (float) H, 40, 3600);
        screen = new Matrix4f(DHCompat.projection).mul(CapturedRenderingState.INSTANCE.view);
        var d = IRIS.uniforms.data;
        d.putFloat(0, jitter ? (float) (JITTER[frame % 8][0] * 0.6 / W) : 0).putFloat(4, jitter ? (float) (JITTER[frame % 8][1] * 0.6 / H) : 0);
        d.putFloat(8, share).putFloat(12, share);
        d.putFloat(16, sun).putFloat(28, (float) (0.2 + time / 1.2e12));
        CapturedRenderingState.INSTANCE.view.get(32, d);
        new Matrix4f(CapturedRenderingState.INSTANCE.view).invert().get(96, d);
        DHCompat.projection.get(160, d);
        IRIS.uniforms.beginFrame();
    }

    /** Position of a depth along the view, in blocks. */
    static double distance(float d) { return 40.0 * 3600 / (d * (3600 - 40) + 40); }

    static double[] compare(Image real, Image test, int[] marks) {
        double missing = 0, extra = 0, wrong = 0, color = 0;
        // Upscaling leaves the rest of the textures unused.
        float share = IRIS.uniforms.data.getFloat(8);
        for (int i = 0; i < W * H; i++) {
            if (i % W >= (int) (W * share) || i / W >= (int) (H * share)) continue;
            boolean a = real.depth[i] > 0, b = test.depth[i] > 0;
            int mark = 0;
            if (a && !b) { missing++; mark = 0xff0000; }
            else if (!a && b) { extra++; mark = 0xffff00; }
            else if (a && Math.abs(distance(real.depth[i]) / distance(test.depth[i]) - 1) > 0.05) { wrong++; mark = 0x00ffff; }
            int e = 0;
            for (int s = 0; s < 24; s += 8) e += Math.abs((real.color[i] >> s & 255) - (test.color[i] >> s & 255));
            color += e / 3.0;
            if (marks != null) marks[i] = mark != 0 ? mark : (real.color[i] >> 1 & 0x7f7f7f);
        }
        double n = W * H / 100.0;
        return new double[]{missing / n, extra / n, wrong / n, color / (W * H)};
    }

    /** What the anti-aliasing of a shader pack makes of a frame: 95 % of the last one, within the colours around. */
    static float[] settle(float[] before, int[] color) {
        float[] result = new float[W * H * 3];
        for (int y = 1; y < H - 1; y++) for (int x = 1; x < W - 1; x++) for (int c = 0; c < 3; c++) {
            int i = y * W + x, shift = 16 - 8 * c;
            int now = color[i] >> shift & 255, low = now, high = now;
            if (before == null) { result[3 * i + c] = now; continue; }
            for (int v = -1; v <= 1; v++) for (int u = -1; u <= 1; u++) {
                int near = color[i + v * W + u] >> shift & 255;
                low = Math.min(low, near);
                high = Math.max(high, near);
            }
            result[3 * i + c] = now + 0.95f * (Math.clamp(before[3 * i + c], low, high) - now);
        }
        return result;
    }

    /** A picture with the place it was taken from. */
    record Shot(float[] color, float[] depth, Matrix4f screen, Vec3 camera) {
        static Shot of(float[] color, float[] depth) { return new Shot(color, depth, new Matrix4f(screen_()), Camera.at); }
    }
    static Matrix4f screen_() { return screen; }

    /** Where the terrain of this pixel was in an earlier picture, or null. */
    static float[] before(int i, float depth, Matrix4f back, Shot old, Vec3 camera) {
        Vector4f p = new Vector4f(2 * (i % W + 0.5f) / W - 1, 2 * (i / W + 0.5f) / H - 1, 1 - 2 * depth, 1);
        back.transform(p);
        p.set((float) (p.x / p.w + camera.x - old.camera.x), (float) (p.y / p.w + camera.y - old.camera.y),
            (float) (p.z / p.w + camera.z - old.camera.z), 1);
        old.screen.transform(p);
        float x = (p.x / p.w * 0.5f + 0.5f) * W - 0.5f, y = (p.y / p.w * 0.5f + 0.5f) * H - 0.5f;
        return p.w > 0 && x > 2 && y > 2 && x < W - 3 && y < H - 3 ? new float[]{x, y} : null;
    }

    /** Anti-aliasing that follows the movement of the camera. */
    static Shot settle(Shot old, Image image) {
        float[] now = split(image.color), result = now.clone();
        Matrix4f back = new Matrix4f(screen).invert();
        if (old != null) for (int y = 1; y < H - 1; y++) for (int x = 1; x < W - 1; x++) {
            int i = y * W + x;
            float[] at = before(i, Math.max(image.depth[i], 1e-6f), back, old, Camera.at);
            if (at == null) continue;
            int u = (int) at[0], v = (int) at[1];
            float s = at[0] - u, t = at[1] - v;
            for (int c = 0; c < 3; c++) {
                float low = 255, high = 0;
                for (int b = -1; b <= 1; b++) for (int a = -1; a <= 1; a++) {
                    float near = now[3 * (i + b * W + a) + c];
                    low = Math.min(low, near); high = Math.max(high, near);
                }
                int j = 3 * (v * W + u) + c;
                float h = (old.color[j] * (1 - s) + old.color[j + 3] * s) * (1 - t)
                    + (old.color[j + 3 * W] * (1 - s) + old.color[j + 3 * W + 3] * s) * t;
                result[3 * i + c] = now[3 * i + c] + 0.93f * (Math.clamp(h, low, high) - now[3 * i + c]);
            }
        }
        return Shot.of(result, image.depth);
    }

    /** Percent of distant terrain that has another colour than the same terrain had before. */
    static double jump(Shot now, Shot old) {
        Matrix4f back = new Matrix4f(now.screen).invert();
        int n = 0, all = 0;
        for (int i = 0; i < W * H; i++) {
            if (now.depth[i] == 0 || distance(now.depth[i]) < 330) continue;
            float[] at = before(i, now.depth[i], back, old, now.camera);
            if (at == null) continue;
            all++;
            int j = Math.round(at[1]) * W + Math.round(at[0]);
            float e = 0;
            for (int c = 0; c < 3; c++) e += Math.abs(now.color[3 * i + c] - old.color[3 * j + c]);
            if (e > 30) n++;
        }
        return 100.0 * n / Math.max(1, all);
    }

    /** Percent of the terrain that changes by more than 30, added over the three colours. */
    static double changed(float[] a, float[] b, float[] depth) {
        int n = 0, all = 0;
        for (int i = 0; i < W * H; i++) {
            // Closer terrain is not reused, so the anti-aliasing smooths it in every frame.
            if (depth[i] == 0 || distance(depth[i]) < 330) continue;
            all++;
            if (Math.abs(a[3 * i] - b[3 * i]) + Math.abs(a[3 * i + 1] - b[3 * i + 1]) + Math.abs(a[3 * i + 2] - b[3 * i + 2]) > 30) n++;
        }
        return 100.0 * n / all;
    }

    static float[] split(int[] color) {
        float[] result = new float[W * H * 3];
        for (int i = 0; i < W * H; i++) for (int c = 0; c < 3; c++) result[3 * i + c] = color[i] >> 16 - 8 * c & 255;
        return result;
    }

    /** How much of the distant terrain gets another colour, while the camera moves like a player does. */
    static void moving(Path out, double speed, double turn, String name) throws Exception {
        HorizonCache.pipelineDeleted();
        Shot last = null, lastNormal = null;
        double redrawn = 0, reused = 0, usual = 0, vertices = 0;
        int redraws = 0, frames = 200, first = 20;
        // The last second is without a movement, as after a stop.
        int stop = speed == 0 && turn == 0 ? frames : 140;
        int after = 0;
        double jumpAfter = 0;
        StringBuilder when = new StringBuilder();
        for (int i = 0; i < frames; i++) {
            int step = Math.min(i, stop);
            place(step * speed / 60 * 0.8, 118, -step * speed / 60 * 0.6, 8, 20 + step * turn / 60, i, true, 1);
            Image real = i % 10 < 2 ? frame(false) : null;
            if (real != null) {
                Shot now = Shot.of(split(real.color), real.depth);
                if (i % 10 == 1 && i > first && i < stop) usual += jump(now, lastNormal);
                lastNormal = now;
            }
            Image test = frame(true);
            Shot now = Shot.of(split(test.color), test.depth);
            long all = 0;
            for (Section s : WORLD) if (visible(s)) all += COLUMNS * COLUMNS * 60;
            if (i > first) {
                double jump = jump(now, last);
                if (i <= stop) vertices += (double) drawn / all;
                if (drawn >= all) {
                    when.append(' ').append(i);
                    if (i <= stop) { redrawn += jump; redraws++; } else { after++; jumpAfter += jump; }
                } else if (i <= stop) reused += jump;
            }
            last = now;
            if (i == stop - 1 || i == frames - 1) write(out.resolve(name.replace(' ', '_') + "_" + i + ".png"), test.color);
        }
        int n = Math.min(stop, frames - 1) - first;
        System.out.printf("%s: %.1f redraws per second, each changes %.2f %% of the distant terrain; %.2f %% per frame in between; two normal frames %.2f %%; vertices %.0f %%; after stopping %d redraws that change %.2f %%; redrawn at%s%n",
            name, redraws * 60.0 / n, redrawn / Math.max(1, redraws), reused / (n - redraws), usual / ((stop - first) / 10), 100 * vertices / n, after, jumpAfter, when);
    }

    /** Distant Horizons replaces a section, and later fills the buffer of another one again. */
    static void replaced() throws Exception {
        HorizonCache.pipelineDeleted();
        StringBuilder when = new StringBuilder();
        for (int i = 0; i < 60; i++) {
            place(0, 118, 0, 8, 20, i, true, 1);
            long all = 0;
            int middle = 0;
            for (Section s : WORLD) if (visible(s)) {
                all += COLUMNS * COLUMNS * 60;
                if (Math.hypot(s.x, s.z) > 900) middle = WORLD.indexOf(s);
            }
            Section s = WORLD.get(middle);
            if (i == 20) WORLD.set(middle, new Section(s.x, s.z, s.detail));
            if (i == 40) s.ground[0].upload++;
            frame(true);
            if (drawn >= all) when.append(' ').append(i);
        }
        System.out.println("moving terrain: new section in frame 20, new vertices in frame 40, drawn at" + when);
    }

    /** How much old light is left after the sun goes away in one frame, while the camera turns. */
    static void sunset(Path out) throws Exception {
        HorizonCache.pipelineDeleted();
        int redraws = -1;
        for (int i = 0; i < 60; i++) {
            sun = i < 24 ? 1 : 0;
            place(i * 4.3 / 60, 118, 0, 8, 20 + i * 0.25, i, true, 1);
            IRIS.uniforms.data.putFloat(0, 0).putFloat(4, 0);
            IRIS.uniforms.beginFrame();
            Image real = frame(false);
            long full = drawn;
            Image test = frame(true);
            if (i == 23 || i == 24 || i == 25) {
                int[] marks = new int[W * H];
                double[] r = compare(real, test, marks);
                System.out.printf("sunset: frame %d, missing %.3f, extra %.3f, wrong %.3f, colour error %.2f%n", i, r[0], r[1], r[2], r[3]);
                write(out.resolve("sunset_" + i + ".png"), marks);
            }
            if (drawn < full || i < 24) continue;
            int wrong = 0, all = 0;
            for (int j = 0; j < W * H; j++) if (real.depth[j] > 0 && distance(real.depth[j]) > 330) {
                all++;
                // Whatever is brighter than the brightest shade is old light.
                float[] a = split(real.color, j), b = split(test.color, j);
                if (b[0] + b[1] + b[2] > 0.35 * 255 * 3 * 0.55 * 1.2 + 3) wrong++;
            }
            System.out.printf("sunset: redraw %d after %d frames, %.3f %% still in the old light, colour error %.2f%n", ++redraws, i - 24, 100.0 * wrong / all, compare(real, test, null)[3]);
        }
        sun = 1;
    }

    static float[] split(int[] color, int i) {
        return new float[]{color[i] >> 16 & 255, color[i] >> 8 & 255, color[i] & 255};
    }

    static void stability(Path out, double speed, String name) throws Exception {
        HorizonCache.pipelineDeleted();
        float[] normal = null, last = null, mean = new float[W * H * 3];
        double usual = 0, jumps = 0, worst = 0;
        int cycles = 0, frames = 72;
        int[] shown = null;
        Image previous = null;
        int most = 0;
        for (int i = 0; i < frames; i++) {
            place(i * speed / 60 * 0.8, 118, -i * speed / 60 * 0.6, 8, 20, i, true, 1);
            Image real = frame(false);
            long full = drawn;
            float[] next = settle(normal, real.color);
            if (i >= frames - 20) usual = Math.max(usual, changed(next, normal, real.depth));
            normal = next;
            Image test = frame(true);
            if (previous != null && i >= frames - 24) {
                int different = 0;
                for (int j = 0; j < W * H; j++) {
                    if (real.depth[j] > 0 && distance(real.depth[j]) >= 330 && test.color[j] != previous.color[j]) different++;
                }
                most = Math.max(most, different);
            }
            previous = test;
            if (drawn == full) {
                float[] now = split(test.color);
                if (i >= frames - 24) {
                    double change = changed(now, last, real.depth);
                    jumps += change;
                    worst = Math.max(worst, change);
                    cycles++;
                }
                last = now;
                shown = test.color;
            }
        }
        int holes = 0;
        for (int i = W; i < W * H - W; i++) {
            int y = i / W;
            boolean sky = (shown[i] & 255) > 150 && (shown[i] & 255) > (shown[i] >> 16 & 255) + 40;
            boolean ideally = normal[3 * i + 2] > 60 && normal[3 * i + 2] > normal[3 * i] + 20;
            if (sky && !ideally) holes++;
        }
        System.out.println(name + ": " + holes + " pixels show sky where there is none without the mod");
        System.out.println(name + ": at most " + most + " distant pixels differ at all between two frames in a row");
        double error = 0;
        for (int i = 0; i < last.length; i++) error += Math.abs(last[i] - normal[i]);
        write(out.resolve(name + "_redrawn.png"), shown);
        int[] ideal = new int[W * H];
        for (int i = 0; i < W * H; i++) ideal[i] = Math.round(normal[3 * i]) << 16 | Math.round(normal[3 * i + 1]) << 8 | Math.round(normal[3 * i + 2]);
        write(out.resolve(name + "_without.png"), ideal);
        System.out.printf("%s: a redraw changes %.2f %% of the reused terrain visibly, at most %.2f %% (%d redraws). Without the mod, a frame changes at most %.2f %%. Average distance from the picture without the mod: %.2f of 255%n",
            name, jumps / cycles, worst, cycles, usual, error / last.length);
    }

    public static void main(String[] a) throws Exception {
        var clock = HorizonCache.class.getDeclaredField("clock");
        clock.setAccessible(true);
        clock.set(null, (java.util.function.LongSupplier) () -> time);
        var backend = new com.mojang.renderpearl.backend.vulkan.VulkanBackend();
        if (!org.lwjgl.sdl.SDLInit.SDL_Init(org.lwjgl.sdl.SDLInit.SDL_INIT_VIDEO)) throw new Error(org.lwjgl.sdl.SDLError.SDL_GetError());
        backend.loadLibrary();
        device = backend.createDevice("scene", 1, new GpuDebugOptions(1, true, true, false, false));
        System.out.println(device.getDeviceInfo().name() + ", " + device.getDeviceInfo().backendName());
        RenderSystem.initRenderer(device);
        int usage = GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_COPY_SRC | GpuTexture.USAGE_COPY_DST;
        TARGET.colors = new ArrayList<>();
        var formats = List.of(GpuFormat.RGBA16_FLOAT, GpuFormat.RGBA16_UNORM, GpuFormat.RGBA16_UNORM);
        for (var format : formats) TARGET.colors.add(device.createTextureView(device.createTexture("color", usage, format, W, H, 1, 1)));
        TARGET.depth = device.createTextureView(device.createTexture("depth", usage, GpuFormat.D32_FLOAT, W, H, 1, 1));
        readColor = device.createBuffer(() -> "read", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) W * H * 8);
        readDepth = device.createBuffer(() -> "read", GpuBuffer.USAGE_MAP_READ | GpuBuffer.USAGE_COPY_DST, (long) W * H * 4);
        var b = RenderPassLayout.builder("terrain");
        var sub = b.withSubpass("terrain");
        for (var format : formats) sub.withColorAttachment(b.withAttachment(format));
        sub.withDepthAttachment(b.withAttachment(GpuFormat.D32_FLOAT));
        layout = b.build();
        var name = Identifier.fromNamespaceAndPath("scene", "terrain");
        var description = RenderPipeline.builder().withLocation(name).withVertexShader(name).withFragmentShader(name)
            .withBindGroupLayout(BindGroupLayout.builder().withUniform("Section", UniformType.UNIFORM_BUFFER)
                .withUniform("Frame", UniformType.UNIFORM_BUFFER).build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN, true));
        for (int i = 0; i < 3; i++) description.withColorTargetState(i, ColorTargetState.DEFAULT);
        pipeline = RenderSystem.getPipelineBuilder().compilePipeline(description.build(), layout.subpass(0), new ShaderSource() {
            public String getShader(Identifier n, ShaderType t) { return t == ShaderType.VERTEX ? VERTEX : FRAGMENT; }
            public ShaderSource.CachedIncludeSource getInclude(Identifier n) { return null; }
            public void close() { }
        }).finishCompile();
        for (int x = -4096; x < 4096; x += 1024) for (int z = -4096; z < 4096; z += 1024) split(x, z, 4);

        Path out = Path.of(a[0]);
        Files.createDirectories(out);
        // speed in blocks per second, turn in degrees per second, share of the resolution
        Object[][] moves = {{"still", 0., 0., 1f}, {"walk", 4.3, 0., 1f}, {"sprint", 5.6, 0., 1f}, {"look around", 0., 40., 1f},
            {"walk and turn", 4.3, 60., 1f}, {"fast turn", 0., 180., 1f}, {"creative flight", 10.9, 0., 1f},
            {"elytra", 30., 0., 1f}, {"upscaled walk", 4.3, 0., 0.67f}};
        System.out.println("percent of the screen: missing terrain, terrain instead of sky, wrong distance | color error 0-255 | vertices drawn");
        for (Object[] test : new Object[][]{{"stability", 0., 1f}, {"stability walking", 4.3, 1f},
            {"stability zoomed", 0., 4f}, {"stability zoomed walking", 4.3, 4f}}) {
            zoom = (float) test[2];
            if (a.length > 1 && List.of(a).contains((String) test[0])) stability(out, (double) test[1], (String) test[0]);
        }
        zoom = 4;
        for (Object[] test : new Object[][]{{"moving zoomed still", 0., 0.}, {"moving zoomed walk", 4.3, 0.}, {"moving zoomed turn", 0., 4.}})
            if (a.length > 1 && List.of(a).contains((String) test[0])) moving(out, (double) test[1], (double) test[2], (String) test[0]);
        zoom = 1;
        if (a.length > 1 && List.of(a).contains("new terrain")) replaced();
        for (Object[] test : new Object[][]{{"moving still", 0., 0.}, {"moving walk", 4.3, 0.}, {"moving fast", 10.9, 0.}, {"moving turn", 0., 15.}, {"moving quick turn", 0., 60.}, {"moving both", 4.3, 30.}})
            if (a.length > 1 && List.of(a).contains((String) test[0])) moving(out, (double) test[1], (double) test[2], (String) test[0]);
        if (a.length > 1 && List.of(a).contains("sunset")) sunset(out);
        for (Object[] move : moves) {
            if (a.length > 1 && !List.of(a).subList(1, a.length).contains((String) move[0])) continue;
            HorizonCache.pipelineDeleted();
            double speed = (double) move[1] / 60, turn = (double) move[2] / 60;
            float share = (float) move[3];
            double[] sum = new double[4], base = new double[4], worst = new double[4];
            long all = 0, some = 0;
            int reused = 0, frames = Integer.getInteger("frames", 11);
            Image previous = null;
            for (int i = 0; i < frames; i++) {
                // Sideways and a little forwards, which shows the most parallax.
                place(i * speed * 0.8, 118, -i * speed * 0.6, 8, 20 + i * turn, i, true, share);
                Image real = frame(false);
                long full = drawn;
                Image test = frame(true);
                all += full;
                some += drawn;
                if (drawn < full) {
                    int[] marks = new int[W * H];
                    double[] result = compare(real, test, marks);
                    reused++;
                    for (int j = 0; j < 4; j++) sum[j] += result[j];
                    if (result[0] + result[1] + result[2] >= worst[0] + worst[1] + worst[2]) {
                        worst = result;
                        String file = ((String) move[0]).replaceAll("[^a-z0-9]+", "_");
                        write(out.resolve(file + "_real.png"), real.color);
                        write(out.resolve(file + "_reused.png"), test.color);
                        write(out.resolve(file + "_marks.png"), marks);
                    }
                }
                if (i == 0) {
                    // The same place with another offset of the anti-aliasing, to know what is normal.
                    place(0, 118, 0, 8, 20, 1, true, share);
                    base = compare(real, frame(false), null);
                }
            }
            int n = Math.max(1, reused);
            System.out.printf("%-20s reused %2d of %d: %.3f %.3f %.3f | %.2f | %3.0f %%   worst %.3f %.3f %.3f   (two normal frames: %.3f %.3f %.3f | %.2f)%n",
                move[0], reused, frames, sum[0] / n, sum[1] / n, sum[2] / n, sum[3] / n, 100.0 * some / all, worst[0], worst[1],
                worst[2], base[0], base[1], base[2], base[3]);
        }
        System.exit(0);
    }
}
