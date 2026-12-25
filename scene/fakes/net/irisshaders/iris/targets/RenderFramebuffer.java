package net.irisshaders.iris.targets;
import com.mojang.renderpearl.api.textures.GpuTextureView;
public class RenderFramebuffer { public java.util.List<GpuTextureView> colors; public GpuTextureView depth; public java.util.List<GpuTextureView> getColorViews() { return colors; } public GpuTextureView getDepthView() { return depth; } }
