package com.earthflax.engine;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;

/** An OpenGL vertex array built from interleaved engine vertices (see {@link Gl#VERTEX_BYTES}). */
public final class Mesh implements AutoCloseable {

	private final int vao;
	private final int vbo;
	private final int ebo;
	private final int indexCount;
	private final int vertexCount;
	private final boolean lines;
	private boolean closed;

	private Mesh(float[] vertices, int[] indices, boolean lines) {
		if (vertices.length % Gl.FLOATS_PER_VERTEX != 0) {
			throw new IllegalArgumentException("vertex data must be a multiple of " + Gl.FLOATS_PER_VERTEX + " floats");
		}
		this.vertexCount = vertices.length / Gl.FLOATS_PER_VERTEX;
		this.lines = lines;
		this.vao = GL30.glGenVertexArrays();
		GL30.glBindVertexArray(vao);

		this.vbo = GL15.glGenBuffers();
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, vbo);
		GL15.glBufferData(GL15.GL_ARRAY_BUFFER, vertices, GL15.GL_STATIC_DRAW);

		int stride = Gl.VERTEX_BYTES;
		GL20.glEnableVertexAttribArray(0);
		GL20.glVertexAttribPointer(0, 3, GL11.GL_FLOAT, false, stride, 0L);
		GL20.glEnableVertexAttribArray(1);
		GL20.glVertexAttribPointer(1, 3, GL11.GL_FLOAT, false, stride, 12L);
		GL20.glEnableVertexAttribArray(2);
		GL20.glVertexAttribPointer(2, 2, GL11.GL_FLOAT, false, stride, 24L);
		GL20.glEnableVertexAttribArray(3);
		GL20.glVertexAttribPointer(3, 4, GL11.GL_FLOAT, false, stride, 32L);

		if (indices != null && indices.length > 0) {
			this.ebo = GL15.glGenBuffers();
			GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, ebo);
			GL15.glBufferData(GL15.GL_ELEMENT_ARRAY_BUFFER, indices, GL15.GL_STATIC_DRAW);
			this.indexCount = indices.length;
		} else {
			this.ebo = 0;
			this.indexCount = lines ? vertexCount : vertexCount;
		}
		GL30.glBindVertexArray(0);
		GL15.glBindBuffer(GL15.GL_ARRAY_BUFFER, 0);
		GL15.glBindBuffer(GL15.GL_ELEMENT_ARRAY_BUFFER, 0);
	}

	public static Mesh triangles(float[] vertices, int[] indices) {
		return new Mesh(vertices, indices, false);
	}

	/** Builds a non-indexed triangle list. */
	public static Mesh triangles(float[] vertices) {
		return new Mesh(vertices, null, false);
	}

	/** Builds a line list from pairs of vertices (each vertex is {@link Gl#FLOATS_PER_VERTEX} floats). */
	public static Mesh lines(float[] vertices) {
		return new Mesh(vertices, null, true);
	}

	public void draw() {
		if (closed || vertexCount == 0) {
			return;
		}
		GL30.glBindVertexArray(vao);
		if (lines) {
			GL11.glDrawArrays(GL11.GL_LINES, 0, vertexCount);
		} else if (ebo != 0) {
			GL11.glDrawElements(GL11.GL_TRIANGLES, indexCount, GL11.GL_UNSIGNED_INT, 0L);
		} else {
			GL11.glDrawArrays(GL11.GL_TRIANGLES, 0, vertexCount);
		}
		GL30.glBindVertexArray(0);
	}

	public boolean isEmpty() {
		return indexCount == 0;
	}

	public int indexCount() {
		return indexCount;
	}

	public int vertexCount() {
		return vertexCount;
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		GL30.glDeleteVertexArrays(vao);
		GL15.glDeleteBuffers(vbo);
		if (ebo != 0) {
			GL15.glDeleteBuffers(ebo);
		}
	}
}
