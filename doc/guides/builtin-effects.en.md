# Built-in Effects and Spatial Audio

Modelling and Render Core provide reusable post-processing, water simulation, and spatial audio. They integrate with scenes through the managed rendering pipeline. Java configuration and lifecycle contracts live in [Javadoc](https://lib.kycraft.cn/en/docs/reference/README).

## Black-hole lensing

The black-hole effect feeds scene color and depth into a post-processing pass, distorts the background through gravitational lensing, and can add an accretion disk and halo. Attach the effect to the active world or scene and release its handle when the host closes.

## Shallow-water simulation and optics

A shallow-water grid can advance surface height and velocity on the CPU, then pass the result to client effects for waves and refraction. Grid size, resolution, and update frequency affect performance; start with a small area and a lower update rate while tuning.

## Scene tracks and spatial audio

Scene tracks manage synchronized audio clips. Spatial audio derives playback from the source and listener positions in a scene. Close audio objects with their scene to avoid retaining resources after a world change.

## Debugging and integration

The client command /lattice_effects can inspect registered effects and open the parameter debugging view. Custom effects should use the managed render pipeline and follow the host frame lifecycle. Keep shader source in separate resource files.

See [Shader DSL](shader-dsl.md), [world-space lights](world-lights.md), and [offscreen output](offline-rendering.md) for related workflows. Javadoc is the source of truth for effect classes, resource handles, and adjustable parameters.
