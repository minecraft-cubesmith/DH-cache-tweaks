package io.github.horizoncache;

import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiTerrainBufferContainer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;
import com.seibel.distanthorizons.api.objects.math.DhApiVec3i;
import com.seibel.distanthorizons.api.objects.util.IDhApiReadOnlyList;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongSupplier;
import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.Iris;
import net.irisshaders.iris.compat.dh.DHCompat;
import net.irisshaders.iris.compat.dh.IrisDhVertexBuffer;
import net.irisshaders.iris.pipeline.IrisRenderingPipeline;
import net.irisshaders.iris.targets.RenderFramebuffer;
import net.irisshaders.iris.uniforms.CapturedRenderingState;
import net.irisshaders.iris.uniforms.buffer.FrameUniforms;
import net.irisshaders.iris.vertices.ImmediateState;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** Splits the terrain of Distant Horizons into what is drawn and what is reused. Render thread only. */
public final class HorizonCache {
    /** Draws a part of the terrain. This is the code of Iris. */
    public interface Original {
        void draw(EDhApiTerrainRenderPass pass, IDhApiReadOnlyList<?> terrain);
    }

    public static final Settings SETTINGS =
        new Settings(FabricLoader.getInstance().getConfigDir().resolve("horizon-cache.properties"));

    private static final int UNCHANGED = 0;
    private static final int REDRAWN = 1;
    private static final int REUSED = 2;
    private static final long REPORT_INTERVAL = 10_000_000_000L;
    private static final long SUMMARY_INTERVAL = 30_000_000_000L;
    /** Blocks along the side of a section with the finest detail. */
    private static final int SECTION = 64;
    /** The option of vanilla-plus-dh-patcher for blocks where both chunks and distant terrain are drawn. */
    private static final String OVERLAP = "VPDH_OVERLAP";

    /** Tests replace this one, because they need longer for a frame than a graphics card. */
    static LongSupplier clock = System::nanoTime;
    private static final Schedule SCHEDULE = new Schedule();
    private static final SavedImage IMAGE = new SavedImage(false);
    private static final SavedImage WATER = new SavedImage(true);
    /** Copies of whole depth textures. */
    private static final DepthCopies DEPTHS = new DepthCopies();
    private static final GpuTimer TIMER = new GpuTimer();
    private static final FixedCamera CAMERA = new FixedCamera();
    private static final View NOW = new View();
    private static final Light LIGHT = new Light();
    /** What the image shows, with a number that is another one if the section gets new vertices. */
    private static final Map<Object, Integer> SAVED = new IdentityHashMap<>();
    /** What the image of the water shows, in the same way. Empty if there is none. */
    private static final Map<Object, Integer> SAVED_WATER = new IdentityHashMap<>();
    /** What does not have to be drawn in this frame. */
    private static final Map<Object, Boolean> SKIPPED = new IdentityHashMap<>();

    /** Whether terrain is drawn into the textures of the mod. */
    private static boolean recording;
    /** The same for water. */
    private static boolean recordingWater;
    /** Whether the image has the camera of the image before it, and not the one of this frame. */
    private static boolean older;
    /** From where the terrain is drawn, or null for the camera of this frame. */
    private static Vec3 position;
    /** Within this distance, the shader pack throws away the terrain, because chunks are there. 0 is unknown. */
    private static float coveredRadius;
    private static float coveredHeight;
    /** Whether the shader pack is from vanilla-plus-dh-patcher. Others may mix water with the image behind it. */
    private static boolean knownPack;
    private static final Shadows SHADOWS = new Shadows();
    /** Whether the shadows were drawn again in this frame, which takes long too. */
    private static boolean shadowsAreNew;
    private static boolean broken;
    private static boolean timerBroken;
    private static int kind;
    private static int frames;
    private static long vertices;
    private static long drawnVertices;
    private static long coveredVertices;
    private static long coveredBuffers;
    private static long waterVertices;
    private static long drawnWater;
    private static int summaryFrames;
    private static long lastSummary = clock.getAsLong();
    private static final int[] CAUSES = new int[Schedule.Cause.values().length];
    private static long lastReport = clock.getAsLong();

