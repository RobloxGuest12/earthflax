package com.earthflax.engine;

import org.lwjgl.glfw.GLFW;

/**
 * Keyboard and mouse state filled by {@link Window} callbacks. Call
 * {@link Window#pollEvents()} once per frame, then query this object.
 */
public final class Input {

	private final boolean[] down = new boolean[GLFW.GLFW_KEY_LAST + 1];
	private final boolean[] pressed = new boolean[GLFW.GLFW_KEY_LAST + 1];
	private final boolean[] released = new boolean[GLFW.GLFW_KEY_LAST + 1];
	private static final int MOUSE_BUTTONS = 8;
	private final boolean[] mouseDown = new boolean[MOUSE_BUTTONS];
	private final boolean[] mousePressed = new boolean[MOUSE_BUTTONS];
	private final boolean[] mouseReleased = new boolean[MOUSE_BUTTONS];

	private final StringBuilder typed = new StringBuilder();
	private boolean captured;
	private boolean ignoreNextMove;
	private double lastMouseX;
	private double lastMouseY;
	private double cursorX;
	private double cursorY;
	private float deltaX;
	private float deltaY;
	private float scrollX;
	private float scrollY;

	Input() {
	}

	void beginPoll() {
		java.util.Arrays.fill(pressed, false);
		java.util.Arrays.fill(released, false);
		java.util.Arrays.fill(mousePressed, false);
		java.util.Arrays.fill(mouseReleased, false);
		typed.setLength(0);
		deltaX = 0f;
		deltaY = 0f;
		scrollX = 0f;
		scrollY = 0f;
	}

	void setCaptured(boolean value) {
		this.captured = value;
		this.ignoreNextMove = true;
	}

	void onKey(int key, int action) {
		if (key < 0 || key > GLFW.GLFW_KEY_LAST) {
			return;
		}
		if (action == GLFW.GLFW_PRESS) {
			down[key] = true;
			pressed[key] = true;
		} else if (action == GLFW.GLFW_RELEASE) {
			down[key] = false;
			released[key] = true;
		}
	}

	void onChar(int codepoint) {
		if (typed.length() < 64) {
			typed.appendCodePoint(codepoint);
		}
	}

	void onMouseButton(int button, int action) {
		if (button < 0 || button >= MOUSE_BUTTONS) {
			return;
		}
		if (action == GLFW.GLFW_PRESS) {
			mouseDown[button] = true;
			mousePressed[button] = true;
		} else if (action == GLFW.GLFW_RELEASE) {
			mouseDown[button] = false;
			mouseReleased[button] = true;
		}
	}

	void onCursorPos(double x, double y) {
		cursorX = x;
		cursorY = y;
		if (captured) {
			if (ignoreNextMove) {
				ignoreNextMove = false;
				lastMouseX = x;
				lastMouseY = y;
				return;
			}
			deltaX += (float) (x - lastMouseX);
			deltaY += (float) (y - lastMouseY);
		}
		lastMouseX = x;
		lastMouseY = y;
	}

	void onScroll(double xoff, double yoff) {
		scrollX += (float) xoff;
		scrollY += (float) yoff;
	}

	void reset() {
		java.util.Arrays.fill(down, false);
		java.util.Arrays.fill(pressed, false);
		java.util.Arrays.fill(released, false);
		java.util.Arrays.fill(mouseDown, false);
		java.util.Arrays.fill(mousePressed, false);
		java.util.Arrays.fill(mouseReleased, false);
		typed.setLength(0);
		deltaX = 0f;
		deltaY = 0f;
		scrollX = 0f;
		scrollY = 0f;
		ignoreNextMove = true;
	}

	public boolean isKeyDown(int key) {
		return key >= 0 && key <= GLFW.GLFW_KEY_LAST && down[key];
	}

	public boolean wasKeyPressed(int key) {
		return key >= 0 && key <= GLFW.GLFW_KEY_LAST && pressed[key];
	}

	public boolean wasKeyReleased(int key) {
		return key >= 0 && key <= GLFW.GLFW_KEY_LAST && released[key];
	}

	public boolean isMouseDown(int button) {
		return button >= 0 && button < MOUSE_BUTTONS && mouseDown[button];
	}

	public boolean wasMousePressed(int button) {
		return button >= 0 && button < MOUSE_BUTTONS && mousePressed[button];
	}

	public boolean wasMouseReleased(int button) {
		return button >= 0 && button < MOUSE_BUTTONS && mouseReleased[button];
	}

	/** Cursor position in window coordinates (top-left origin). */
	public float mouseX() {
		return (float) cursorX;
	}

	public float mouseY() {
		return (float) cursorY;
	}

	/** Mouse movement accumulated since the previous frame while the cursor is captured. */
	public float mouseDeltaX() {
		return deltaX;
	}

	public float mouseDeltaY() {
		return deltaY;
	}

	public float scrollX() {
		return scrollX;
	}

	public float scrollY() {
		return scrollY;
	}

	/** Unicode characters typed since the previous frame (for text fields). */
	public String typed() {
		return typed.toString();
	}

	public boolean isCaptured() {
		return captured;
	}
}
