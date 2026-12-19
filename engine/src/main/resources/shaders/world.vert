#version 330 core

layout(location = 0) in vec3 aPos;
layout(location = 1) in vec3 aNormal;
layout(location = 2) in vec2 aUv;
layout(location = 3) in vec4 aColor;

uniform mat4 uViewProjection;
uniform mat4 uModel;
uniform mat4 uLightViewProjection;
uniform vec4 uTint;

out vec3 vWorldPos;
out vec3 vNormal;
out vec2 vUv;
out vec4 vColor;
out vec4 vLightSpacePos;

void main() {
	vec4 world = uModel * vec4(aPos, 1.0);
	vWorldPos = world.xyz;
	// Inverse-transpose keeps normals correct under non-uniform scaling (avatar limbs).
	mat3 normalMatrix = transpose(inverse(mat3(uModel)));
	vNormal = normalMatrix * aNormal;
	vUv = aUv;
	vColor = aColor * uTint;
	vLightSpacePos = uLightViewProjection * world;
	gl_Position = uViewProjection * world;
}
