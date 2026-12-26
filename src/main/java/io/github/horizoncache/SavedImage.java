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
    private static final int UNIFORM_SIZE = 2 * 64 + 16;

    private final List<GpuTexture> copies = new ArrayList<>();
    private final List<GpuTextureView> views = new ArrayList<>();
    private final ByteBuffer uniforms = ByteBuffer.allocateDirect(UNIFORM_SIZE).order(ByteOrder.nativeOrder());
    private RenderPassLayout layout;
    private CompiledRenderPipeline pipeline;
    private List<GpuFormat> pipelineFormats = List.of();

    /** Saves the depth and the colours. */
    public void save(GpuTextureView depth, List<GpuTextureView> colors) {
        List<GpuTextureView> sources = new ArrayList<>(colors);
        sources.addFirst(depth);
        if (!fits(sources)) {
            release();
            for (GpuTextureView source : sources) {
                GpuTexture copy = RenderSystem.getDevice().createTexture("Horizon Cache / " + copies.size(),
                    GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING, source.texture().getFormat(),
                    source.getWidth(0), source.getHeight(0), 1, 1);
                copies.add(copy);
                views.add(RenderSystem.getDevice().createTextureView(copy));
            }
        }
        for (int i = 0; i < copies.size(); i++) {
            GpuTexture copy = copies.get(i);
            RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(sources.get(i).texture(), copy, 0, 0, 0, 0,
                0, copy.getWidth(0), copy.getHeight(0));
        }
    }

    private boolean fits(List<GpuTextureView> sources) {
        if (sources.size() != copies.size()) {
            return false;
        }
        for (int i = 0; i < copies.size(); i++) {
            GpuTexture copy = copies.get(i);
            GpuTextureView source = sources.get(i);
            if (copy.getFormat() != source.texture().getFormat() || copy.getWidth(0) != source.getWidth(0)
                || copy.getHeight(0) != source.getHeight(0)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Prepares everything that can fail, so that a problem shows up before terrain is left out.
     */
    public void prepare(GpuTextureView depth, List<GpuTextureView> colors) {
        List<GpuFormat> formats = new ArrayList<>();
        for (GpuTextureView color : colors) {
            formats.add(color.texture().getFormat());
        }
        formats.add(depth.texture().getFormat());
        if (pipeline != null && !pipeline.isClosed() && formats.equals(pipelineFormats)) {
            return;
        }
        closePipeline();
        layout = layout(formats);
        pipeline = compile(RenderSystem.getPipelineBuilder(), layout, colors.size());
        if (pipeline == null) {
            throw new IllegalStateException("cannot compile the shader");
        }
        pipelineFormats = formats;
    }

    /** The last format is the one of the depth. */
    static RenderPassLayout layout(List<GpuFormat> formats) {
        RenderPassLayout.Builder builder = RenderPassLayout.builder("Horizon Cache");
        RenderPassLayout.Builder.Subpass subpass = builder.withSubpass("Horizon Cache");
        for (int i = 0; i < formats.size() - 1; i++) {
            subpass.withColorAttachment(builder.withAttachment(formats.get(i)));
        }
        subpass.withDepthAttachment(builder.withAttachment(formats.getLast()));
        return builder.build();
    }

    static CompiledRenderPipeline compile(PipelineBuilder builder, RenderPassLayout layout, int colors) {
        BindGroupLayout.Builder group = BindGroupLayout.builder()
            .withUniform("Reuse", UniformType.UNIFORM_BUFFER)
            .withUniform("SavedDepth", UniformType.COMBINED_IMAGE_SAMPLER);
        for (int i = 0; i < colors; i++) {
            group.withUniform("SavedColor" + i, UniformType.COMBINED_IMAGE_SAMPLER);
        }
        Identifier name = Identifier.fromNamespaceAndPath("horizoncache", "reuse");
        RenderPipeline.Builder description = RenderPipeline.builder()
            .withLocation(name)
            .withVertexShader(name)
            .withFragmentShader(name)
            .withShaderDefine("COLORS", colors)
            .withBindGroupLayout(group.build())
            .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
            .withCull(false)
            .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN, true));
        for (int i = 0; i < colors; i++) {
            description.withColorTargetState(i, ColorTargetState.DEFAULT);
        }
        // The sources come straight from the mod, so this works without the resource loader of Fabric.
        return builder.compilePipeline(description.build(), layout.subpass(0), new Sources()).finishCompile();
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
        uniforms.position(0).limit(UNIFORM_SIZE);

        RenderPassDescriptor.Builder target = RenderPassDescriptor.builder(() -> "Horizon Cache", layout);
        for (GpuTextureView color : colors) {
            target.withAttachment(color);
        }
        target.withAttachment(depth);
        GpuSampler sampler = RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST);
        try (GpuBuffer buffer = RenderSystem.getDevice().createBuffer(() -> "Horizon Cache", GpuBuffer.USAGE_UNIFORM,
                 uniforms);
             RenderPass pass = RenderSystem.getDevice().createCommandEncoder().createRenderPass(
                 target.build(new RenderPass.RenderArea(0, 0, now.width, now.height)))) {
            pass.setPipeline(pipeline);
            pass.setUniform("Reuse", buffer);
            pass.setUniform("SavedDepth", views.getFirst(), sampler);
            for (int i = 0; i < colors.size(); i++) {
                pass.setUniform("SavedColor" + i, views.get(i + 1), sampler);
            }
            pass.draw(3, 1, 0, 0);
        }
    }

    public void release() {
        views.forEach(GpuTextureView::close);
        copies.forEach(GpuTexture::close);
        views.clear();
        copies.clear();
    }

    private void closePipeline() {
        if (pipeline != null) {
            pipeline.close();
            pipeline = null;
            pipelineFormats = List.of();
        }
    }

    /** Reads the two shaders of the mod. */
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