    private HorizonCache() {
    }

    /**
     * What water is compared with.
     *
     * @param terrain depth of Distant Horizons, without water
     * @param chunks depth of everything else
     * @param packChunks the copy of it that the shader pack reads
     */
    public record Depths(GpuTextureView terrain, GpuTextureView chunks, GpuTexture packChunks) {
    }

    /** Replaces the method of Iris that draws the water. */
    public static void drawWater(IrisRenderingPipeline pipeline, RenderFramebuffer target, Depths depths,
                                 EDhApiTerrainRenderPass pass, IDhApiReadOnlyList<?> terrain, Original original) {
        List<Object> direct = null;
        try {
            if (canKeepWater(target, depths)) {
                if (kind == REDRAWN) {
                    keepWater(pipeline, target, depths, pass, terrain, original);
                }
                direct = directWater(terrain);
            }
        } catch (RuntimeException exception) {
            fail(exception);
            direct = null;
        }
        if (direct == null) {
            SAVED_WATER.clear();
            original.draw(pass, terrain);
            return;
        }
        original.draw(pass, new Selection(direct));
        try {
            // Afterwards, because this water must not be drawn a second time.
            showWater(target, depths);
        } catch (RuntimeException exception) {
            fail(exception);
        }
    }

    private static boolean canKeepWater(RenderFramebuffer target, Depths depths) {
        if (broken || !SETTINGS.water || !knownPack || depths == null
            || kind != REDRAWN && (kind != REUSED || SAVED_WATER.isEmpty())) {
            return false;
        }
        List<GpuTextureView> colors = target.getColorViews();
        return !colors.isEmpty() && colors.size() <= SavedImage.MOST_COLORS && target.getDepthView() != null
            && depths.terrain != null && depths.chunks != null && depths.packChunks != null;
    }

    /** Draws distant water into its image, with the camera of the terrain that was just saved. */
    private static void keepWater(IrisRenderingPipeline pipeline, RenderFramebuffer target, Depths depths,
                                  EDhApiTerrainRenderPass pass, IDhApiReadOnlyList<?> terrain, Original original) {
        SAVED_WATER.clear();
        List<Object> distant = new ArrayList<>();
        // One section more than needed. It fills the gap to the water that is drawn in every frame.
        double start = Math.max(start() - SECTION, renderDistance());
        for (int i = 0; i < terrain.size(); i++) {
            IDhApiTerrainBufferContainer section = (IDhApiTerrainBufferContainer) terrain.get(i);
            if (count(section.getVboTransparentWrappers()) > 0 && distance(section) >= start) {
                distant.add(section);
                SAVED_WATER.put(section, state(section.getVboTransparentWrappers()));
            }
        }
        if (distant.isEmpty()) {
            return;
        }
        Finish.earlierPasses();
        WATER.prepareOver(IMAGE, target.getDepthView(), target.getColorViews());
        FrameUniforms uniforms = pipeline.getFrameUniforms();
        recording = true;
        recordingWater = true;
        position = older ? savedPosition() : null;
        // The shader pack leaves out water behind chunks, but they may be somewhere else in the next frames.
        SavedImage.copy(DEPTHS.empty(depths.packChunks), depths.packChunks);
        try {
            CAMERA.begin(uniforms, steady(uniforms), older);
            original.draw(pass, new Selection(distant));
        } finally {
            recording = false;
            recordingWater = false;
            position = null;
            CAMERA.end();
            Finish.earlierPasses();
            SavedImage.copy(depths.chunks.texture(), depths.packChunks);
        }
    }

