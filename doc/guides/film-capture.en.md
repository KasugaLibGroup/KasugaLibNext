# Film capture (website cinematics)

The film examples record a HUD-free view frame by frame from an independent camera.
The website features Dustlight and Gravity Reversal at 1080p and 30 fps.

| id | Title | Length | Showcase |
| --- | --- | --- | --- |
| `tidal` | Tidal | 24 s | Night harbour in the rain: dynamic world lights, rain volume, low dolly into a crane-up |
| `dustlight` | Dustlight | 20 s | Window light, depth-limited volumetric fog integration and drifting dust in a stone gallery |
| `spotlight` | Aperture | 10 s | Two moving spotlights, a rotating pattern and a ring of scattering medium in a stone hall |
| `gravity` | Gravity Reversal | 14 s | 21 Box3D rigid bodies tumble and collide between the floor and ceiling |
| `homecoming` | Homecoming | 26 s | Sunset viaduct: camera follows the moving carriage under a volumetric cloud deck |

## Running

```bash
scripts/run-headless-client.sh \
  -PlatticeFilm=dustlight,gravity \
  -PlatticeRendererMods=false \
  -PlatticeClientDirectory=/absolute/path/to/isolated/game \
  -PlatticeFilmShaderpack=shaderpacks/ComplementaryUnbound_r5.9.3.zip
```

`-PlatticeFilm` accepts `all` or a comma-separated list of ids. The client creates its own
single-player world with the `film-stage` name prefix, then enters each film's disposable
dimension in turn. Install compatible Iris and Sodium JARs in the isolated client's `mods/`
directory and place the shader pack in `shaderpacks/`. The website footage uses Iris 1.8.12,
Sodium 0.6.13, and Complementary Unbound r5.9.3.

Output:

```
<gameDirectory>/debug/films/tidal.mp4
<gameDirectory>/debug/films/dustlight.mp4
<gameDirectory>/debug/films/spotlight.mp4
<gameDirectory>/debug/films/gravity.mp4
<gameDirectory>/debug/films/homecoming.mp4
```

`ffmpeg` must be on the machine (`-PlatticeFilmFfmpeg=/path/to/ffmpeg` overrides it). Frames are
encoded as H.264 with `-crf 16 -preset slow`.

### Switches

| Gradle property | System property | Meaning |
| --- | --- | --- |
| `latticeFilm` | `lattice.film` | Film selection, `all` or comma-separated |
| `latticeFilmPreview` | `lattice.film.preview` | Sample the start, middle, and end into a `-preview.mp4` |
| `latticeFilmQuit` | `lattice.film.quit` | Exit the game after the last film, default `true` |
| `latticeFilmWorld` | `lattice.film.world` | Base name of the host world, default `film-stage` |
| `latticeFilmShaderpack` | `lattice.film.shaderpack` | Third-party shader pack for the camera (zip or directory) |
| `latticeFilmFfmpeg` | `lattice.film.ffmpeg` | ffmpeg executable |

A shader pack path may be absolute or relative to the game directory. Capture fails if the
specified path does not exist. Omit the property to use the vanilla camera pipeline.

## Structure

- `Film` — one film's contract: its dimension, block layout, runtime decoration and camera.
- `FilmShot` — the keyframed path, sampled by seconds; linear segments keep a dolly at constant speed.
- `FilmRecorder` — the ffmpeg pipe on the render thread; one frame in, no scaling.
- `FilmDirector` — stage lifecycle, frame clock, shader pack selection, failures and timeouts.

Decoration updates in `Film.Decorator.frame(seconds)`, so moving props (Homecoming's carriage)
and the camera share one clock and cannot drift apart.

## Limits

- The camera clock advances with each delivered frame while Minecraft ticks independently.
  Gravity Reversal also steps the simulation on the film clock.
- The extra camera produces a HUD-free view.
- Volumetric light, world lights and the rain volume are drawn by the library pipeline. With a
  third-party shader pack the final look depends on that pack's depth and tone-mapping
  conventions, so each target pack needs its own visual check.
