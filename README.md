# Horizon Cache

A small Fabric mod for Minecraft 26.4 with Iris 1.12.4, Sodium 0.9.4 and Distant Horizons
3.5. With a shader pack, Iris draws all terrain of Distant Horizons in every frame. This mod
draws the distant part only in some frames, and reuses its image in the others.

**Experimental.** It has not been run in the game, and no frame rates have been measured.
See "What was tested".

## What happens in a frame

- **Closer than 256 blocks:** drawn normally.
- **Further away:** drawn once and saved, with depth and everything the shader pack wrote. In
  the next four frames, a full-screen pass moves the saved image to where it belongs now. It
  uses the depth of every pixel, so walking and turning are both corrected.
- **What the image does not have:** sections that come into view at the edge of the screen, and
  sections that Distant Horizons has loaded or changed, are drawn normally on top.
- **Water** is always drawn.

Distant terrain is drawn again after 5 frames, or earlier if

- moving has shifted something by more than 3 pixels,
- more than 35 % of the distant terrain is not in the image,
- the field of view, the window or the shader pack has changed.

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
| `frames` | `5` | Draw again after this many frames, 1 to 15, odd numbers |
| `pixels` | `3` | Draw again after this much movement on the screen, 1 to 10 |
| `measure` | `false` | Writes GPU times to the log every 10 seconds, also with `enabled=false` |
| `show` | `false` | Colours everything that is reused |

## Limits

- The frame that draws distant terrain costs a little more than one without the mod. If
  the difference between frames is visible as stutter, lower `frames`.
- What a hill hid in the saved image is filled with what is behind it, for a few frames.
- Light and weather on distant terrain are up to `frames` frames old.
- Anti-aliasing of distant terrain gets its different samples only when it is drawn again.
- It depends on internal parts of Iris and may need an update when Iris changes. If something
  fails, the mod says so in the log and switches itself off.

## What was tested

`build.sh` runs the tests of the schedule, the matrices and the settings.

`scene/scene.sh` runs the mod with the real graphics code of Minecraft 26.4.1 (Vulkan, with
validation layers), on a software driver, without a window. Iris and Distant Horizons are
replaced by small stand-ins and the terrain is made up. It compares each reused frame with
one that draws everything.

## Build

`sh build.sh PATH_TO_joml-1.10.8.jar` needs only a JDK. The folders `stubs` and `stubs-mods`
have the few signatures that the compiler needs. They are not part of the mod.

## Licence

MIT. Not affiliated with Iris, Sodium, Distant Horizons, Mojang or any shader author.