    /** Water that the image does not have, and everything close. */
    private static List<Object> directWater(IDhApiReadOnlyList<?> terrain) {
        List<Object> direct = new ArrayList<>();
        double start = start();
        double height = Minecraft.getInstance().level.getHeight();
        for (int i = 0; i < terrain.size(); i++) {
            IDhApiTerrainBufferContainer section = (IDhApiTerrainBufferContainer) terrain.get(i);
            IDhApiVertexBufferWrapper[] buffers = section.getVboTransparentWrappers();
            int count = count(buffers);
            if (count == 0) {
                continue;
            }
            waterVertices += count;
            Integer before = SAVED_WATER.get(section);
            if (before == null || before != state(buffers) || distance(section) < start
                || !covers(section, height, SETTINGS.pixels)) {
                direct.add(section);
            }
        }
        return direct;
    }

    private static void showWater(RenderFramebuffer target, Depths depths) {
        if (SAVED_WATER.isEmpty()) {
            return;
        }
        GpuTextureView depth = target.getDepthView();
        Finish.earlierPasses();
        List<GpuTextureView> inputs = List.of(IMAGE.depth(), depths.chunks, depths.terrain, DEPTHS.now(depth));
        boolean previous = ImmediateState.temporarilyIgnorePass;
        ImmediateState.temporarilyIgnorePass = true;
        try {
            WATER.drawWater(depth, target.getColorViews(), inputs, SCHEDULE.toSaved(NOW), SCHEDULE.toNow(NOW), NOW,
                SETTINGS.pixels, SETTINGS.show);
        } finally {
            ImmediateState.temporarilyIgnorePass = previous;
        }
    }

    /** Closer terrain is cut off pixel by pixel where chunks begin, and that border moves. */
    private static double start() {
        return Math.max(SETTINGS.start, renderDistance());
    }

    private static double renderDistance() {
        return Minecraft.getInstance().options.getEffectiveRenderDistance() * 16;
    }

    /** From the camera to the closest place of a section, without the height. */
    private static double distance(IDhApiTerrainBufferContainer section) {
        DhApiVec3i corner = section.getMinCornerBlockPos();
        double size = size(section);
        return Math.hypot(outside(corner.x - NOW.x, size), outside(corner.z - NOW.z, size));
    }

    private static Vec3 savedPosition() {
        return new Vec3(SCHEDULE.saved().x, SCHEDULE.saved().y, SCHEDULE.saved().z);
    }

    /** Replaces the method of Iris that draws one kind of terrain. */
    public static void draw(IrisRenderingPipeline pipeline, RenderFramebuffer target, EDhApiTerrainRenderPass pass,
                            IDhApiReadOnlyList<?> terrain, Original original) {
        if (pass == EDhApiTerrainRenderPass.OPAQUE) {
            SETTINGS.refresh(clock.getAsLong());
            findCovered();
            shadowsAreNew = SHADOWS.areNew();
            begin(pipeline, target, terrain, original);
            original.draw(pass, remaining(terrain));
        } else if (pass == EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO) {
            // Plants. They come right after the rest and are part of the same image.
            original.draw(pass, closeEnough(remaining(terrain)));
            stopTimer();
            SKIPPED.clear();
        } else {
            original.draw(pass, terrain);
        }
    }

    private static void begin(IrisRenderingPipeline pipeline, RenderFramebuffer target, IDhApiReadOnlyList<?> terrain,
                              Original original) {
        long time = clock.getAsLong();
        SETTINGS.refresh(time);
        report(time);
        summarize(time);
        SKIPPED.clear();
        kind = UNCHANGED;
        startTimer();
        if (broken || !SETTINGS.enabled || SETTINGS.shortest() == 0) {
            forget();
            return;
        }
        List<Object> distant;
        try {
            distant = decide(pipeline, target, terrain);
        } catch (RuntimeException exception) {
            fail(exception);
            return;
        }
        if (distant.isEmpty()) {
            return;
        }
        // Nothing of Iris is caught here. Its errors should look like they do without this mod.
        Selection selection = new Selection(distant);
        FrameUniforms uniforms = pipeline.getFrameUniforms();
        boolean again = steady(uniforms) && FixedCamera.canMove(uniforms) && SCHEDULE.keepsCamera();
        SCHEDULE.invalidate();
        if (!again) {
            CAMERA.remember(uniforms);
        }
        older = again;
        recording = true;
        position = again ? savedPosition() : null;
        try {
            CAMERA.begin(uniforms, steady(uniforms), again);
            original.draw(EDhApiTerrainRenderPass.OPAQUE, selection);
            original.draw(EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO, closeEnough(selection));
        } finally {
            recording = false;
            position = null;
            CAMERA.end();
        }
        try {
            if (again) {
                SCHEDULE.drawnAgain(pipeline, LIGHT, time);
            } else {
                SCHEDULE.drawn(pipeline, NOW, LIGHT, time);
            }
            show(target);
            double height = Minecraft.getInstance().level.getHeight();
            for (Object section : distant) {
                if (!again || covers((IDhApiTerrainBufferContainer) section, height, SETTINGS.pixels)) {
                    SKIPPED.put(section, true);
                }
            }
        } catch (RuntimeException exception) {
            fail(exception);
        }
    }

