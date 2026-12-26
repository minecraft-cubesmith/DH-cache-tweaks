package io.github.horizoncache;

import com.mojang.blaze3d.pipeline.PipelineBuilder;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.pipeline.ShaderSource;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.commands.RenderPassDescriptor;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPassLayout;
import com.mojang.renderpearl.api.pipeline.ShaderType;
import com.mojang.renderpearl.api.pipeline.UniformType;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;

/** Copies of what the shader pack wrote for distant terrain. They never leave the graphics card. */
public final class SavedImage {
    /** More textures than any known pack fills for this terrain. */
    public static final int MOST_COLORS = 4;
    private static final int UNIFORM_SIZE = 2 * 64 + 2 * 16;

    /** New images count at least this much in the average. The offsets of anti-aliasing repeat after 8. */
    private static final int MOST_AVERAGED = 16;
    private static final GpuFormat HISTORY = GpuFormat.RGBA16_FLOAT;

    /** What is reused: the depth, then the colours. */
    private final Copies saved = new Copies("saved");
    /** What was drawn last, before it became a part of the average. */
    private final Copies fresh = new Copies("fresh");
    /** The colours without distant terrain. */
    private final Copies behind = new Copies("behind");
    /** The averages, once to read and once to write. */
    private final Copies[] averages = {new Copies("average 1"), new Copies("average 2")};
    private int current;
    /** How many images the average has, and where the camera was in the last one. */
    private int averaged;
    private final View last = new View();
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(UNIFORM_SIZE).order(ByteOrder.nativeOrder());
    private Program reuse;
    private Program merge;

    /** Called before distant terrain is drawn. */
    public void before(List<GpuTextureView> colors) {
        behind.fill(colors);
    }

    /** Saves the depth and the colours as they are. */
    public void save(GpuTextureView depth, List<GpuTextureView> colors) {
        saved.fill(withDepth(depth, colors));
        averaged = 0;
    }

    /**
     * Adds what was drawn to the average, shows the average, and saves it.
     *
     * @param border terrain further away than this does not touch terrain that is drawn in every frame
     */
    public void average(GpuTextureView depth, List<GpuTextureView> colors, View now, double border) {
        List<GpuTextureView> all = withDepth(depth, colors);
        fresh.fill(all);
        boolean same = saved.fits(all);
        if (!same) {
            // The shader reads it even if nothing is in there yet.
            saved.fill(all);
        }
        for (Copies average : averages) {
            same &= average.prepare(List.of(HISTORY), now.width, now.height);
        }
        if (!same || averaged > 0 && !now.fits(last)) {
            averaged = 0;
        }
        View from = averaged > 0 ? last : now;
        now.steadyTo(from).get(0, uniforms);
        from.steadyTo(now).get(64, uniforms);
        uniforms.putFloat(128, now.usedWidth());
        uniforms.putFloat(132, now.usedHeight());
        uniforms.putFloat(136, 1f / Math.min(averaged + 1, MOST_AVERAGED));
        uniforms.putFloat(140, averaged > 0 ? 1 : 0);
        uniforms.putFloat(144, now.depthOf(border));

        List<GpuTextureView> targets = new ArrayList<>(colors);
        targets.add(averages[1 - current].views.getFirst());
        merge.run(depth, targets, uniforms, now, (pass, sampler) -> {
            pass.setUniform("FreshDepth", fresh.views.getFirst(), sampler);
            pass.setUniform("SavedDepth", saved.views.getFirst(), sampler);
            pass.setUniform("History", averages[current].views.getFirst(), sampler);
            for (int i = 0; i < colors.size(); i++) {
                pass.setUniform("FreshColor" + i, fresh.views.get(i + 1), sampler);
                pass.setUniform("BehindColor" + i, behind.views.get(i), sampler);
                if (i > 0) {
                    pass.setUniform("SavedColor" + i, saved.views.get(i + 1), sampler);
                }
            }
        });
        current = 1 - current;
        averaged++;
        last.copyFrom(now);
        saved.fill(all);
    }

    private static List<GpuTextureView> withDepth(GpuTextureView depth, List<GpuTextureView> colors) {
        List<GpuTextureView> all = new ArrayList<>(colors);
        all.addFirst(depth);
        return all;
    }

