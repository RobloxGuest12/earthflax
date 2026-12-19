package com.earthflax.engine;

import java.util.Arrays;

/**
 * Collects interleaved engine vertices and triangle indices, then builds an
 * immutable {@link Mesh}. Reused by the world, character and UI renderers.
 */
public final class MeshBuilder {

	private float[] vertices;
	private int vertexFloats;
	private int[] indices;
	private int indexCount;
	private int vertexCount;

	public MeshBuilder() {
		this(1024);
	}

	public MeshBuilder(int initialVertices) {
		this.vertices = new float[Math.max(4, initialVertices) * Gl.FLOATS_PER_VERTEX];
		this.indices = new int[Math.max(6, initialVertices * 2)];
	}

	/** Appends one vertex and returns its index. */
	public int vertex(float x, float y, float z, float nx, float ny, float nz, float u, float v,
		float r, float g, float b, float a) {
		if (vertexFloats + Gl.FLOATS_PER_VERTEX > vertices.length) {
			vertices = Arrays.copyOf(vertices, vertices.length * 2);
		}
		int index = vertexCount;
		int o = vertexFloats;
		vertices[o] = x;
		vertices[o + 1] = y;
		vertices[o + 2] = z;
		vertices[o + 3] = nx;
		vertices[o + 4] = ny;
		vertices[o + 5] = nz;
		vertices[o + 6] = u;
		vertices[o + 7] = v;
		vertices[o + 8] = r;
		vertices[o + 9] = g;
		vertices[o + 10] = b;
		vertices[o + 11] = a;
		vertexFloats += Gl.FLOATS_PER_VERTEX;
		vertexCount++;
		return index;
	}

	/** Appends one vertex with a packed 0xRRGGBB color (alpha 1). */
	public int vertex(float x, float y, float z, float nx, float ny, float nz, float u, float v, int rgb, float shade) {
		float r = Math.min(1f, ((rgb >> 16) & 0xFF) / 255f * shade);
		float g = Math.min(1f, ((rgb >> 8) & 0xFF) / 255f * shade);
		float b = Math.min(1f, (rgb & 0xFF) / 255f * shade);
		return vertex(x, y, z, nx, ny, nz, u, v, r, g, b, 1f);
	}

	private void index(int value) {
		if (indexCount == indices.length) {
			indices = Arrays.copyOf(indices, indices.length * 2);
		}
		indices[indexCount++] = value;
	}

	/** Emits two triangles for four vertices given in counter-clockwise order. */
	public void quad(int a, int b, int c, int d) {
		index(a);
		index(b);
		index(c);
		index(a);
		index(c);
		index(d);
	}

	public void triangle(int a, int b, int c) {
		index(a);
		index(b);
		index(c);
	}

	public boolean isEmpty() {
		return indexCount == 0;
	}

	public int vertexCount() {
		return vertexCount;
	}

	public int indexCount() {
		return indexCount;
	}

	/** Builds a mesh and resets the builder. */
	public Mesh build() {
		Mesh mesh = Mesh.triangles(Arrays.copyOf(vertices, vertexFloats), Arrays.copyOf(indices, indexCount));
		reset();
		return mesh;
	}

	/** Builds a line-list mesh (indices must reference vertices in pairs) and resets the builder. */
	public Mesh buildLines() {
		float[] copy = Arrays.copyOf(vertices, vertexFloats);
		Mesh mesh = Mesh.lines(copy);
		reset();
		return mesh;
	}

	public void reset() {
		vertexFloats = 0;
		indexCount = 0;
		vertexCount = 0;
	}
}
