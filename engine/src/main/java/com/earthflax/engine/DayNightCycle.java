package com.earthflax.engine;

import org.joml.Vector3f;

/**
 * Turns the world's hour of day (0..24) into sky, fog and directional light
 * values. Pure math with no OpenGL calls so it can be unit tested.
 */
public final class DayNightCycle {

	/** All values needed by the sky, lit and shadow passes for one instant. */
	public record Lighting(Vector3f towardLight, Vector3f lightColor, Vector3f ambient, Vector3f zenith,
		Vector3f horizon, Vector3f fogColor, float shadowStrength, boolean night) {
	}

	private DayNightCycle() {
	}

	public static Lighting compute(float hours) {
		float h = ((hours % 24f) + 24f) % 24f;
		// theta: 0 at 06:00 (sunrise), pi/2 at noon, pi at 18:00 (sunset), 3pi/2 at midnight.
		double theta = (h - 6.0) / 12.0 * Math.PI;
		float elevation = (float) Math.sin(theta);
		float horizontal = (float) Math.cos(theta);

		float day = smoothstep(-0.10f, 0.28f, elevation);
		float dusk = (float) Math.exp(-Math.pow(elevation / 0.24, 2.0));

		Vector3f zenith = mix(new Vector3f(0.025f, 0.035f, 0.10f), new Vector3f(0.24f, 0.50f, 0.93f), day);
		Vector3f horizon = mix(new Vector3f(0.06f, 0.08f, 0.18f), new Vector3f(0.68f, 0.83f, 0.97f), day);
		// Sunrise/sunset warm band near the horizon.
		horizon.lerp(new Vector3f(0.98f, 0.56f, 0.30f), dusk * 0.72f);
		zenith.lerp(new Vector3f(0.35f, 0.30f, 0.55f), dusk * 0.25f);

		Vector3f sunColor = mix(new Vector3f(0.20f, 0.27f, 0.46f), new Vector3f(1.00f, 0.96f, 0.86f), day);
		sunColor.lerp(new Vector3f(1.00f, 0.62f, 0.34f), dusk * 0.55f * Math.max(day, 0.4f));
		float intensity = 0.34f + 0.72f * day;
		sunColor.mul(intensity);

		Vector3f ambient = mix(new Vector3f(0.15f, 0.18f, 0.30f), new Vector3f(0.46f, 0.50f, 0.56f), day);
		ambient.lerp(new Vector3f(0.42f, 0.34f, 0.36f), dusk * 0.25f);

		Vector3f towardLight;
		if (elevation >= -0.12f) {
			towardLight = new Vector3f(horizontal, Math.max(elevation, 0.22f), 0.42f).normalize();
		} else {
			// Moonlight from the opposite side, dim and cool.
			towardLight = new Vector3f(-horizontal, Math.max(-elevation, 0.22f), -0.42f).normalize();
		}
		float shadowStrength = 0.28f + 0.30f * day;
		boolean night = elevation < -0.06f;

		return new Lighting(towardLight, sunColor, ambient, zenith, horizon,
			new Vector3f(horizon).lerp(zenith, 0.12f), shadowStrength, night);
	}

	private static float smoothstep(float edge0, float edge1, float x) {
		float t = Math.max(0f, Math.min(1f, (x - edge0) / (edge1 - edge0)));
		return t * t * (3f - 2f * t);
	}

	private static Vector3f mix(Vector3f a, Vector3f b, float t) {
		return new Vector3f(
			a.x + (b.x - a.x) * t,
			a.y + (b.y - a.y) * t,
			a.z + (b.z - a.z) * t);
	}
}
