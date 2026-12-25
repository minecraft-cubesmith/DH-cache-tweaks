package net.irisshaders.iris.targets;
import com.mojang.renderpearl.api.textures.GpuTextureView;
public class RenderFramebuffer { public native java.util.List<GpuTextureView> getColorViews(); public native GpuTextureView getDepthView(); }
