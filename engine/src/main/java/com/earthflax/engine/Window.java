package com.earthflax.engine;

import org.lwjgl.glfw.Callbacks;
import org.lwjgl.glfw.GLFWErrorCallback;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11;

import java.util.concurrent.atomic.AtomicInteger;

import static org.lwjgl.glfw.GLFW.*;
import static org.lwjgl.system.MemoryUtil.NULL;

/**
 * GLFW window with an OpenGL 3.3 core context. Owns an {@link Input} object
 * filled by GLFW callbacks. Only one window may exist per process.
 */
public final class Window implements AutoCloseable {

	private long handle;
	private final Input input = new Input();
	private int fbWidth;
	private int fbHeight;
	private boolean vsync;
	private boolean closed;

	private GLFWErrorCallback errorCallback;
	private org.lwjgl.glfw.GLFWKeyCallback keyCallback;
	private org.lwjgl.glfw.GLFWCharCallback charCallback;
	private org.lwjgl.glfw.GLFWCursorPosCallback cursorCallback;
	private org.lwjgl.glfw.GLFWMouseButtonCallback mouseButtonCallback;
	private org.lwjgl.glfw.GLFWScrollCallback scrollCallback;
	private org.lwjgl.glfw.GLFWFramebufferSizeCallback framebufferCallback;
	private org.lwjgl.glfw.GLFWWindowCloseCallback closeCallback;

	private Window() {
	}

	/**
	 * Creates a resizable window and makes its OpenGL context current.
	 *
	 * @throws IllegalStateException when GLFW or the OpenGL 3.3 core context is unavailable
	 */
	public static Window create(String title, int width, int height, boolean vsync) {
		Window window = new Window();
		try {
			window.init(title, width, height, vsync);
			return window;
		} catch (RuntimeException e) {
			window.close();
			throw e;
		}
	}

	private void init(String title, int width, int height, boolean vsync) {
		AtomicInteger lastError = new AtomicInteger();
		java.util.concurrent.atomic.AtomicReference<String> lastMessage = new java.util.concurrent.atomic.AtomicReference<>("");
		errorCallback = GLFWErrorCallback.create((code, description) -> {
			lastError.set(code);
			String text = GLFWErrorCallback.getDescription(description);
			lastMessage.set(text == null ? "" : text);
		});
		errorCallback.set();
		if (!glfwInit()) {
			throw new IllegalStateException("Could not initialize GLFW (" + lastError.get() + "): " + lastMessage.get());
		}
		glfwInitActive = true;
		glfwDefaultWindowHints();
		glfwWindowHint(GLFW_CONTEXT_VERSION_MAJOR, 3);
		glfwWindowHint(GLFW_CONTEXT_VERSION_MINOR, 3);
		glfwWindowHint(GLFW_OPENGL_PROFILE, GLFW_OPENGL_CORE_PROFILE);
		glfwWindowHint(GLFW_OPENGL_FORWARD_COMPAT, GLFW_TRUE);
		glfwWindowHint(GLFW_VISIBLE, GLFW_FALSE);
		glfwWindowHint(GLFW_RESIZABLE, GLFW_TRUE);
		glfwWindowHint(GLFW_DEPTH_BITS, 24);

		int w = Math.max(320, width);
		int h = Math.max(240, height);
		handle = glfwCreateWindow(w, h, title == null ? "earthflax" : title, NULL, NULL);
		if (handle == NULL) {
			throw new IllegalStateException("Could not create an OpenGL 3.3 window (" + lastError.get() + "): " + lastMessage.get());
		}
		GLFWVidMode mode = glfwGetVideoMode(glfwGetPrimaryMonitor());
		if (mode != null) {
			int px = Math.max(0, (mode.width() - w) / 2);
			int py = Math.max(0, (mode.height() - h) / 2);
			glfwSetWindowPos(handle, px, py);
		}
		glfwMakeContextCurrent(handle);
		GL.createCapabilities();
		setVsync(vsync);
		installCallbacks();
		int[] fw = new int[1];
		int[] fh = new int[1];
		glfwGetFramebufferSize(handle, fw, fh);
		fbWidth = Math.max(1, fw[0]);
		fbHeight = Math.max(1, fh[0]);
		glfwShowWindow(handle);
		GL11.glViewport(0, 0, fbWidth, fbHeight);
		GL11.glClearColor(0.05f, 0.06f, 0.09f, 1f);
	}

