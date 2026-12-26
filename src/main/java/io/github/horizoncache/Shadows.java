package io.github.horizoncache;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Knows whether the mod Shadow Pause has drawn the shadows of the terrain in this frame. Both redraws take long,
 * so distant terrain waits for the next frame then. Without that mod, nothing ever waits.
 */
final class Shadows {
    private static final String OWNER = "io.github.shadowpause.ShadowPause";

    private MethodHandle keeping;
    private boolean searched;
    private boolean kept;

    /**
     * Has to be called once per frame, after Iris has begun with it.
     *
     * @return whether to wait. This is never true twice in a row, even if shadows are drawn in every frame or
     *     Shadow Pause is switched off.
     */
    boolean areNew() {
        return changesTo(isKeeping());
    }

    /** The part without the other mod, for tests. */
    boolean changesTo(boolean keepsNow) {
        boolean redrawn = kept && !keepsNow;
        kept = keepsNow;
        return redrawn;
    }

    private boolean isKeeping() {
        if (!searched) {
            searched = true;
            keeping = find();
        }
        if (keeping == null) {
            return false;
        }
        try {
            return (boolean) keeping.invokeExact();
        } catch (Throwable throwable) {
            keeping = null;
            System.out.println("[Horizon Cache] Cannot ask Shadow Pause for its shadows: " + throwable);
            return false;
        }
    }

    private static MethodHandle find() {
        if (!FabricLoader.getInstance().isModLoaded("shadowpause")) {
            return null;
        }
        try {
            return MethodHandles.publicLookup().findStatic(Class.forName(OWNER), "isKeeping",
                MethodType.methodType(boolean.class));
        } catch (ReflectiveOperationException | LinkageError exception) {
            System.out.println("[Horizon Cache] This version of Shadow Pause is not known: " + exception);
            return null;
        }
    }
}
