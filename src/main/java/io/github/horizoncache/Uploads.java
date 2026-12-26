package io.github.horizoncache;

/** A buffer of terrain that knows when it was filled. New terrain can have as many vertices as the old one. */
public interface Uploads {
    /** Another number after each upload, different for all buffers. */
    int horizoncache$upload();
}