    /**
     * Every shader pack decides on its own where terrain of Distant Horizons ends, so this needs a known one:
     * vanilla-plus-dh-patcher throws it away up to the render distance minus VPDH_OVERLAP, and up to the render
     * distance in height. It does so without looking whether the chunks are there.
     */
    private static void findCovered() {
        coveredRadius = 0;
        knownPack = false;
        Iris.getCurrentPack().ifPresent(pack -> {
            var options = pack.getShaderPackOptions().getOptionValues();
            if (!options.getOptionSet().getStringOptions().containsKey(OVERLAP)) {
                return;
            }
            knownPack = true;
            if (!SETTINGS.skipCovered) {
                return;
            }
            try {
                coveredHeight = Minecraft.getInstance().options.getEffectiveRenderDistance() * 16;
                coveredRadius = coveredHeight - Integer.parseInt(options.getStringValueOrDefault(OVERLAP).trim());
            } catch (NumberFormatException exception) {
                coveredRadius = 0;
            }
        });
    }

    /** The saved image can be drawn from another place, and never has close terrain. */
    static float coveredRadius() {
        return recording ? 0 : coveredRadius;
    }

    static float coveredHeight() {
        return coveredHeight;
    }

    /** Where the terrain is drawn, in place of the textures of the shader pack. */
    public static List<GpuTextureView> colors(List<GpuTextureView> original) {
        return recording ? (recordingWater ? WATER : IMAGE).colors() : original;
    }

    public static GpuTextureView depth(GpuTextureView original) {
        return recording ? (recordingWater ? WATER : IMAGE).depth() : original;
    }

    /** The place that Iris subtracts from the places of the sections. */
    public static Vec3 position(Vec3 original) {
        return position == null ? original : position;
    }

    /** Puts the image where it belongs in this frame. */
    private static void show(RenderFramebuffer target) {
        boolean previous = ImmediateState.temporarilyIgnorePass;
        ImmediateState.temporarilyIgnorePass = true;
        try {
            IMAGE.draw(target.getDepthView(), target.getColorViews(), SCHEDULE.toSaved(NOW), SCHEDULE.toNow(NOW), NOW,
                SETTINGS.pixels, SETTINGS.show);
        } finally {
            ImmediateState.temporarilyIgnorePass = previous;
        }
    }

    /**
     * Whether the image shows all of a section that is on the screen.
     *
     * @param pixels how much may be missing at the border
     */
    private static boolean covers(IDhApiTerrainBufferContainer section, double height, int pixels) {
        DhApiVec3i corner = section.getMinCornerBlockPos();
        double x = corner.x - NOW.x;
        double y = corner.y - NOW.y;
        double z = corner.z - NOW.z;
        double size = size(section);
        return SCHEDULE.covers(NOW, x, y, z, x + size, y + height, z + size, pixels);
    }

