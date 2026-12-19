#version 330 core

in vec3 vWorldPos;
in vec3 vNormal;
in vec2 vUv;
in vec4 vColor;
in vec4 vLightSpacePos;

uniform sampler2D uTexture;
uniform sampler2D uShadowMap;
uniform vec3 uAmbient;
uniform vec3 uLightDir;
uniform vec3 uLightColor;
uniform vec3 uFogColor;
uniform vec3 uCameraPos;
uniform float uFogStart;
uniform float uFogEnd;
uniform float uShadowStrength;
uniform float uShadowTexel;
uniform float uAlpha;
uniform int uReceiveShadow;

out vec4 fragColor;

float shadowFactor() {
	vec3 proj = vLightSpacePos.xyz / vLightSpacePos.w;
	proj = proj * 0.5 + 0.5;
	if (proj.x < 0.0 || proj.x > 1.0 || proj.y < 0.0 || proj.y > 1.0 || proj.z > 1.0) {
		return 1.0;
	}
	vec3 n = normalize(vNormal);
	float ndl = clamp(dot(n, uLightDir), 0.0, 1.0);
	float bias = max(0.0022 * (1.0 - ndl), 0.0007);
	float lit = 0.0;
	for (int x = -1; x <= 1; x++) {
		for (int y = -1; y <= 1; y++) {
			float depth = texture(uShadowMap, proj.xy + vec2(float(x), float(y)) * uShadowTexel).r;
			lit += (proj.z - bias > depth) ? 0.0 : 1.0;
		}
	}
	return lit / 9.0;
}

void main() {
	vec4 tex = texture(uTexture, vUv);
	vec3 base = tex.rgb * vColor.rgb;
	float alpha = tex.a * vColor.a * uAlpha;
	if (alpha < 0.05) {
		discard;
	}
	vec3 n = normalize(vNormal);
	float ndl = max(dot(n, uLightDir), 0.0);
	float shadow = 1.0;
	if (uReceiveShadow == 1) {
		shadow = mix(1.0, shadowFactor(), uShadowStrength);
	}
	// Hemisphere fill: faces pointing up catch a bit more sky, faces pointing down a bit less.
	float hemi = 0.5 + 0.5 * n.y;
	vec3 light = uAmbient * (0.82 + 0.18 * hemi) + uLightColor * (ndl * shadow);
	vec3 lit = base * light;
	// Cheap specular glint on sun-facing surfaces.
	vec3 viewDir = normalize(uCameraPos - vWorldPos);
	vec3 halfDir = normalize(viewDir + uLightDir);
	float spec = pow(max(dot(n, halfDir), 0.0), 28.0) * 0.10 * shadow;
	lit += uLightColor * spec;

	float dist = length(vWorldPos - uCameraPos);
	float fog = clamp((dist - uFogStart) / max(1.0, uFogEnd - uFogStart), 0.0, 1.0);
	fog = fog * fog * (3.0 - 2.0 * fog);
	lit = mix(lit, uFogColor, fog * 0.9);
	fragColor = vec4(lit, alpha);
}
