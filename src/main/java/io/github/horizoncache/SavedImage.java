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

/** What the shader pack draws for distant terrain, in textures of the mod. They never leave the graphics card. */
public final class SavedImage {
    /** More textures than any known pack fills for this terrain. */
    public static final int MOST_COLORS = 4;
    /** The depth of the saved terrain, of the chunks, and of Distant Horizons without water and with it. */
    private static final List<String> WATER_INPUTS = List.of("SavedTerrain", "Chunks", "Terrain", "Drawn");
    private static final int UNIFORM_SIZE = 2 * 64 + 16;

    /** What is reused: the depth, then the colours. */
    private final Copies saved = new Copies("saved");
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(UNIFORM_SIZE).order(ByteOrder.nativeOrder());
    private final boolean water;
    private Program reuse;

    /** @param water whether this is the image of the water, which lies on top of the terrain of another image */
    public SavedImage(boolean water) {
        this.water = water;
    }

    /** Where the colours of the terrain are drawn that is kept. */
    public List<GpuTextureView> colors() {
        return saved.views.subList(1, saved.views.size());
    }

    public GpuTextureView depth() {
        return saved.views.getFirst();
    }

    private void fill(Matrix4f toSaved, Matrix4f toNow, View now, float third, float fourth) {
        toSaved.get(0, uniforms);
        toNow.get(64, uniforms);
        uniforms.putFloat(128, now.usedWidth());
        uniforms.putFloat(132, now.usedHeight());
        uniforms.putFloat(136, third);
        uniforms.putFloat(140, fourth);
    }

    private void bindSaved(RenderPass pass, GpuSampler sampler) {
        pass.setUniform("SavedDepth", saved.views.getFirst(), sampler);
        for (int i = 1; i < saved.views.size(); i++) {
            pass.setUniform("SavedColor" + (i - 1), saved.views.get(i), sampler);
        }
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

        private void prepare(List<GpuFormat> formats, int width, int height) {
            if (fits(formats, width, height)) {
                return;
            }
            release();
            for (GpuFormat format : formats) {
                GpuTexture texture = RenderSystem.getDevice().createTexture("Horizon Cache / " + name,
                    GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC
                        | GpuTexture.USAGE_TEXTURE_BINDING,
                    format, width, height, 1, 1);
                textures.add(texture);
                views.add(RenderSystem.getDevice().createTextureView(texture));
            }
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

    /** Prepares everything that can fail, and empties the image. */
    public void prepare(GpuTextureView depth, List<GpuTextureView> colors) {
        create(depth, colors);
        // Where the depth is empty, the colours are not used.
        RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(depth().texture(), 0);
    }

    private void create(GpuTextureView depth, List<GpuTextureView> colors) {
        reuse = program(reuse, water ? "water" : "reuse", "Reuse", formats(colors), depth.texture().getFormat(), water);
        saved.prepare(formats(withDepth(depth, colors)), depth.getWidth(0), depth.getHeight(0));
    }

    /**
     * Prepares the image of the water. It begins with the depth of the saved terrain, so that hills hide water, and
     * with what the textures of the shader pack hold before any water is drawn, because water is mixed with that.
     */
    public void prepareOver(SavedImage terrain, GpuTextureView depth, List<GpuTextureView> colors) {
        create(depth, colors);
        copy(terrain.depth().texture(), depth().texture());
        for (int i = 0; i < colors.size(); i++) {
            copy(colors.get(i).texture(), colors().get(i).texture());
        }
    }

    static void copy(GpuTexture from, GpuTexture to) {
        RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(from, to, 0, 0, 0, 0, 0,
            from.getWidth(0), from.getHeight(0));
    }

    private static Program program(Program old, String name, String block, List<GpuFormat> formats, GpuFormat depth,
                                   boolean water) {
        if (old != null && !old.pipeline.isClosed() && old.formats.equals(formats) && old.depth == depth) {
            return old;
        }
        if (old != null) {
            old.pipeline.close();
        }
        RenderPassLayout layout = layout(formats, depth);
        CompiledRenderPipeline pipeline = compile(RenderSystem.getPipelineBuilder(), layout, name, block, formats.size(), water);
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
                                          int colors, boolean water) {
        BindGroupLayout.Builder group = BindGroupLayout.builder()
            .withUniform(block, UniformType.UNIFORM_BUFFER)
            .withUniform("SavedDepth", UniformType.COMBINED_IMAGE_SAMPLER);
        for (int i = 0; i < colors; i++) {
            group.withUniform("SavedColor" + i, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        if (water) {
            for (String depth : WATER_INPUTS) {
                group.withUniform(depth, UniformType.COMBINED_IMAGE_SAMPLER);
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
            .withDepthStencilState(new DepthStencilState(
                // The shader compares the depth of water itself, because it needs some tolerance.
                water ? CompareOp.ALWAYS_PASS : CompareOp.GREATER_THAN, true));
        for (int i = 0; i < colors; i++) {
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
        fill(toSaved, toNow, now, pixels, show ? 1 : 0);
        reuse.run(depth, colors, uniforms, now, this::bindSaved);
    }

    /**
     * Fills the textures of this frame with the saved water.
     *
     * @param depths what the shader compares with, in the order of its inputs
     */
    public void drawWater(GpuTextureView depth, List<GpuTextureView> colors, List<GpuTextureView> depths,
                          Matrix4f toSaved, Matrix4f toNow, View now, int pixels, boolean show) {
        fill(toSaved, toNow, now, pixels, show ? 1 : 0);
        reuse.run(depth, colors, uniforms, now, (pass, sampler) -> {
            bindSaved(pass, sampler);
            for (int i = 0; i < depths.size(); i++) {
                pass.setUniform(WATER_INPUTS.get(i), depths.get(i), sampler);
            }
        });
    }

    public void release() {
        saved.release();
    }

    /** Reads the shaders of the mod. */
    static final class Sources implements ShaderSource {
        @Override
        public String getShader(Identifier name, ShaderType type) {
            // Both images are moved by the same shader. Water only adds a few comparisons.
            String file = "/horizoncache/reuse" + (type == ShaderType.VERTEX ? ".vsh" : ".fsh");
            try (InputStream stream = SavedImage.class.getResourceAsStream(file)) {
                if (stream == null) {
                    return null;
                }
                String source = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
                return name.getPath().equals("water")
                    ? source.replaceFirst("(#version \\d+\n)", "$1#define WATER\n") : source;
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
