#version 330
#extension GL_ARB_separate_shader_objects : require

// Adds newly drawn distant terrain to the average of the earlier images. COLORS is the number
// of textures that the shader pack fills for this terrain.
//
// Far away, many faces are smaller than a pixel. A single image shows one of them per pixel,
// and the next image, with another offset of the anti-aliasing, a different one. The colour is
// therefore averaged, and so is the share of images with terrain in this pixel, because the
// outline of trees has the same problem. Everything else cannot be averaged and is the latest.

uniform sampler2D FreshDepth;
uniform sampler2D SavedDepth;
uniform sampler2D History;      // average colour times share, share of terrain
uniform sampler2D FreshColor0;
uniform sampler2D BehindColor0;
#if COLORS > 1
uniform sampler2D FreshColor1;
uniform sampler2D BehindColor1;
uniform sampler2D SavedColor1;
#endif
#if COLORS > 2
uniform sampler2D FreshColor2;
uniform sampler2D BehindColor2;
uniform sampler2D SavedColor2;
#endif
#if COLORS > 3
uniform sampler2D FreshColor3;
uniform sampler2D BehindColor3;
uniform sampler2D SavedColor3;
#endif

layout(std140) uniform Merge {
    mat4 ToSaved;   // from a place now to the one in the last image, without anti-aliasing offsets
    mat4 ToNow;     // the other way round
    vec4 Area;      // used part of the textures in pixels, weight of the new image, history is usable
    vec4 Limit;     // depth of terrain that is far behind the border to closer terrain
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
layout(location = COLORS) out vec4 history;

// Below this share, terrain is left out.
const float FEWEST = 0.06;

vec2 textures;

vec4 historyAt(vec2 place) {
    // Exactly the old pixel if the camera has not moved.
    vec2 corner = place - 0.5;
    ivec2 low = ivec2(floor(corner + 0.002));
    vec2 part = max(corner - vec2(low), 0.0);
    part *= step(0.004, part);
    ivec2 last = ivec2(Area.xy) - 1;
    vec4 bottom = mix(texelFetch(History, clamp(low, ivec2(0), last), 0),
                      texelFetch(History, clamp(low + ivec2(1, 0), ivec2(0), last), 0), part.x);
    vec4 top = mix(texelFetch(History, clamp(low + ivec2(0, 1), ivec2(0), last), 0),
                   texelFetch(History, clamp(low + ivec2(1, 1), ivec2(0), last), 0), part.x);
    return mix(bottom, top, part.y);
}

void main() {
    textures = vec2(textureSize(FreshDepth, 0));
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    ivec2 last = ivec2(Area.xy) - 1;
    if (any(greaterThan(pixel, last))) discard;

    float depth = texelFetch(FreshDepth, pixel, 0).x;
    bool present = depth > 0.0;
    vec4 color = texelFetch(FreshColor0, pixel, 0);

    // What the new image has around this pixel
    vec3 darkest = vec3(1e30), brightest = vec3(0.0);
    float nearest = 0.0;
    int terrain = 0;
    bool skyAbove = false;
    for (int y = -2; y <= 2; y++) {
        for (int x = -2; x <= 2; x++) {
            ivec2 other = clamp(pixel + ivec2(x, y), ivec2(0), last);
            float there = texelFetch(FreshDepth, other, 0).x;
            if (there > 0.0) {
                vec3 value = texelFetch(FreshColor0, other, 0).rgb;
                darkest = min(darkest, value);
                brightest = max(brightest, value);
                nearest = max(nearest, there);
                terrain++;
            } else if (y > 0) {
                skyAbove = true;
            }
        }
    }
    // Where distant terrain ends because closer terrain begins, there is no sky behind it.
    skyAbove = skyAbove && nearest < Limit.x;
    history = vec4(0.0);
    if (terrain == 0) {
        // Nothing was drawn here, so the textures already have what is behind.
        color0 = color;
        #if COLORS > 1
            color1 = texelFetch(FreshColor1, pixel, 0);
        #endif
        #if COLORS > 2
            color2 = texelFetch(FreshColor2, pixel, 0);
        #endif
        #if COLORS > 3
            color3 = texelFetch(FreshColor3, pixel, 0);
        #endif
        gl_FragDepth = 0.0;
        return;
    }

    vec4 old = ToSaved * vec4(gl_FragCoord.xy / textures * 2.0 - 1.0, present ? depth : nearest, 1.0);
    vec2 place = (old.xy / old.w * 0.5 + 0.5) * textures;
    ivec2 oldPixel = clamp(ivec2(place), ivec2(0), last);
    bool known = Area.w > 0.5 && old.w > 0.0 && all(greaterThan(place, vec2(0.0))) && all(lessThan(place, Area.xy));

    history = present ? vec4(color.rgb, 1.0) : vec4(0.0);
    if (known) {
        vec4 before = historyAt(place);
        // Changed terrain or light must not leave traces: only colours that are around here now.
        vec3 average = clamp(before.rgb / max(before.a, 1e-4), darkest, brightest);
        // A share that was never seen says nothing about the colour.
        if (before.a > 0.001) history = mix(vec4(average, 1.0) * before.a, history, Area.z);
        else if (!present) history = vec4(0.0);
        else history *= Area.z;
    }
    if (terrain == 25) history /= max(history.a, 1e-4);

    float share = history.a;
    float savedDepth = known ? texelFetch(SavedDepth, oldPixel, 0).x : 0.0;
    bool keep = !present && share >= FEWEST && savedDepth > 0.0;
    if (present ? share < FEWEST && skyAbove : !keep) {
        color0 = texelFetch(BehindColor0, pixel, 0);
        #if COLORS > 1
            color1 = texelFetch(BehindColor1, pixel, 0);
        #endif
        #if COLORS > 2
            color2 = texelFetch(BehindColor2, pixel, 0);
        #endif
        #if COLORS > 3
            color3 = texelFetch(BehindColor3, pixel, 0);
        #endif
        gl_FragDepth = 0.0;
        return;
    }

    vec3 average = history.rgb / share;
    // Against the sky, an outline becomes partly see-through. Elsewhere, closer terrain fills
    // the gap later.
    color0 = vec4(skyAbove ? mix(texelFetch(BehindColor0, pixel, 0).rgb, average, share) : average, color.a);
    #if COLORS > 1
        color1 = keep ? texelFetch(SavedColor1, oldPixel, 0) : texelFetch(FreshColor1, pixel, 0);
    #endif
    #if COLORS > 2
        color2 = keep ? texelFetch(SavedColor2, oldPixel, 0) : texelFetch(FreshColor2, pixel, 0);
    #endif
    #if COLORS > 3
        color3 = keep ? texelFetch(SavedColor3, oldPixel, 0) : texelFetch(FreshColor3, pixel, 0);
    #endif
    if (keep) {
        vec4 moved = ToNow * vec4((vec2(oldPixel) + 0.5) / textures * 2.0 - 1.0, savedDepth, 1.0);
        depth = moved.z / moved.w;
    }
    gl_FragDepth = depth;
}
