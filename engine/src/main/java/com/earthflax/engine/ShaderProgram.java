package com.earthflax.engine;

import org.joml.Matrix4f;
import org.lwjgl.opengl.GL20;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** A compiled and linked GLSL program with cached uniform locations. */
public final class ShaderProgram implements AutoCloseable {

	private final int id;
	private final String name;
	private final Map<String, Integer> uniforms = new HashMap<>();
	private final float[] matrixBuffer = new float[16];
	private boolean closed;

	private ShaderProgram(int id, String name) {
		this.id = id;
		this.name = name;
	}

	/** Loads {@code /shaders/<name>.vert} and {@code /shaders/<name>.frag} from the classpath. */
	public static ShaderProgram fromResource(String name) {
		String vertex = readResource("/shaders/" + name + ".vert");
		String fragment = readResource("/shaders/" + name + ".frag");
		return fromSource(name, vertex, fragment);
	}

	public static ShaderProgram fromSource(String name, String vertexSource, String fragmentSource) {
		StringBuilder log = new StringBuilder();
		int id = Gl.compileProgram(vertexSource, fragmentSource, log);
		if (id == 0) {
			throw new IllegalStateException("Could not compile shader '" + name + "': " + log);
		}
		return new ShaderProgram(id, name);
	}

	private static String readResource(String path) {
		try (InputStream in = ShaderProgram.class.getResourceAsStream(path)) {
			if (in == null) {
				throw new IllegalStateException("missing shader resource " + path);
			}
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new IllegalStateException("could not read " + path, e);
		}
	}

	public void use() {
		GL20.glUseProgram(id);
	}

	public int id() {
		return id;
	}

	public String name() {
		return name;
	}

	public int location(String uniform) {
		Integer cached = uniforms.get(uniform);
		if (cached != null) {
			return cached;
		}
		int loc = GL20.glGetUniformLocation(id, uniform);
		if (loc < 0) {
			// Cache misses too: -1 simply means the uniform is optimized out / unused.
			uniforms.put(uniform, -1);
			return -1;
		}
		uniforms.put(uniform, loc);
		return loc;
	}

	public void set(String uniform, Matrix4f value) {
		int loc = location(uniform);
		if (loc < 0) {
			return;
		}
		value.get(matrixBuffer);
		GL20.glUniformMatrix4fv(loc, false, matrixBuffer);
	}

	public void set(String uniform, float value) {
		int loc = location(uniform);
		if (loc >= 0) {
			GL20.glUniform1f(loc, value);
		}
	}

	public void set(String uniform, int value) {
		int loc = location(uniform);
		if (loc >= 0) {
			GL20.glUniform1i(loc, value);
		}
	}

	public void set(String uniform, float x, float y, float z) {
		int loc = location(uniform);
		if (loc >= 0) {
			GL20.glUniform3f(loc, x, y, z);
		}
	}

	public void set(String uniform, float x, float y, float z, float w) {
		int loc = location(uniform);
		if (loc >= 0) {
			GL20.glUniform4f(loc, x, y, z, w);
		}
	}

	public void setVec3(String uniform, org.joml.Vector3fc v) {
		set(uniform, v.x(), v.y(), v.z());
	}

	/** Sets an array of vec3 uniforms (for example UI point lights). */
	public void setVec3Array(String uniform, float[] xyz) {
		int loc = location(uniform);
		if (loc >= 0 && xyz.length > 0) {
			GL20.glUniform3fv(loc, xyz);
		}
	}

	@Override
	public void close() {
		if (!closed) {
			closed = true;
			GL20.glDeleteProgram(id);
		}
	}

}