    /** Textures of the mod that are as large as the ones of the shader pack. */
    private static final class Copies {
        final String name;
        final List<GpuTexture> textures = new ArrayList<>();
        final List<GpuTextureView> views = new ArrayList<>();

        Copies(String name) {
            this.name = name;
        }

        void fill(List<GpuTextureView> sources) {
            prepare(formats(sources), sources.getFirst().getWidth(0), sources.getFirst().getHeight(0));
            for (int i = 0; i < textures.size(); i++) {
                GpuTexture copy = textures.get(i);
                RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(sources.get(i).texture(), copy, 0, 0, 0,
                    0, 0, copy.getWidth(0), copy.getHeight(0));
            }
        }

        boolean fits(List<GpuTextureView> sources) {
            return fits(formats(sources), sources.getFirst().getWidth(0), sources.getFirst().getHeight(0));
        }

        private boolean fits(List<GpuFormat> formats, int width, int height) {
            if (formats.size() != textures.size()) {
                return false;
            }
            for (int i = 0; i < textures.size(); i++) {
                GpuTexture texture = textures.get(i);
                if (texture.getFormat() != formats.get(i) || texture.getWidth(0) != width || texture.getHeight(0) != height) {
                    return false;
                }
            }
            return true;
        }

        /** Returns false if the old content is gone. */
        boolean prepare(List<GpuFormat> formats, int width, int height) {
            if (fits(formats, width, height)) {
                return true;
            }
            release();
            for (GpuFormat format : formats) {
                GpuTexture texture = RenderSystem.getDevice().createTexture("Horizon Cache / " + name,
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING | GpuTexture.USAGE_RENDER_ATTACHMENT,
                    format, width, height, 1, 1);
                textures.add(texture);
                views.add(RenderSystem.getDevice().createTextureView(texture));
            }
            return false;
        }

        void release() {
            views.forEach(GpuTextureView::close);
            textures.forEach(GpuTexture::close);
            views.clear();
            textures.clear();
        }
    }

    private static List<GpuFormat> formats(List<GpuTextureView> textures) {
        List<GpuFormat> formats = new ArrayList<>();
        for (GpuTextureView texture : textures) {
            formats.add(texture.texture().getFormat());
        }
        return formats;
    }

    /**
     * Prepares everything that can fail, so that a problem shows up before terrain is left out.
     */
    public void prepare(GpuTextureView depth, List<GpuTextureView> colors, boolean smooth) {
        List<GpuFormat> formats = formats(colors);
        GpuFormat depthFormat = depth.texture().getFormat();
        reuse = program(reuse, "reuse", "Reuse", formats, formats.size(), depthFormat, CompareOp.GREATER_THAN);
        if (smooth) {
            List<GpuFormat> more = new ArrayList<>(formats);
            more.add(HISTORY);
            merge = program(merge, "merge", "Merge", more, formats.size(), depthFormat, CompareOp.ALWAYS_PASS);
        }
    }

    private static Program program(Program old, String name, String block, List<GpuFormat> formats, int colors,
                                   GpuFormat depth, CompareOp compare) {
        if (old != null && !old.pipeline.isClosed() && old.formats.equals(formats) && old.depth == depth) {
            return old;
        }
        if (old != null) {
            old.pipeline.close();
        }
        RenderPassLayout layout = layout(formats, depth);
        CompiledRenderPipeline pipeline = compile(RenderSystem.getPipelineBuilder(), layout, name, block, formats.size(),
            colors, compare);
        if (pipeline == null) {
            throw new IllegalStateException("cannot compile the shader " + name);
        }
        return new Program(name, block, formats, depth, layout, pipeline);
    }

    static RenderPassLayout layout(List<GpuFormat> formats, GpuFormat depth) {
        RenderPassLayout.Builder builder = RenderPassLayout.builder("Horizon Cache");
        RenderPassLayout.Builder.Subpass subpass = builder.withSubpass("Horizon Cache");
        for (GpuFormat format : formats) {
            subpass.withColorAttachment(builder.withAttachment(format));
        }
        subpass.withDepthAttachment(builder.withAttachment(depth));
        return builder.build();
    }

