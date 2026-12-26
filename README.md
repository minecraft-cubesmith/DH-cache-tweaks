# Horizon Cache

A small Fabric mod for Minecraft 26.4 with Iris 1.12.4, Sodium 0.9.4 and Distant Horizons
3.5. With a shader pack, Iris draws all terrain of Distant Horizons in every frame. This mod
draws the distant part only in some frames, and reuses its image in the others. What it does
draw needs fewer vertices, because faces that point away from you are not sent.

**Experimental.** Version 0.1.0 ran in the game. `steady` of 0.4.0 did too. What is new in 0.5.0 has not, and no frame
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

## No flicker between redraws

Shader packs move the whole image by a fraction of a pixel in every frame, in a pattern of 8
(`taaOffset`). Their anti-aliasing averages the results. From one place, this offset is the only
thing that differs between two images of the same terrain. An image that is kept for many frames
freezes one offset, so with each redraw distant faces changed between light and dark.

With `steady`, the offset is set to zero while the image is drawn, and set back afterwards. If you
stand still, every redraw gives the same image. This needs no extra pass and no extra memory
(0.3.0 averaged several images instead, which is gone). Distant terrain gets no anti-aliasing
in return, so its edges are a bit more jagged.

While you move, the pixels of each redraw still hit other places. With `keep`, a pixel of the new
image is replaced by the one that the last image has of the same place, if the new image has that
distance and that colour within two pixels. Changed terrain and changed light fail this check and
show up at once. Nothing is averaged. Outlines are always new, and one of 32 pixels is renewed in
each redraw, because copying moves pixels a little. This is one full-screen pass per redraw and
about 17 MB at 1600 x 900. It ends 32 redraws after you stop, and pauses while you zoom.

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
| `steady` | `true` | Draw the image without the offset for anti-aliasing |
| `keep` | `true` | While you move, keep pixels that are still right. Needs `steady` |
| `skip_hidden_faces` | `true` | Do not send faces that point away from you |
| `plants_blocks` | `0` | Distant plants up to this distance, 64 to 1024. 0 is no limit |
| `measure` | `false` | Writes GPU times to the log every 10 seconds, also with `enabled=false` |
| `show` | `false` | Colours everything that is reused |

## Limits

- The frame that draws distant terrain costs a little more than one without the mod. If
  the difference between frames is visible as stutter, lower `seconds`.
- What a hill hid in the saved image is filled with what is behind it, for a few frames.
- Light and weather on distant terrain are up to `seconds` old.
- With `steady`, distant terrain is not anti-aliased. Without it, it flickers with each redraw.
- `steady` needs a shader pack that has its offset in a uniform called `taaOffset`.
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
one that draws everything. "moving" compares redraws while the
camera moves, following each place on the terrain: the share of distant terrain that changes visibly.

| | 0.3.0 without `smooth` | `steady` | `steady` and `keep` |
|---|---|---|---|
| Still | 8.9 % | 0.06 % | 0.06 % |
| Walking | 9.5 % | 3.2 % | 0.9 % |
| Flying, 11 blocks per second | 10.0 % | 5.5 % | 1.5 % |
| Turning, 15 degrees per second | 13.5 % | 11.7 % | 1.9 % |
| Turning, 60 degrees per second | 15.2 % | 13.4 % | 1.3 % |
| Walking and turning | 13.2 % | 11.2 % | 1.3 % |

"sunset" switches the sun off in one frame while the camera moves. The first redraw afterwards had
no pixel left with the old light.

## Build

`sh build.sh PATH_TO_joml-1.10.8.jar` needs only a JDK. The folders `stubs` and `stubs-mods`
have the few signatures that the compiler needs. They are not part of the mod.

## Licence

MIT. Not affiliated with Iris, Sodium, Distant Horizons, Mojang or any shader author.
