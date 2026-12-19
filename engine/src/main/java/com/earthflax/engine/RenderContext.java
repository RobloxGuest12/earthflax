package com.earthflax.engine;

/** Per-frame lighting, camera and shadow state shared by the world and character renderers. */
public record RenderContext(Camera camera, DayNightCycle.Lighting lighting, ShadowMap shadow,
	boolean shadowsEnabled, float fogStart, float fogEnd) {
}