	private void installCallbacks() {
		keyCallback = glfwSetKeyCallback(handle, (win, key, scancode, action, mods) -> input.onKey(key, action));
		charCallback = glfwSetCharCallback(handle, (win, codepoint) -> input.onChar(codepoint));
		cursorCallback = glfwSetCursorPosCallback(handle, (win, x, y) -> input.onCursorPos(x, y));
		mouseButtonCallback = glfwSetMouseButtonCallback(handle, (win, button, action, mods) -> input.onMouseButton(button, action));
		scrollCallback = glfwSetScrollCallback(handle, (win, xoff, yoff) -> input.onScroll(xoff, yoff));
		framebufferCallback = glfwSetFramebufferSizeCallback(handle, (win, fw, fh) -> {
			fbWidth = Math.max(1, fw);
			fbHeight = Math.max(1, fh);
			GL11.glViewport(0, 0, fbWidth, fbHeight);
		});
		closeCallback = glfwSetWindowCloseCallback(handle, win -> {
			// Keep the close request; the game loop decides when to exit.
		});
	}

	/** Polls events and clears per-frame input edges before collecting new ones. */
	public void pollEvents() {
		input.beginPoll();
		glfwPollEvents();
	}

	public boolean shouldClose() {
		return handle == NULL || glfwWindowShouldClose(handle);
	}

	public void requestClose() {
		if (handle != NULL) {
			glfwSetWindowShouldClose(handle, true);
		}
	}

	public void swapBuffers() {
		glfwSwapBuffers(handle);
	}

	public int width() {
		return fbWidth;
	}

	public int height() {
		return fbHeight;
	}

	public float aspect() {
		return fbHeight <= 0 ? 1f : (float) fbWidth / (float) fbHeight;
	}

	public Input input() {
		return input;
	}

	public long handle() {
		return handle;
	}

	public void setTitle(String title) {
		if (handle != NULL) {
			glfwSetWindowTitle(handle, title == null ? "earthflax" : title);
		}
	}

	public void setVsync(boolean enabled) {
		this.vsync = enabled;
		if (handle != NULL) {
			glfwSwapInterval(enabled ? 1 : 0);
		}
	}

	public boolean vsync() {
		return vsync;
	}

	/** Captures (hides + locks) the cursor for mouse-look, or releases it for menus. */
	public void setMouseCaptured(boolean captured) {
		if (handle == NULL) {
			return;
		}
		if (input.isCaptured() == captured) {
			return;
		}
		input.setCaptured(captured);
		glfwSetInputMode(handle, GLFW_CURSOR, captured ? GLFW_CURSOR_DISABLED : GLFW_CURSOR_NORMAL);
	}

	public boolean isMouseCaptured() {
		return input.isCaptured();
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		if (handle != NULL) {
			Callbacks.glfwFreeCallbacks(handle);
			glfwDestroyWindow(handle);
			handle = NULL;
		}
		if (keyCallback != null) {
			keyCallback.free();
		}
		if (charCallback != null) {
			charCallback.free();
		}
		if (cursorCallback != null) {
			cursorCallback.free();
		}
		if (mouseButtonCallback != null) {
			mouseButtonCallback.free();
		}
		if (scrollCallback != null) {
			scrollCallback.free();
		}
		if (framebufferCallback != null) {
			framebufferCallback.free();
		}
		if (closeCallback != null) {
			closeCallback.free();
		}
		// Unregister the error callback before freeing it; LWJGL keeps a map from native
		// addresses to callbacks, and freeing a still-registered callback breaks later windows.
		GLFWErrorCallback current = glfwSetErrorCallback((org.lwjgl.glfw.GLFWErrorCallbackI) null);
		if (glfwInitActive) {
			glfwTerminate();
			glfwInitActive = false;
		}
		if (current != null) {
			current.free();
		} else if (errorCallback != null) {
			errorCallback.free();
		}
		errorCallback = null;
	}

	/** True after glfwInit() succeeded until the window is closed. */
	private static boolean glfwInitActive;

	static boolean initialized() {
		return glfwInitActive;
	}
}
