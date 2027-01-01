# DH-cache-tweaks: Horizon Cache

A small Fabric mod that makes [Distant Horizons](https://modrinth.com/mod/distanthorizons) cheaper to draw while a
shader pack is active in [Iris](https://modrinth.com/mod/iris).

With a shader pack, Iris draws all distant terrain again in every frame, although it hardly changes. This mod

- **keeps the image of distant terrain and water**, moves it along with the camera, and draws it again only when the
  light, the terrain or the view has changed,
- **does not send what cannot be seen:** faces that point away from you, and distant terrain that chunks cover.

It works with shader packs in general. Distant water and hiding covered terrain need a pack made by
[vanilla-plus-shader-performance-patch](https://github.com/minecraft-cubesmith/vanilla-plus-shader-performance-patch).
[iris-performance-tweaks](https://github.com/minecraft-cubesmith/iris-performance-tweaks) does something similar for
shadows, and both work together. The mod is experimental and depends on internal parts of Iris.

## Installation

1. Install [Fabric Loader](https://fabricmc.net/use/installer/), Iris,
   [Sodium](https://modrinth.com/mod/sodium) and Distant Horizons.
2. Find your versions in the table below, and download the JAR file of that release.
3. Put it into the `mods` folder of your Minecraft folder.
4. The settings are in the game under **Video Settings → Horizon Cache**.

## Which release to use

<!-- compatibility:begin (written by compat/run.py) -->
| Minecraft | Distant Horizons | Release to use | Checked with |
|---|---|---|---|
| **26.4.X** | **3.5.0** | [1.1.1](https://github.com/minecraft-cubesmith/DH-cache-tweaks/releases/tag/1.1.1) | Iris 1.12.5, Sodium 0.9.4, Fabric Loader 0.20.1 |

Last automatic check: 2027-01-01.
<!-- compatibility:end -->

`26.4.X` stands for every release that begins with 26.4 and exists at the time of the check. The check
starts the real Fabric Loader with the listed mods, applies all mixins, and looks up everything the mod uses. It does not
draw anything, so it cannot find wrong images. Minecraft 26.4.1 was also played with Iris 1.12.5, Distant Horizons 3.5.0
and Vulkan on an NVIDIA card.

On the first day of each month, [a workflow](../../actions/workflows/compatibility.yml) looks for new versions of
Minecraft and Distant Horizons. If the latest release passes with them, the workflow adds them to this table. If it does not,
the workflow fails, and a new release is needed. For that there is a
[prompt for a language model](prompt%20for%20compatibility%20update.md).

## Version numbers

A version has the form `A.B.C`, for example 1.1.1.

| Number | Increases when |
|---|---|
| **A** | the mod does something new or different |
| **B** | the code had to be adapted to a change in Iris, Distant Horizons or Vanilla Plus |
| **C** | it was only built again for new versions of them, without changes to the code, or a bug was fixed |

Numbers to the right of an increased one start again at 0. Versions 0.x are the development history from before the
first release.

## Use of AI

An AI assistant (a large language model) was used to develop this project.

- **Used for:** writing most of the code, tests, tools and documentation, studying the source code of the projects it
  works with, and analysing logs and measurements.
- **Not used for:** deciding what to optimise and how much image quality to give up for it, playing and judging the
  result in Minecraft, choosing the default settings, and deciding what to publish. A person did that.
- **Not included:** the mod contains no AI, no generated images or textures, and sends no data anywhere.

## What happens in a frame

- **Closer than 256 blocks:** drawn normally.
- **Further away:** drawn once into textures of the mod, with depth and everything the shader pack
  writes. After that, a full-screen pass moves this image to where it belongs in each frame. It
  uses the depth of every pixel, so walking and turning are both corrected.
- **What the image does not have:** sections that come into view at the edge of the screen, and
  sections that Distant Horizons has loaded or changed, are drawn normally on top.
- **Water** beyond the same distance is saved too, see "Distant water". Closer water is always drawn.

With `only_if_needed`, distant terrain is drawn again only if

- the light has changed: the sun by half a degree (every 1.7 seconds), the rain, the sky, the
  moon, night vision and similar values that Iris and the shader pack calculate anyway,
- Distant Horizons has replaced terrain that is in the image,
- moving has shifted something by more than 10 pixels, or the field of view has changed by 1 %,
- more than 35 % of the distant terrain is not in the image, or 10 % after you stop turning,
- the image is 10 seconds old, because shader packs may calculate their light with a delay,
- the window or the shader pack has changed.

Without it, or if a pack does not have `sunAngle`, it is drawn again after `seconds`.

`refresh_seconds` sets a fixed rate instead, from 20 times per second to once in 30 seconds. An image is still used
for at least three frames, so 20 per second needs 60 frames per second. Moving, a zoom, missing terrain and sudden
changes of the light, like leaving the water, draw it again earlier. Terrain that Distant Horizons has replaced waits
for one second at most. A slow rate makes the light of the distance change in larger steps.

The mod Shadow Pause saves the shadows of the terrain in a similar way, and the sun makes both draw again.
With `take_turns`, distant terrain waits for the next frame if the shadows have just been drawn. It never
waits twice in a row. A movement may then shift something by 15 pixels instead of 10. Missing
terrain, a zoom and a first image do not wait. The average stays the same; the slowest frames get shorter.

## Distant water

With `water`, distant water gets an image of its own. It is drawn right after the image of the terrain, with the
same camera, and it is reused for as long. A second full-screen pass puts it on top of the terrain:

- Water that was drawn normally in this frame wins, because water that is mixed twice is too dark. The image
  begins 64 blocks earlier than needed, so there is no gap between the two.
- Chunks hide it, with the depth of this frame. While the image is drawn, the shader pack sees no chunks.
  Otherwise water behind a tree would be missing once you move.
- Hills hide it as well. A tolerance of a few percent keeps shallow water in front of its ground.

If the water of a shader pack has waves, they move in steps in the distance. This only works with a pack made by
vanilla-plus-dh-patcher, because others may mix water with the image behind it. It needs `enabled` too.

## No flicker between redraws

A distant tree is smaller than a few pixels. Whether a pixel hits its light or its dark side depends
on the exact place of the pixel. Shader packs move all pixels in every frame, in a pattern of 8
(`taaOffset`), and average the results. An image that is kept freezes one of these places, so
each redraw used to change distant faces between light and dark. Moving the camera did the same.

With `steady`, the offset is zero while the image is drawn. If the light or the terrain has changed,
the image is also drawn from the place and in the direction of the last one, even if you have moved
since. The same pixels hit the same faces, and only what has really changed gets another colour. This
needs no extra pass. What the image does not reach is drawn on top as always.

A movement of more than 10 pixels, a zoom, or a longer turn needs an image from the new place, and
the pixels hit other faces once. Distant terrain gets no anti-aliasing from its offset, so
its edges are a bit more jagged.

Two earlier ways are gone: 0.3.0 averaged several images, and `keep` of 0.5.0 mixed old and new
pixels, which looked dotted with a zoom.

## Fewer vertices

The graphics card throws away faces that point away from the camera, but only after it has
calculated their vertices. Distant Horizons writes the faces of a section sorted by direction.
The mod remembers where each direction starts and how far its faces reach. A direction that
cannot be seen from the camera is not sent: usually all undersides, and one or two of the
four sides. The image stays the same. This also works for close LODs and with
`enabled=false`.

Distant Horizons also has terrain where there are chunks. A pack made by vanilla-plus-dh-patcher
throws it away pixel by pixel: up to the render distance minus its option `VPDH_OVERLAP`, and up to the
render distance in height. With `skip_covered`, a buffer is not sent if the box around all of its vertices
is inside of that space, with a margin of 2 blocks. Up to 0.8.0, one plant that began a block before the corner of
its section was enough to always send that buffer. This also works for water. Other shader packs have
other rules, so nothing is left out with them.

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
| `refresh_seconds` | `auto` | How often terrain and water are drawn again. `auto` uses the next two settings. 0.05 to 30 is a fixed rate |
| `only_if_needed` | `true` | Draw again only if something has changed |
| `seconds` | `0.25` | Shortest time between two redraws without a movement, 0.05 to 1. 0 is every frame. `frames` of 0.1.0 is converted |
| `pixels` | `10` | Draw again after this much movement on the screen, 1 to 24. 3, the default up to 0.5.0, becomes 10 |
| `steady` | `true` | Always draw the image with the same pixels, see above |
| `take_turns` | `true` | Wait one frame if Shadow Pause has just drawn the shadows again |
| `water` | `true` | Save the image of distant water too |
| `skip_hidden_faces` | `true` | Do not send faces that point away from you |
| `skip_covered` | `true` | Do not send terrain and water where the shader pack shows only chunks |
| `plants_blocks` | `0` | Distant plants up to this distance, 64 to 1024. 0 is no limit |
| `measure` | `false` | Writes GPU times to the log every 10 seconds, also with `enabled=false` |
| `show` | `false` | Colours everything that is reused |

Every 30 seconds, one line in the log says how many vertices were left out because chunks cover them, and how much
water was sent.

## Limits

- The frame that draws distant terrain costs a little more than one without the mod.
- What a hill hid in the saved image is filled with what is behind it until the next redraw.
- Light on distant terrain can be 1.7 seconds old, and 10 if a pack changes it without any
  of the values above.
- With `steady`, distant terrain is not anti-aliased. Without it, it flickers with each redraw.
- `steady` needs a shader pack that has its offset in a uniform called `taaOffset`.
- It depends on internal parts of Iris and may need an update when Iris changes. If something
  fails, the mod says so in the log and switches itself off.

## What was tested outside of the game

The fixed refresh rates of 0.10.0 are tested with one simulated minute each, and ran in the scene below: with 0.2 s
there were 5 redraws in one second, with `auto` one.

The water ran in the scene that is described below, with trees, hills and chunks in front of it. Every frame was
compared with one that draws all water:

| | Pixels where water is missing or too much | Difference of the colour, of 255 | Vertices sent |
|---|---|---|---|
| Still | 0.03 % | 1.0 | 23 % |
| Walking | 0.06 % | 1.4 | 25 % |
| Flying, 11 blocks per second | 0.07 % | 1.4 | 27 % |
| Walking and turning, 30 degrees per second | 0.05 % | 0.4 | 43 % |
| Two normal frames, for comparison | 0.06 % | 1.9 | 100 % |

No pixel had water twice. The four mixins of 0.9.0 were applied to the classes of Iris 1.12.4.

`build.sh` runs the tests of the schedule, the matrices, the settings and the hidden faces.
The last one writes random sections in the vertex format of Distant Horizons and checks from
24 000 positions that no visible face is missing.

`take_turns` ran in this scene with a stand-in for Shadow Pause: a redraw that met new shadows came one frame
later, all others stayed. The mixins of
earlier versions were applied with Mixin 0.8.7 and MixinExtras 0.5.0 to the drawing and
upload code of Iris 1.12.4, with stand-ins for the rest of Iris. The right index ranges
arrived at the render pass.

The same test places random sections around the camera and checks with the rule of the shader pack that
`skip_covered` never leaves out something that can be seen. It finds 96 % of what could be left out.

`scene/scene.sh` runs the mod with the real graphics code of Minecraft 26.4.1 (Vulkan, with
validation layers), on a software driver, without a window. Iris and Distant Horizons are
replaced by small stand-ins and the terrain is made up. It compares each reused frame with
one that draws everything. "moving" runs three seconds with 60 frames each and follows every place on
the terrain. A redraw that changes nothing visible is not a flicker.

| | Redraws per second | Distant terrain that each one changes visibly |
|---|---|---|
| Still | 0.6 | 0.02 % |
| Still, zoom x 4 | 0.6 | 0.00 % |
| Walking | 1 | 12.6 % |
| Flying, 11 blocks per second | 3 | 12.7 % |
| Turning, 15 degrees per second | 1 | 11.7 % |
| Turning, 60 degrees per second | 2 | 16.6 % |

0.5.0 had 9 or more in all of these cases. Without the mod, two frames in a row differ in 13 to 16 % of the
distant terrain, because of the offset for anti-aliasing.

With 10 pixels of movement, the reused images differ from complete frames by 0.7 of 255 while walking. With
3 pixels it is 0.6, and two normal frames differ by 1.3.

"sunset" switches the sun off in one frame while the camera moves. The first redraw afterwards had
the new light everywhere. "new terrain" replaces a section and refills another one, and each caused one redraw.

## Build

`sh build.sh PATH_TO_joml-1.10.8.jar` needs only a JDK 21 or newer and
[JOML](https://repo1.maven.org/maven2/org/joml/joml/1.10.8/). It runs the tests and writes the mod to `build`. The folders
`stubs` and `stubs-mods` have the few signatures that the compiler needs. They are not part of the mod.

To check new versions yourself, with a JDK 25:

```sh
python3 compat/run.py check --release 1.1.1 --artifact build/horizon-cache-1.1.1.jar
```

## Licence

[MIT](LICENSE). Not affiliated with Iris, Sodium, Distant Horizons, Mojang or any shader author.