    /**
     * Uses the saved image if it is good enough.
     *
     * @return terrain that has to be drawn and saved, or nothing
     */
    private static List<Object> decide(IrisRenderingPipeline pipeline, RenderFramebuffer target,
                                       IDhApiReadOnlyList<?> terrain) {
        List<GpuTextureView> colors = target.getColorViews();
        GpuTextureView depth = target.getDepthView();
        if (colors.isEmpty() || colors.size() > SavedImage.MOST_COLORS || depth == null) {
            forget();
            return List.of();
        }
        look(pipeline, depth);
        double start = start();
        double height = Minecraft.getInstance().level.getHeight();
        long time = clock.getAsLong();
        Schedule.Limits limits = new Schedule.Limits(SETTINGS.shortest() * 10_000_000L, SETTINGS.automatic(),
            SETTINGS.pixels, start, shadowsAreNew && SETTINGS.takeTurns);
        boolean reuse = SCHEDULE.canReuse(pipeline, NOW, LIGHT, time, limits);

        List<Object> distant = new ArrayList<>();
        long distantVertices = 0;
        long missingVertices = 0;
        boolean changed = false;
        for (int i = 0; i < terrain.size(); i++) {
            IDhApiTerrainBufferContainer section = (IDhApiTerrainBufferContainer) terrain.get(i);
            int count = count(section);
            if (count == 0) {
                continue;
            }
            boolean far = distance(section) >= start;
            if (far) {
                distant.add(section);
                distantVertices += count;
            }
            if (reuse) {
                Integer before = SAVED.get(section);
                boolean same = before != null && before == state(section);
                if (same && covers(section, height, SETTINGS.pixels)) {
                    SKIPPED.put(section, true);
                } else {
                    // Something that was outside of the image is not new, only something inside of it.
                    changed |= !same && (far || before != null) && covers(section, height, 0);
                    missingVertices += far ? count : 0;
                }
            }
        }
        if (reuse && SCHEDULE.isComplete(missingVertices / Math.max(1.0, distantVertices), changed, time, limits)) {
            show(target);
            SCHEDULE.reused();
            kind = REUSED;
            return List.of();
        }
        SKIPPED.clear();
        SAVED.clear();
        if (distant.isEmpty()) {
            SCHEDULE.invalidate();
            return distant;
        }
        IMAGE.prepare(depth, colors);
        for (Object section : distant) {
            SAVED.put(section, state((IDhApiTerrainBufferContainer) section));
        }
        CAUSES[SCHEDULE.cause().ordinal()]++;
        kind = REDRAWN;
        return distant;
    }

    private static double size(IDhApiTerrainBufferContainer section) {
        return (double) SECTION * (1 << section.getDetailLevel());
    }

    /** Leaves out sections whose plants are too far away. */
    private static IDhApiReadOnlyList<?> closeEnough(IDhApiReadOnlyList<?> terrain) {
        if (SETTINGS.plants == 0) {
            return terrain;
        }
        Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
        List<Object> close = new ArrayList<>(terrain.size());
        for (int i = 0; i < terrain.size(); i++) {
            IDhApiTerrainBufferContainer section = (IDhApiTerrainBufferContainer) terrain.get(i);
            DhApiVec3i corner = section.getMinCornerBlockPos();
            double size = size(section);
            if (Math.hypot(outside(corner.x - camera.x, size), outside(corner.z - camera.z, size)) < SETTINGS.plants) {
                close.add(section);
            }
        }
        return new Selection(close);
    }

    /** Called for everything that is sent to the graphics card. */
    static void countDrawn(int count) {
        drawnVertices += count;
    }

    /** Called for every buffer that is not sent, because chunks cover it. */
    static void countCovered(int count) {
        coveredVertices += count;
        coveredBuffers++;
    }

    /** Called for all water that is sent. */
    public static void countWater(int indices) {
        drawnWater += indices / 6 * 4;
    }

    /** How far the camera is outside of a range of this size. */
    private static double outside(double low, double size) {
        return Math.max(0, Math.max(low, -low - size));
    }

    private static int count(IDhApiTerrainBufferContainer section) {
        return count(section.getVboOpaqueWrappers()) + count(section.getVboWithoutSsaoWrappers());
    }

