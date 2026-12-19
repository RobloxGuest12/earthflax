#version 330 core

in vec2 vUv;
in vec4 vColor;

uniform sampler2D uTexture;

out vec4 fragColor;

void main() {
	vec4 tex = texture(uTexture, vUv);
	fragColor = vec4(tex.rgb * vColor.rgb, tex.a * vColor.a);
}