    static CompiledRenderPipeline compile(PipelineBuilder builder, RenderPassLayout layout, String shader, String block,
                                          int targets, int colors, CompareOp compare) {
        boolean merges = shader.equals("merge");
        BindGroupLayout.Builder group = BindGroupLayout.builder()
            .withUniform(block, UniformType.UNIFORM_BUFFER)
            .withUniform("SavedDepth", UniformType.COMBINED_IMAGE_SAMPLER);
        if (merges) {
            group.withUniform("FreshDepth", UniformType.COMBINED_IMAGE_SAMPLER);
            group.withUniform("History", UniformType.COMBINED_IMAGE_SAMPLER);
        }
        for (int i = 0; i < colors; i++) {
            if (merges) {
                group.withUniform("FreshColor" + i, UniformType.COMBINED_IMAGE_SAMPLER);
                group.withUniform("BehindColor" + i, UniformType.COMBINED_IMAGE_SAMPLER);
            }
            if (!merges || i > 0) {
                group.withUniform("SavedColor" + i, UniformType.COMBINED_IMAGE_SAMPLER);
            }
        }
        Identifier name = Identifier.fromNamespaceAndPath("horizoncache", shader);
        RenderPipeline.Builder description = RenderPipeline.builder()
            .withLocation(name)
            .withVertexShader(name)
            .withFragmentShader(name)
            .withShaderDefine("COLORS", colors)
            .withBindGroupLayout(group.build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .withDepthStencilState(new DepthStencilState(compare, true));
        for (int i = 0; i < targets; i++) {
            description.withColorTargetState(i, ColorTargetState.DEFAULT);
        }
        // The sources come straight from the mod, so this works without the resource loader of Fabric.
        return builder.compilePipeline(description.build(), layout.subpass(0), new Sources()).finishCompile();
    }

    /** Binds the textures of a pass. */
    private interface Inputs {
        void bind(RenderPass pass, GpuSampler sampler);
    }

    /** A full-screen pass. */
    private record Program(String name, String block, List<GpuFormat> formats, GpuFormat depth, RenderPassLayout layout,
                           CompiledRenderPipeline pipeline) {
        void run(GpuTextureView depth, List<GpuTextureView> targets, ByteBuffer uniforms, View now, Inputs inputs) {
            uniforms.position(0).limit(UNIFORM_SIZE);
            RenderPassDescriptor.Builder target = RenderPassDescriptor.builder(() -> "Horizon Cache / " + name, layout);
            for (GpuTextureView color : targets) {
                target.withAttachment(color);
            }
            target.withAttachment(depth);
            GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
            try (GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Horizon Cache", GpuBuffer.USAGE_UNIFORM,
                     uniforms);
                 RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                     target.build(new RenderPass.RenderArea(0, 0, now.width, now.height)))) {
                pass.setPipeline(pipeline);
                pass.setUniform(block, buffer);
                inputs.bind(pass, sampler);
                pass.draw(3, 1, 0, 0);
            }
        }
    }

    /** Fills the textures of this frame with the saved terrain. */
    public void draw(GpuTextureView depth, List<GpuTextureView> colors, Matrix4f toSaved, Matrix4f toNow, View now,
                     int pixels, boolean show) {
        toSaved.get(0, uniforms);
        toNow.get(64, uniforms);
        uniforms.putFloat(128, now.usedWidth());
        uniforms.putFloat(132, now.usedHeight());
        uniforms.putFloat(136, pixels);
        uniforms.putFloat(140, show ? 1 : 0);
        reuse.run(depth, colors, uniforms, now, (pass, sampler) -> {
            pass.setUniform("SavedDepth", saved.views.getFirst(), sampler);
            for (int i = 0; i < colors.size(); i++) {
                pass.setUniform("SavedColor" + i, saved.views.get(i + 1), sampler);
            }
        });
    }

    public void release() {
        averaged = 0;
        saved.release();
        fresh.release();
        behind.release();
        for (Copies average : averages) {
            average.release();
        }
    }

    /** Reads the shaders of the mod. */
    static final class Sources implements ShaderSource {
        @Override
        public String getShader(Identifier name, ShaderType type) {
            String file = "/horizoncache/" + name.getPath() + (type == ShaderType.VERTEX ? ".vsh" : ".fsh");
            try (InputStream stream = SavedImage.class.getResourceAsStream(file)) {
                return stream == null ? null : new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            } catch (IOException exception) {
                return null;
            }
        }

        @Override
        public ShaderSource.CachedIncludeSource getInclude(Identifier name) {
            return null;
        }

        @Override
        public void close() {
        }
    }
}
