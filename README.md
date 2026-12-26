# Horizon Cache

A small Fabric mod for Minecraft 26.4 with Iris 1.12.4, Sodium 0.9.4 and Distant Horizons
3.5. With a shader pack, Iris draws all terrain of Distant Horizons in every frame. This mod
draws the distant part only in some frames, and reuses its image in the others. What it does
draw needs fewer vertices, because faces that point away from you are not sent.

**Experimental.** Version 0.1.0 ran in the game. What is new in 0.3.0 has not, and no frame
rates have been measured. See "What was tested".

## What happens in a frame

- **Closer than 256 blocks:** drawn normally.
- **Further away:** drawn once and saved, with depth and everything the shader pack wrote. In
  the next frames, for 0.1 seconds, a full-screen pass moves the saved image to where it belongs now. It
  uses the depth of every pixel, so walking and turning are both corrected.
- **What the image does not have:** sections that come into view at the edge of the screen, and
  sections that Distant Horizons has loaded or changed, are drawn normally on top.
- **Water** is always drawn.

Distant terrain is drawn again after 0.1 seconds, or earlier if

- moving has shifted something by more than 3 pixels,
- more than 35 % of the distant terrain is not in the image,
- the field of view, the window or the shader pack has changed.

The number of frames per image is always odd and at least three. The anti-aliasing of shader
packs repeats after 8 frames, and an even number would show only some of its positions.

## No change with each redraw

Far away, many faces are smaller than a pixel. One image shows a single face per pixel: the
sunny or the dark side of a tree. The next one has another offset of the anti-aliasing and
hits another face. Normally the anti-aliasing averages that over many frames, but it cannot
do so with an image that is kept for longer. Up to 0.2.0, distant forests therefore changed
their colours with every redraw.

With `smooth`, every new image counts a sixteenth, and what is shown is the average. The old
average is moved to where it belongs now, and limited to the colours that the new image has
around each pixel, so that changed terrain leaves no traces. The outline against the sky is
averaged as well. This happens only in frames that draw the terrain again. It needs about
100 MB more video memory at 1600 x 900.

## Fewer vertices

The graphics card throws away faces that point away from the camera, but only after it has
calculated their vertices. Distant Horizons writes the faces of a section sorted by direction.
The mod remembers where each direction starts and how far its faces reach. A direction that
cannot be seen from the camera is not sent: usually all undersides, and one or two of the
four sides. The image stays the same. This also works for close LODs and with
`enabled=false`.

`plants_blocks` can leave out distant grass and flowers as well. That does change the image.

A shader pack cannot do either of these. Iris sends all vertices, and the shader only runs
once the graphics card has them.

The shader pack needs no changes. If it moves the image for anti-aliasing (`taaOffset`) or
draws into a corner for upscaling (`vpdhRenderShare` of vanilla-plus-dh-patcher), that is
taken into account.

## Settings

Video settings, "Horizon Cache". Stored in `config/horizon-cache.properties`; changes of that
file apply within a second.

| Setting | Default | Meaning |
|---|---|---|
| `enabled` | `true` | Off means that Iris works as usual |
| `start_blocks` | `256` | Terrain beyond this is reused, 128 to 1024. Never less than the render distance |
| `seconds` | `0.10` | Draw again after this time, 0.05 to 1. 0 is every frame. `frames` of 0.1.0 is converted |
| `pixels` | `3` | Draw again after this much movement on the screen, 1 to 10 |
| `smooth` | `true` | Show the average of the last images instead of the last one |
| `skip_hidden_faces` | `true` | Do not send faces that point away from you |
| `plants_blocks` | `0` | Distant plants up to this distance, 64 to 1024. 0 is no limit |
| `measure` | `false` | Writes GPU times to the log every 10 seconds, also with `enabled=false` |
| `show` | `false` | Colours everything that is reused |

## Limits

- The frame that draws distant terrain costs a little more than one without the mod. If
  the difference between frames is visible as stutter, lower `seconds`.
- What a hill hid in the saved image is filled with what is behind it, for a few frames.
- After loading a world, distant forests need some redraws until their colours are steady.
- `smooth` mixes outlines with the sky that is already in the first texture of the pack. A
  pack that calculates light later may get thin dark outlines.
- Light and weather on distant terrain are up to `seconds` old.
- Anti-aliasing of distant terrain gets its different samples only when it is drawn again.
- It depends on internal parts of Iris and may need an update when Iris changes. If something
  fails, the mod says so in the log and switches itself off.

## What was tested

`build.sh` runs the tests of the schedule, the matrices, the settings and the hidden faces.
The last one writes random sections in the vertex format of Distant Horizons and checks from
24 000 positions that no visible face is missing.

The three mixins were applied with Mixin 0.8.7 and MixinExtras 0.5.0 to the drawing and
upload code of Iris 1.12.4, with stand-ins for the rest of Iris. The right index ranges
arrived at the render pass.

`scene/scene.sh` runs the mod with the real graphics code of Minecraft 26.4.1 (Vulkan, with
validation layers), on a software driver, without a window. Iris and Distant Horizons are
replaced by small stand-ins and the terrain is made up. It compares each reused frame with
one that draws everything. "stability" compares consecutive redraws: 8.2 % of the reused
terrain changed visibly without `smooth` and 0.12 % with it. Without the mod it is 0.10 %
per frame. While walking: 8.6, 0.23 and 0.28 %.

## Build

`sh build.sh PATH_TO_joml-1.10.8.jar` needs only a JDK. The folders `stubs` and `stubs-mods`
have the few signatures that the compiler needs. They are not part of the mod.

## Licence

MIT. Not affiliated with Iris, Sodium, Distant Horizons, Mojang or any shader author.
