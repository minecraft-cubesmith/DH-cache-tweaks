package io.github.horizoncache;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;

/** Two depth textures for the image of the water. */
final class DepthCopies {
    private GpuTexture empty;
    private GpuTexture now;
    private GpuTextureView nowView;

    /** A texture with nothing in it, as large as another one. */
    GpuTexture empty(GpuTexture like) {
        if (!fits(empty, like)) {
            if (empty != null) {
                empty.close();
            }
            empty = create("empty", like);
            RenderSystem.getDevice().createCommandEncoder().clearDepthTexture(empty, 0);
        }
        return empty;
    }

    /** What a texture holds now. A shader cannot read the texture that it draws into. */
    GpuTextureView now(GpuTextureView depth) {
        GpuTexture source = depth.texture();
        if (!fits(now, source)) {
            releaseNow();
            now = create("depth", source);
            nowView = RenderSystem.getDevice().createTextureView(now);
        }
        SavedImage.copy(source, now);
        return nowView;
    }

    private static boolean fits(GpuTexture texture, GpuTexture like) {
        return texture != null && texture.getFormat() == like.getFormat() && texture.getWidth(0) == like.getWidth(0)
            && texture.getHeight(0) == like.getHeight(0);
    }

    private static GpuTexture create(String name, GpuTexture like) {
        GpuFormat format = like.getFormat();
        return RenderSystem.getDevice().createTexture("Horizon Cache / " + name,
            GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_COPY_SRC
                | GpuTexture.USAGE_TEXTURE_BINDING, format, like.getWidth(0), like.getHeight(0), 1, 1);
    }

    private void releaseNow() {
        if (now != null) {
            nowView.close();
            now.close();
            now = null;
        }
    }

    void release() {
        if (empty != null) {
            empty.close();
            empty = null;
        }
        releaseNow();
    }
}
