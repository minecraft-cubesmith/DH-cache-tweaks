package io.github.horizoncache;

import java.nio.ByteBuffer;
import java.util.function.ToIntFunction;

/**
 * Everything that changes the light of distant terrain, as numbers. This class does not know Iris,
 * so that it can be tested alone.
 */
public final class Light {
    /**
     * A value of Iris or of the shader pack.
     *
     * @param limit a smaller difference cannot be seen
     */
    private record Value(String name, int size, boolean whole, double limit) {
    }

    /** The sun takes 1.7 seconds for this, and nothing gets more than 1 % brighter or darker. */
    private static final double SUN = 0.0014;
    private static final Value[] VALUES = {
        new Value("sunAngle", 1, false, SUN),
        new Value("shadowAngle", 1, false, SUN),
        new Value("lightDir", 3, false, 0.0088),
        new Value("lightFlip", 1, false, 0.02),
        new Value("daytime", 4, false, 0.02),
        new Value("skyColor", 3, false, 0.02),
        new Value("rainStrength", 1, false, 0.02),
        new Value("wetness", 1, false, 0.02),
        new Value("thunderStrength", 1, false, 0.02),
        new Value("nightVision", 1, false, 0.02),
        new Value("blindness", 1, false, 0.02),
        new Value("darknessFactor", 1, false, 0.02),
        new Value("screenBrightness", 1, false, 0.01),
        new Value("RMoonPhaseOcclusion", 1, false, 0.02),
        new Value("moonPhase", 1, true, 0.5),
        new Value("isEyeInWater", 1, true, 0.5)
    };
    private static final int SIZE = 23;

    private final double[] numbers = new double[SIZE];
    private boolean known;

    /**
     * @param places where a value is in the data, or -1
     */
    public void read(ByteBuffer data, ToIntFunction<String> places) {
        known = places.applyAsInt("sunAngle") >= 0;
        int next = 0;
        for (Value value : VALUES) {
            int place = places.applyAsInt(value.name);
            for (int i = 0; i < value.size; i++) {
                numbers[next++] = place < 0 ? 0 : value.whole ? data.getInt(place + 4 * i) : data.getFloat(place + 4 * i);
            }
        }
    }

    /** Without the sun, nobody can tell whether the light has changed. */
    public boolean known() {
        return known;
    }

    public void copyFrom(Light other) {
        System.arraycopy(other.numbers, 0, numbers, 0, SIZE);
        known = other.known;
    }

    /** Whether the terrain looks different in this light. */
    public boolean differs(Light other) {
        return differs(other, 1, 1);
    }

    /**
     * Whether something sudden has happened, like leaving the water or another time of the day. The usual way of
     * the sun stays below this for 40 seconds.
     */
    public boolean jumps(Light other) {
        return differs(other, 25, 5);
    }

    private boolean differs(Light other, double sunTimes, double times) {
        int next = 0;
        for (Value value : VALUES) {
            for (int i = 0; i < value.size; i++) {
                double difference = Math.abs(numbers[next] - other.numbers[next]);
                next++;
                if (value.limit == SUN) {
                    // The angle goes from 0 to 1 and starts again.
                    difference = Math.min(difference, Math.abs(1 - difference));
                }
                double factor = value.whole ? 1 : value.limit == SUN || value.name.equals("lightDir") ? sunTimes : times;
                if (!(difference <= factor * value.limit)) {
                    return true;
                }
            }
        }
        return false;
    }
}