    private static int count(IDhApiVertexBufferWrapper[] buffers) {
        int count = 0;
        for (IDhApiVertexBufferWrapper buffer : buffers) {
            count += ((IrisDhVertexBuffer) buffer).getVertexCount();
        }
        return count;
    }

    /** Another number if one of the buffers of a section was filled again. */
    private static int state(IDhApiTerrainBufferContainer section) {
        return 31 * state(section.getVboOpaqueWrappers()) + state(section.getVboWithoutSsaoWrappers());
    }

    private static int state(IDhApiVertexBufferWrapper[] buffers) {
        int state = buffers.length;
        for (IDhApiVertexBufferWrapper buffer : buffers) {
            state = 31 * state + ((IrisDhVertexBuffer) buffer).getVertexCount();
            state = 31 * state + (buffer instanceof Uploads uploads ? uploads.horizoncache$upload() : 0);
        }
        return state;
    }

    /** Collects what Iris and the shader pack use to place terrain on the screen. */
    private static void look(IrisRenderingPipeline pipeline, GpuTextureView depth) {
        FrameUniforms uniforms = pipeline.getFrameUniforms();
        LIGHT.read(uniforms.data(), name -> FixedCamera.place(uniforms, name));
        boolean moves = Iris.getCurrentPack()
            .flatMap(pack -> {
                var options = pack.getShaderPackOptions().getOptionValues();
                return options.getOptionSet().getBooleanOptions().containsKey("taaEnabled")
                    ? java.util.Optional.of(options.getBooleanValueOrDefault("taaEnabled")
                        || "2".equals(options.getStringValue("VPDH_UPSCALER").orElse("")))
                    : java.util.Optional.empty();
            }).orElse(true);
        // The saved image has no offset, and moving it by one would only show other pixels of it.
        moves &= !steady(uniforms);
        float shareX = uniform(uniforms, "vpdhRenderShare", 0, 1);
        float shareY = uniform(uniforms, "vpdhRenderShare", 1, 1);
        Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
        CapturedRenderingState state = CapturedRenderingState.INSTANCE;
        NOW.set(state.getGbufferModelView(), DHCompat.getProjection(), camera.x, camera.y, camera.z,
            depth.getWidth(0), depth.getHeight(0),
            moves ? uniform(uniforms, "taaOffset", 0, 0) : 0, moves ? uniform(uniforms, "taaOffset", 1, 0) : 0,
            shareX > 0 && shareX <= 1 ? shareX : 1, shareY > 0 && shareY <= 1 ? shareY : 1);
    }

    private static boolean steady(FrameUniforms uniforms) {
        return SETTINGS.steady && FixedCamera.hasOffset(uniforms);
    }

    /** A number of a vector that the shader pack defines, for this frame. */
    private static float uniform(FrameUniforms uniforms, String name, int index, float fallback) {
        var place = uniforms.getLayout().uniforms().get(name);
        if (place == null) {
            return fallback;
        }
        ByteBuffer data = uniforms.data();
        return data.getFloat(place.offset() + 4 * index);
    }

    private static IDhApiReadOnlyList<?> remaining(IDhApiReadOnlyList<?> terrain) {
        List<Object> rest = new ArrayList<>(terrain.size());
        for (int i = 0; i < terrain.size(); i++) {
            Object section = terrain.get(i);
            if (!SKIPPED.containsKey(section)) {
                rest.add(section);
            }
        }
        countVertices(terrain);
        return SKIPPED.isEmpty() ? terrain : new Selection(rest);
    }

    private static void countVertices(IDhApiReadOnlyList<?> all) {
        if (!SETTINGS.measure) {
            return;
        }
        // Called for both kinds of terrain, which is why each time adds half.
        for (int i = 0; i < all.size(); i++) {
            vertices += count((IDhApiTerrainBufferContainer) all.get(i));
        }
    }

    private static void forget() {
        SAVED.clear();
        SAVED_WATER.clear();
        SCHEDULE.invalidate();
        IMAGE.release();
        WATER.release();
        DEPTHS.release();
    }

