#version 330
#extension GL_ARB_separate_shader_objects : require

// Runs after distant terrain was drawn again. Where the last image already shows the same
// surface, its pixel stays. COLORS is the number of textures that the shader pack fills.
//
// Many faces are about as large as a pixel. While the camera moves, each new image hits other
// ones, so the terrain would change between light and dark with every redraw. What was hit first
// is as right as what is hit now.

uniform sampler2D SavedDepth;
uniform sampler2D FreshDepth;
uniform sampler2D FreshColor0;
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

// How far around a pixel the new image is searched.
const int REACH = 2;

layout(std140) uniform Keep {
    mat4 ToSaved;   // from a place in the textures of now to the last image
    mat4 ToNow;     // the other way round
    vec4 Area;      // used part of the textures in pixels, which pixels are renewed, one of how many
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

void main() {
    vec2 textures = vec2(textureSize(SavedDepth, 0));
    ivec2 pixel = ivec2(gl_FragCoord.xy);
    ivec2 last = ivec2(Area.xy) - 1;
    if (any(greaterThan(pixel, last))) discard;

    // The outline always comes from the new image.
    float depth = texelFetch(FreshDepth, pixel, 0).x;
    if (depth <= 0.0) discard;

    // Copying a pixel again and again moves it a little, so all of them are renewed in turn.
    float turn = fract(52.9829189 * fract(dot(vec2(pixel), vec2(0.06711056, 0.00583715))));
    if (int(turn * Area.w) == int(Area.z)) discard;

    vec4 old = ToSaved * vec4(gl_FragCoord.xy / textures * 2.0 - 1.0, depth, 1.0);
    vec2 place = (old.xy / old.w * 0.5 + 0.5) * textures;
    if (old.w <= 0.0 || any(lessThan(place, vec2(0.0))) || any(greaterThanEqual(place, Area.xy))) discard;
    float there = texelFetch(SavedDepth, ivec2(place), 0).x;
    if (there <= 0.0) discard;
    vec4 moved = ToNow * vec4((floor(place) + 0.5) / textures * 2.0 - 1.0, there, 1.0);
    float kept = moved.z / moved.w;

    // The last image is only right if the new one has such a distance and such a colour close by.
    // This finds terrain and light that have changed.
    vec3 value = texelFetch(SavedColor0, ivec2(place), 0).rgb;
    vec3 darkest = vec3(1e30), brightest = vec3(0.0);
    float nearest = 0.0, farthest = 1.0;
    for (int y = -REACH; y <= REACH; y++) {
        for (int x = -REACH; x <= REACH; x++) {
            ivec2 other = clamp(pixel + ivec2(x, y), ivec2(0), last);
            float distance = texelFetch(FreshDepth, other, 0).x;
            if (distance <= 0.0) continue;
            vec3 color = texelFetch(FreshColor0, other, 0).rgb;
            darkest = min(darkest, color);
            brightest = max(brightest, color);
            nearest = max(nearest, distance);
            farthest = min(farthest, distance);
        }
    }
    if (kept > nearest * 1.02 || kept < farthest * 0.98) discard;
    if (any(lessThan(value, darkest * 0.97 - 0.002)) || any(greaterThan(value, brightest * 1.03 + 0.002))) discard;

    color0 = texelFetch(SavedColor0, ivec2(place), 0);
    #if COLORS > 1
        color1 = texelFetch(SavedColor1, ivec2(place), 0);
    #endif
    #if COLORS > 2
        color2 = texelFetch(SavedColor2, ivec2(place), 0);
    #endif
    #if COLORS > 3
        color3 = texelFetch(SavedColor3, ivec2(place), 0);
    #endif
    gl_FragDepth = kept;
}
