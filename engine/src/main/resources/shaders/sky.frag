#version 330 core

in vec2 vNdc;

uniform mat4 uInverseViewProjection;
uniform vec3 uCameraPos;
uniform vec3 uZenith;
uniform vec3 uHorizon;
uniform vec3 uLightDir;
uniform vec3 uLightColor;
uniform int uIsNight;

out vec4 fragColor;

void main() {
	vec4 farPoint = uInverseViewProjection * vec4(vNdc, 1.0, 1.0);
	vec3 dir = normalize(farPoint.xyz / farPoint.w - uCameraPos);

	vec3 col;
	if (dir.y >= 0.0) {
		float t = pow(clamp(dir.y, 0.0, 1.0), 0.55);
		col = mix(uHorizon, uZenith, t);
	} else {
		col = mix(uHorizon, uHorizon * 0.45, clamp(-dir.y * 2.5, 0.0, 1.0));
	}

	// Glow and disk around the sun by day, the moon by night.
	float towardLight = clamp(dot(dir, normalize(uLightDir)), 0.0, 1.0);
	col += uLightColor * pow(towardLight, 20.0) * (uIsNight == 1 ? 0.10 : 0.22);
	float disk = smoothstep(0.9990, 0.9995, towardLight);
	col = mix(col, uLightColor * 1.15 + vec3(0.08), disk);

	if (uIsNight == 1 && dir.y > 0.0) {
		vec3 cell = floor(dir * 170.0);
		float star = fract(sin(dot(cell, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
		if (star > 0.9965) {
			float brightness = clamp((star - 0.9965) * 400.0, 0.0, 1.0);
			col += vec3(0.78, 0.84, 1.0) * brightness * clamp(dir.y * 3.0, 0.0, 1.0);
		}
	}

	fragColor = vec4(col, 1.0);
}