    private static void fail(RuntimeException exception) {
        broken = true;
        kind = UNCHANGED;
        SKIPPED.clear();
        System.out.println("[Horizon Cache] Switched off until the next start of the game: " + exception);
        exception.printStackTrace(System.out);
        SAVED.clear();
        SAVED_WATER.clear();
        SCHEDULE.invalidate();
    }

    /** The textures of Iris are deleted. */
    public static void pipelineDeleted() {
        SKIPPED.clear();
        forget();
    }

    private static void startTimer() {
        if (SETTINGS.measure && !timerBroken) {
            try {
                TIMER.start();
            } catch (RuntimeException exception) {
                timerFailed(exception);
            }
        }
    }

    private static void stopTimer() {
        if (!timerBroken) {
            try {
                TIMER.stop(kind);
            } catch (RuntimeException exception) {
                timerFailed(exception);
            }
        }
    }

    private static void timerFailed(RuntimeException exception) {
        timerBroken = true;
        System.out.println("[Horizon Cache] Cannot measure on this graphics card: " + exception);
    }

    /** One line that shows whether leaving things out works. It costs nothing, so it does not need a setting. */
    private static void summarize(long now) {
        summaryFrames++;
        if (now - lastSummary < SUMMARY_INTERVAL) {
            return;
        }
        double each = 1e6 * summaryFrames;
        // The log of the game only gets whole lines from println.
        System.out.println(String.format(Locale.ROOT, "[Horizon Cache] Per frame, in million vertices: %.2f in %.0f buffers left out "
            + "because chunks cover them, %.2f of water sent%s", coveredVertices / each,
            (double) coveredBuffers / summaryFrames, drawnWater / each, waterVertices == 0 ? ", no image of the water"
                : String.format(Locale.ROOT, " instead of %.2f", waterVertices / each)));
        lastSummary = now;
        summaryFrames = 0;
        coveredVertices = 0;
        coveredBuffers = 0;
        waterVertices = 0;
        drawnWater = 0;
    }

    private static void report(long now) {
        frames++;
        if (now - lastReport < REPORT_INTERVAL) {
            return;
        }
        if (SETTINGS.measure) {
            StringBuilder text = new StringBuilder("[Horizon Cache] Opaque terrain of Distant Horizons, ")
                .append(frames).append(" frames. Graphics card, ms per frame:");
            String[] names = {"without cache", "redrawn", "reused"};
            double sum = 0;
            int count = 0;
            for (int i = 0; i < names.length; i++) {
                if (TIMER.count(i) > 0) {
                    text.append(String.format(Locale.ROOT, " %s %.2f (%d frames),", names[i], TIMER.average(i),
                        TIMER.count(i)));
                    sum += TIMER.average(i) * TIMER.count(i);
                    count += TIMER.count(i);
                }
            }
            text.append(count == 0 ? " no results." : String.format(Locale.ROOT, " average %.2f.", sum / count));
            if (vertices > 0) {
                text.append(String.format(Locale.ROOT, " Vertices per frame: %.2f of %.2f million.",
                    drawnVertices / 1e6 / frames, vertices / 2e6 / frames));
            }
            for (Schedule.Cause cause : Schedule.Cause.values()) {
                if (CAUSES[cause.ordinal()] > 0) {
                    text.append(' ').append(cause.name().toLowerCase(Locale.ROOT)).append(' ')
                        .append(CAUSES[cause.ordinal()]);
                }
            }
            System.out.println(text);
        }
        lastReport = now;
        frames = 0;
        vertices = 0;
        drawnVertices = 0;
        Arrays.fill(CAUSES, 0);
        TIMER.reset();
    }

    /** A part of the terrain, in the order of Distant Horizons. */
    private record Selection(List<Object> sections) implements IDhApiReadOnlyList<Object> {
        @Override
        public Object get(int index) {
            return sections.get(index);
        }

        @Override
        public int size() {
            return sections.size();
        }
    }
}
