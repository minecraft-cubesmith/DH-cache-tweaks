#version 330
#extension GL_ARB_separate_shader_objects : require

// Puts the saved image of distant terrain where it belongs now. COLORS is the number of
// textures that the shader pack fills for this terrain.
//
// For every pixel, the place in the saved image depends on the distance of what is there,
// which is only known in the saved image. So the search starts with a guess, looks at the
// distance there, and corrects the place a few times.

uniform sampler2D SavedDepth;
uniform sampler2D SavedColor0;
#if COLORS > 1
uniform sampler2D SavedColor1;
#endif
#if COLORS > 2
uniform sampler2D SavedColor2;
#endif
#if COLORS > 3
uniform sampler2D SavedColor3;
#endif

#ifdef WATER
uniform sampler2D SavedTerrain; // the saved image without water
uniform sampler2D Chunks;       // everything that is not from Distant Horizons
uniform sampler2D Terrain;      // Distant Horizons in this frame, without water
uniform sampler2D Drawn;        // the same with the water that was drawn normally
#endif

layout(std140) uniform Reuse {
    mat4 ToSaved;   // from a place in the textures of now to the saved ones
    mat4 ToNow;     // the other way round
    vec4 Area;      // used part of the textures in pixels, widest movement, tint
};

layout(location = 0) out vec4 color0;
#if COLORS > 1
layout(location = 1) out vec4 color1;
#endif
#if COLORS > 2
layout(location = 2) out vec4 color2;
#endif
#if COLORS > 3
layout(location = 3) out vec4 color3;
#endif

vec2 textures;

vec2 savedPlace(vec2 place, float depth) {
    vec4 result = ToSaved * vec4(place / textures * 2.0 - 1.0, depth, 1.0);
    return (result.xy / result.w * 0.5 + 0.5) * textures;
}

ivec2 pixelAt(vec2 place) {
    return ivec2(clamp(place, vec2(0.5), Area.xy - 0.5));
}

float depthAt(vec2 place) {
    return texelFetch(SavedDepth, pixelAt(place), 0).x;
}

// Follows a guess. Returns how many pixels the result is away from where it should be.
float follow(vec2 place, float depth, out ivec2 pixel, out float result) {
    vec3 now;
    result = depth;
    for (int i = 0; i < 4; i++) {
        pixel = pixelAt(savedPlace(place, result));
        float there = texelFetch(SavedDepth, pixel, 0).x;
        vec4 moved = ToNow * vec4((vec2(pixel) + 0.5) / textures * 2.0 - 1.0, there, 1.0);
        now = vec3((moved.xy / moved.w * 0.5 + 0.5) * textures, moved.z / moved.w);
        result = there > 0.0 ? now.z : 0.0;
    }
    vec2 error = abs(now.xy - place);
    return max(error.x, error.y);
}

void main() {
    textures = vec2(textureSize(SavedDepth, 0));
    vec2 place = gl_FragCoord.xy;
    if (any(greaterThan(place, Area.xy))) discard;

    #ifdef WATER
        // Chunks hide all water of Distant Horizons, like in the shader pack. Water that was drawn
        // in this frame stays, because water that is drawn twice is too dark.
        ivec2 here = ivec2(place);
        float terrain = texelFetch(Terrain, here, 0).x;
        if (texelFetch(Chunks, here, 0).x > 0.0 || texelFetch(Drawn, here, 0).x != terrain) discard;
    #endif

    // Terrain that the saved image does not reach is drawn normally.
    vec2 guess = savedPlace(place, 0.0);
    if (any(lessThan(guess, vec2(-Area.z - 1.0))) || any(greaterThan(guess, Area.xy + Area.z + 1.0))) discard;

    // What is here now was not further away than the widest movement.
    float middle = depthAt(guess);
    float nearest = middle, farthest = middle;
    for (int i = 0; i < 8; i++) {
        float angle = float(i) * 0.785398;
        float there = depthAt(guess + vec2(cos(angle), sin(angle)) * Area.z);
        nearest = max(nearest, there);
        farthest = min(farthest, there);
    }
    if (nearest <= 0.0) discard;

    // The nearest terrain hides the rest. If nothing fits, this place was hidden in the
    // saved image, and it gets what is behind it.
    ivec2 pixel;
    float depth;
    if (follow(place, nearest, pixel, depth) > 1.0 && follow(place, middle, pixel, depth) > 1.0) {
        follow(place, farthest, pixel, depth);
    }
    if (depth <= 0.0) discard;

    #ifdef WATER
        float saved = texelFetch(SavedDepth, pixel, 0).x;
        if (saved == texelFetch(SavedTerrain, pixel, 0).x) discard;
        // The ground below shallow water can come from the next pixel of its own image. Without some
        // tolerance it would stick out. Seen from the side, pixels are further apart.
        float above = texelFetch(SavedDepth, pixelAt(vec2(pixel) + vec2(0.5, 1.5)), 0).x;
        float below = texelFetch(SavedDepth, pixelAt(vec2(pixel) + vec2(0.5, -0.5)), 0).x;
        float slope = min(abs(above - saved), abs(below - saved)) / saved;
        if (terrain > depth * (1.0 + clamp(2.0 * slope, 0.01, 0.1))) discard;
        // Shader packs find water by its depth, which must be in front of the terrain.
        depth = max(depth, terrain * 1.0005);
    #endif

    color0 = texelFetch(SavedColor0, pixel, 0);
    #if COLORS > 1
        color1 = texelFetch(SavedColor1, pixel, 0);
    #endif
    #if COLORS > 2
        color2 = texelFetch(SavedColor2, pixel, 0);
    #endif
    #if COLORS > 3
        color3 = texelFetch(SavedColor3, pixel, 0);
    #endif
    color0.rgb *= mix(vec3(1.0), vec3(1.6, 0.4, 1.6), Area.w);
    gl_FragDepth = depth;
}
