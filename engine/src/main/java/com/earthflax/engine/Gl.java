package com.earthflax.engine;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL20;

/** Small OpenGL utility helpers shared by the renderer classes. */
public final class Gl {

	/** Floats per vertex in the engine's standard interleaved format. */
	public static final int FLOATS_PER_VERTEX = 12;
	/** Bytes per vertex: position(3) normal(3) uv(2) color(4). */
	public static final int VERTEX_BYTES = FLOATS_PER_VERTEX * Float.BYTES;

	private Gl() {
	}

	/** Returns the OpenGL error name for the current error flag and clears it, or null when there is none. */
	public static String error(String context) {
		int code = GL11.glGetError();
		if (code == GL11.GL_NO_ERROR) {
			return null;
		}
		return context + ": " + errorName(code);
	}

	public static String errorName(int code) {
		return switch (code) {
			case GL11.GL_INVALID_ENUM -> "GL_INVALID_ENUM";
			case GL11.GL_INVALID_VALUE -> "GL_INVALID_VALUE";
			case GL11.GL_INVALID_OPERATION -> "GL_INVALID_OPERATION";
			case GL11.GL_STACK_OVERFLOW -> "GL_STACK_OVERFLOW";
			case GL11.GL_STACK_UNDERFLOW -> "GL_STACK_UNDERFLOW";
			case GL11.GL_OUT_OF_MEMORY -> "GL_OUT_OF_MEMORY";
			case org.lwjgl.opengl.GL30.GL_INVALID_FRAMEBUFFER_OPERATION -> "GL_INVALID_FRAMEBUFFER_OPERATION";
			default -> "GL_ERROR_0x" + Integer.toHexString(code);
		};
	}

	/** Throws when OpenGL reported an error, with the class name folded into the context label. */
	public static void check(String context) {
		String error = error(context);
		if (error != null) {
			throw new IllegalStateException(error);
		}
	}

	/** Creates a GLSL program from two sources; returns 0 and a log line in {@code logOut} on failure. */
	static int compileProgram(String vertexSource, String fragmentSource, StringBuilder logOut) {
		int vs = compile(GL20.GL_VERTEX_SHADER, vertexSource, logOut);
		if (vs == 0) {
			return 0;
		}
		int fs = compile(GL20.GL_FRAGMENT_SHADER, fragmentSource, logOut);
		if (fs == 0) {
			GL20.glDeleteShader(vs);
			return 0;
		}
		int program = GL20.glCreateProgram();
		GL20.glAttachShader(program, vs);
		GL20.glAttachShader(program, fs);
		GL20.glLinkProgram(program);
		GL20.glDeleteShader(vs);
		GL20.glDeleteShader(fs);
		if (GL20.glGetProgrami(program, GL20.GL_LINK_STATUS) != GL11.GL_TRUE) {
			logOut.append(GL20.glGetProgramInfoLog(program));
			GL20.glDeleteProgram(program);
			return 0;
		}
		return program;
	}

	private static int compile(int type, String source, StringBuilder logOut) {
		int shader = GL20.glCreateShader(type);
		GL20.glShaderSource(shader, source);
		GL20.glCompileShader(shader);
		if (GL20.glGetShaderi(shader, GL20.GL_COMPILE_STATUS) != GL11.GL_TRUE) {
			logOut.append(type == GL20.GL_VERTEX_SHADER ? "vertex shader: " : "fragment shader: ");
			logOut.append(GL20.glGetShaderInfoLog(shader));
			GL20.glDeleteShader(shader);
			return 0;
		}
		return shader;
	}
}
