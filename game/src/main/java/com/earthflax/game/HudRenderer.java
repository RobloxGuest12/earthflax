package com.earthflax.game;

import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import com.earthflax.engine.UiRenderer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Draws the in-game HUD: info panels, chat, build hotbar, player list, help
 * overlay and the pause / disconnect menus. All drawing goes through the
 * engine's 2D {@link UiRenderer}.
 */
public final class HudRenderer {

	private static final float BODY = 0.70f;
	private static final float SMALL = 0.62f;
	private static final float TITLE = 1.15f;
	private static final int COL_PANEL = 0xD4101522;
	private static final int COL_BORDER = 0xFF3E4E86;
	private static final int COL_TEXT = 0xFFF2F4F8;
	private static final int COL_DIM = 0xFFA9B2C7;
	private static final int COL_ACCENT = 0xFFFFD866;
	private static final int COL_GOOD = 0xFF8FE388;
	private static final int COL_WARN = 0xFFFF9A6C;
	private static final int COL_SYSTEM = 0xFFFFE27A;

	/** Everything the HUD needs for one frame. */
	public static final class Model {
		public int width;
		public int height;
		public GameSession.Status status;
		public String worldName = "";
		public float timeOfDay;
		public List<GameSession.ChatLine> chat = List.of();
		public List<PlayerSummary> players = List.of();
		public UUID localId;
		public boolean waitingForWorld;
		public boolean chatOpen;
		public String chatBuffer = "";
		public boolean buildMode;
		public boolean canBuild;
		public int shapeIndex;
		public int colorIndex;
		public int currentColor = 0xC63C2F;
		public String colorLabel = "";
		public Material material = Material.PLASTIC;
		public int draftRotation;
		public Raycast.Hit target;
		public Brick preview;
		public int brickCount;
		public boolean paused;
		public boolean showHelp;
		public boolean showPlayerList;
		public String toast = "";
		public float toastAlpha;
		public float hurtFlash;
		public boolean crosshair;
		public float mouseX;
		public float mouseY;
		public boolean localFirstPerson;
		public long nowMs;
	}

	private final List<String> wrappedScratch = new ArrayList<>();

	public static float[] buttonRect(int fbw, int fbh, int index, int count) {
		float bw = 300f;
		float bh = 46f;
		float gap = 12f;
		float total = count * bh + (count - 1) * gap;
		float x = (fbw - bw) * 0.5f;
		float y = fbh * 0.5f - total * 0.5f;
		return new float[] {x, y + index * (bh + gap), bw, bh};
	}

	public static boolean inside(float[] rect, float x, float y) {
		return x >= rect[0] && y >= rect[1] && x <= rect[0] + rect[2] && y <= rect[1] + rect[3];
	}

	private static int alpha(int argb, float a) {
		int na = Math.max(0, Math.min(255, Math.round(((argb >>> 24) & 0xFF) * a)));
		return (na << 24) | (argb & 0xFFFFFF);
	}

	public void render(UiRenderer ui, Model m) {
		int w = m.width;
		int h = m.height;
		GameSession.Status st = m.status;
		boolean connected = st != null && st.connected();
		boolean loaded = !m.waitingForWorld && st != null;

		if (m.hurtFlash > 0.01f) {
			ui.rect(0, 0, w, h, alpha(0xCC7A1414, Math.min(1f, m.hurtFlash) * 0.6f));
		}

		if (loaded) {
			drawInfoPanel(ui, m, connected);
			drawChat(ui, m);
			drawBuildBar(ui, m);
			drawCrosshair(ui, m, connected);
			if (m.showPlayerList && st.kind() == GameSession.Kind.MULTIPLAYER) {
				drawPlayerList(ui, m);
			}
			if (m.buildMode && m.showPlayerList && m.canBuild) {
				// keep the player list above the build bar
			}
		}
		drawToast(ui, m);
		if (m.showHelp) {
			drawHelp(ui, m);
		}
		if (m.waitingForWorld) {
			drawWaiting(ui, m);
		} else if (st != null && !st.connected()) {
			drawDisconnected(ui, m);
		} else if (m.paused) {
			drawPause(ui, m);
		}
	}

	// ------------------------------------------------------------------
	// Info panels
	// ------------------------------------------------------------------

	private void drawInfoPanel(UiRenderer ui, Model m, boolean connected) {
		GameSession.Status st = m.status;
		float x = 18f;
		float y = 16f;
		float line = ui.lineHeight(BODY);
		String title;
		if (st.kind() == GameSession.Kind.MULTIPLAYER) {
			title = st.serverName() + "  |  " + m.worldName;
		} else {
			title = "LOCAL WORLD  |  " + m.worldName;
		}
		String second = "Mode: " + capitalize(st.gameMode()) + "  |  " + st.role()
			+ (st.checkpoint() != null && !st.checkpoint().isEmpty() ? "  |  Checkpoint: " + st.checkpoint() : "");
		String third = "Time " + clock(m.timeOfDay) + "  |  Bricks " + m.brickCount;
		if (st.kind() == GameSession.Kind.MULTIPLAYER) {
			third += "  |  " + (st.pingMs() >= 0 ? "Ping " + st.pingMs() + " ms" : "Ping ...");
		} else {
			third += "  |  " + (m.localFirstPerson ? "First-person" : "Third-person") + " [V]";
		}
		float panelW = Math.max(ui.textWidth(title, 0.82f), Math.max(ui.textWidth(second, BODY), ui.textWidth(third, BODY))) + 44f;
		panelW = Math.min(panelW, m.width - 36f);
		float panelH = 16f + line * 1.15f + line + line + 8f;
		ui.panel(x, y, panelW, panelH, COL_PANEL, COL_BORDER);
		// status dot
		ui.rect(x + 12f, y + 17f, 9f, 9f, connected ? 0xFF44DD88 : 0xFFE05555);
		ui.text(x + 28f, y + 8f, fit(ui, title, 0.82f, panelW - 44f), 0xFFFFFFFF, 0.82f);
		ui.text(x + 14f, y + 12f + line * 1.12f, fit(ui, second, BODY, panelW - 28f), COL_DIM, BODY);
		ui.text(x + 14f, y + 10f + line * 2.12f, fit(ui, third, BODY, panelW - 28f), COL_DIM, BODY);

		// Top-right summary
		String r1;
		String r2;
		if (st.kind() == GameSession.Kind.MULTIPLAYER) {
			r1 = "Players online: " + m.players.size() + "   [Tab]";
			long up = Math.max(0L, st.connectedSeconds());
			r2 = (m.canBuild ? "Build: allowed" : "Build: not allowed") + "   Uptime " + (up / 60) + "m " + (up % 60) + "s";
		} else {
			r1 = "Bricks: " + m.brickCount;
			r2 = "Press F1 for controls";
		}
		float rw = Math.max(ui.textWidth(r1, BODY), ui.textWidth(r2, BODY)) + 26f;
		float rx = m.width - 18f - rw;
		ui.panel(rx, y, rw, 16f + line * 2f + 8f, COL_PANEL, COL_BORDER);
		ui.textRight(rx + rw - 12f, y + 8f, r1, COL_TEXT, BODY);
		ui.textRight(rx + rw - 12f, y + 10f + line, r2, COL_DIM, BODY);
	}

	private void drawCrosshair(UiRenderer ui, Model m, boolean connected) {
		if (!m.crosshair || m.paused || m.showHelp || m.chatOpen || !connected || !m.buildMode) {
			if (!m.crosshair || m.paused || m.showHelp || m.chatOpen || !connected) {
				return;
			}
		}
		float cx = Math.round(m.width * 0.5f);
		float cy = Math.round(m.height * 0.5f);
		ui.rect(cx - 9f, cy - 1f, 18f, 2f, 0x99000000);
		ui.rect(cx - 1f, cy - 9f, 2f, 18f, 0x99000000);
		ui.rect(cx - 8f, cy - 1f, 16f, 2f, 0xE6FFFFFF);
		ui.rect(cx - 1f, cy - 8f, 2f, 16f, 0xE6FFFFFF);
		if (m.buildMode && m.target != null) {
			ui.rectOutline(cx - 10f, cy - 10f, 20f, 20f, 1.5f, m.target.isBrick() ? 0xCCFFD866 : 0xCC66E0FF);
		}
	}

	// ------------------------------------------------------------------
	// Chat
	// ------------------------------------------------------------------

	private void drawChat(UiRenderer ui, Model m) {
		int maxLines = m.chatOpen ? 12 : 9;
		float lineH = ui.lineHeight(SMALL);
		float x = 18f;
		float maxW = Math.min(640f, m.width * 0.52f);
		List<GameSession.ChatLine> all = m.chat;
		long now = m.nowMs;
		int end = all.size();
		int start = Math.max(0, end - maxLines);
		// When not typing, hide lines older than 14 seconds.
		if (!m.chatOpen) {
			while (start < end && now - all.get(start).timeMs() > 14000L) {
				start++;
			}
		}
		int count = end - start;
		float inputH = m.chatOpen ? 34f : 0f;
		float blockH = count * lineH + (count > 0 ? 10f : 0f);
		// Keep the chat log clear of the build bar while building.
		float lift = m.buildMode && !m.chatOpen ? 68f : 0f;
		float baseY = m.height - 16f - lift - inputH - blockH;
		if (count > 0) {
			ui.rect(x - 6f, baseY, maxW + 12f, blockH, m.chatOpen ? 0x8C0A0E18 : 0x5C0A0E18);
			float ty = baseY + 5f;
			for (int i = start; i < end; i++) {
				GameSession.ChatLine c = all.get(i);
				float fade = 1f;
				if (!m.chatOpen) {
					long age = now - c.timeMs();
					if (age > 9000L) {
						fade = Math.max(0f, 1f - (age - 9000L) / 5000f);
					}
				}
				float usable = maxW - 10f;
				if (c.kind() == Packet.ChatMessage.KIND_PLAYER) {
					String prefix = c.sender() + ": ";
					String text = fit(ui, c.text(), SMALL, usable - ui.textWidth(prefix, SMALL));
					ui.textShadow(x, ty, prefix, alpha(COL_GOOD, fade), SMALL);
					ui.textShadow(x + ui.textWidth(prefix, SMALL), ty, text, alpha(COL_TEXT, fade), SMALL);
				} else {
					int color = c.kind() == Packet.ChatMessage.KIND_MODERATION ? COL_WARN : COL_SYSTEM;
					ui.textShadow(x, ty, fit(ui, c.text(), SMALL, usable), alpha(color, fade), SMALL);
				}
				ty += lineH;
			}
		}
		if (m.chatOpen) {
			float iy = m.height - 16f - 30f;
			float iw = Math.min(760f, m.width - 36f);
			ui.panel(x - 6f, iy, iw + 12f, 34f, 0xEE0C1220, 0xFF6C86E8);
			String buf = m.chatBuffer;
			String label = buf.startsWith("/") ? "Command: " : "Say: ";
			float lw = ui.textWidth(label, BODY);
			ui.text(x + 6f, iy + 6f, label, COL_ACCENT, BODY);
			String shown = fit(ui, buf, BODY, iw - lw - 190f);
			ui.text(x + 6f + lw, iy + 6f, shown, COL_TEXT, BODY);
			if (((m.nowMs / 500L) & 1L) == 0L) {
				float cw = ui.textWidth(shown, BODY);
				ui.rect(x + 8f + lw + cw, iy + 8f, 2f, 18f, 0xFFFFFFFF);
			}
			ui.textRight(x - 6f + iw + 4f, iy + 9f, "Enter send  |  Esc cancel", COL_DIM, SMALL);
		}
	}

	// ------------------------------------------------------------------
	// Build hotbar
	// ------------------------------------------------------------------

	private void drawBuildBar(UiRenderer ui, Model m) {
		if (!m.buildMode || m.chatOpen) {
			return;
		}
		GameSession.Status st = m.status;
		if (st == null || st.kind() != GameSession.Kind.SINGLEPLAYER && st.kind() != GameSession.Kind.MULTIPLAYER) {
			return;
		}
		String shapeName = BuildTools.SHAPES.get(Math.floorMod(m.shapeIndex, BuildTools.SHAPES.size())).name();
		BuildTools.Shape shape = BuildTools.SHAPES.get(Math.floorMod(m.shapeIndex, BuildTools.SHAPES.size()));
		String row1 = "BUILD  |  Material (1-6): " + m.material.displayName()
			+ "  |  Color (C): " + m.colorLabel
			+ "  |  Shape (wheel): " + shapeName + " " + fmt(shape.sx()) + "x" + fmt(shape.sy()) + "x" + fmt(shape.sz())
			+ "  |  Rot (R): " + (m.draftRotation * 90) + " deg";
		String row2;
		int row2Color = COL_DIM;
		if (!m.canBuild) {
			row2 = "You do not have permission to build in this world.";
			row2Color = COL_WARN;
		} else if (m.preview == null) {
			row2 = "Aim at the ground or a brick to place.   B exits build mode.";
		} else {
			row2 = "Next: " + BuildTools.describe(m.preview) + "   LMB place  |  RMB delete  |  MMB pick  |  Shift+wheel resize";
		}
		float lineH = ui.lineHeight(SMALL);
		float barW = Math.max(ui.textWidth(row1, SMALL), ui.textWidth(row2, SMALL)) + 32f;
		barW = Math.min(barW, m.width - 36f);
		float barH = lineH * 2f + 20f;
		float bx = (m.width - barW) * 0.5f;
		float by = m.height - barH - 16f;
		ui.panel(bx, by, barW, barH, 0xDD101624, COL_BORDER);
		// color swatch
		float sx = bx + 12f;
		float sy = by + 18f + lineH;
		ui.text(sx, by + 8f, fit(ui, row1, SMALL, barW - 26f), COL_TEXT, SMALL);
		ui.rect(sx, sy + 3f, 12f, 12f, 0xFF000000 | (m.currentColor & 0xFFFFFF));
		ui.rectOutline(sx, sy + 3f, 12f, 12f, 1f, 0xFFFFFFFF);
		ui.text(sx + 18f, sy, fit(ui, row2, SMALL, barW - 50f), row2Color, SMALL);
	}

	// ------------------------------------------------------------------
	// Player list
	// ------------------------------------------------------------------

	private void drawPlayerList(UiRenderer ui, Model m) {
		float lineH = ui.lineHeight(SMALL);
		float pw = Math.min(560f, m.width - 40f);
		float px = (m.width - pw) * 0.5f;
		float py = 140f;
		int rows = Math.max(1, m.players.size());
		float ph = 46f + rows * (lineH + 4f) + 12f;
		ui.panel(px, py, pw, ph, 0xF20E1322, COL_BORDER);
		ui.text(px + 16f, py + 10f, "PLAYERS  (" + m.players.size() + ")", COL_ACCENT, 0.8f);
		ui.rect(px + 12f, py + 38f, pw - 24f, 1.5f, COL_BORDER);
		float colRole = px + pw * 0.52f;
		float colTrust = px + pw * 0.78f;
		float ty = py + 44f;
		for (PlayerSummary p : m.players) {
			boolean self = p.playerId().equals(m.localId);
			if (self) {
				ui.rect(px + 8f, ty - 1f, pw - 16f, lineH + 2f, 0x33FFD866);
			}
			int torso = com.earthflax.common.identity.AvatarConfig.hexToRgb(p.avatar().torso());
			ui.rect(px + 16f, ty + 5f, 11f, 11f, 0xFF000000 | (torso & 0xFFFFFF));
			ui.rectOutline(px + 16f, ty + 5f, 11f, 11f, 1f, 0x99FFFFFF);
			String name = p.username() + (self ? " (you)" : "");
			ui.text(px + 34f, ty, fit(ui, name, SMALL, colRole - px - 42f), roleColor(p.role()), SMALL);
			ui.text(colRole, ty, p.role().displayName(), COL_DIM, SMALL);
			ui.text(colTrust, ty, p.trusted() ? "yes" : "-", p.trusted() ? COL_GOOD : COL_DIM, SMALL);
			ty += lineH + 4f;
		}
	}

	/** Colour used for player names in the player list and above remote avatars. */
	public static int roleColor(ServerRole role) {
		if (role == null) {
			return COL_TEXT;
		}
		return switch (role) {
			case OWNER -> 0xFFFFD866;
			case ADMINISTRATOR -> 0xFFFF9A6C;
			case MODERATOR -> 0xFF7CD8FF;
			case PLAYER -> COL_TEXT;
			case GUEST -> 0xFFB8BEC9;
		};
	}

	// ------------------------------------------------------------------
	// Toast / waiting / help / pause / disconnect
	// ------------------------------------------------------------------

	private void drawToast(UiRenderer ui, Model m) {
		if (m.toast == null || m.toast.isEmpty() || m.toastAlpha <= 0.01f) {
			return;
		}
		float a = m.toastAlpha;
		float tw = ui.textWidth(m.toast, BODY);
		float pw = tw + 36f;
		float px = (m.width - pw) * 0.5f;
		float py = 92f;
		ui.panel(px, py, pw, 38f, alpha(0xE6141B2E, a), alpha(COL_ACCENT, a));
		ui.text(px + 18f, py + 8f, m.toast, alpha(COL_TEXT, a), BODY);
	}

	private void drawWaiting(UiRenderer ui, Model m) {
		ui.rect(0, 0, m.width, m.height, 0xCC0A0E18);
		float pw = 460f;
		float ph = 124f;
		float px = (m.width - pw) * 0.5f;
		float py = (m.height - ph) * 0.5f;
		ui.panel(px, py, pw, ph, 0xF2131A2C, COL_BORDER);
		ui.textCentered(px + pw * 0.5f, py + 22f, "JOINING SERVER", COL_ACCENT, TITLE);
		int dots = (int) ((m.nowMs / 350L) % 4L);
		StringBuilder sb = new StringBuilder("Waiting for world data");
		for (int i = 0; i < dots; i++) {
			sb.append('.');
		}
		ui.textCentered(px + pw * 0.5f, py + 70f, sb.toString(), COL_TEXT, BODY);
	}

	private void drawHelp(UiRenderer ui, Model m) {
		String[][] left = {
			{"W A S D", "Move"},
			{"Mouse", "Look around"},
			{"Space", "Jump"},
			{"V", "First / third person camera"},
			{"R", "Respawn (outside build mode)"},
			{"T / Enter", "Open chat"},
			{"/", "Open chat with a command"},
			{"Tab", "Hold to show the player list"},
		};
		String[][] right = {
			{"B", "Toggle build mode"},
			{"Left click", "Place brick at the target"},
			{"Right click", "Delete the targeted brick"},
			{"Middle click", "Pick material and colour"},
			{"R", "Rotate targeted brick / draft"},
			{"1 - 6", "Choose material"},
			{"C", "Cycle colour palette"},
			{"[ ] / Wheel", "Cycle brick shape"},
			{"Shift + [ ] / Wheel", "Shrink or grow targeted brick"},
			{"F5", "Screenshot"},
			{"F1", "Toggle this help"},
			{"Esc", "Pause menu / release mouse"},
		};
		float pw = Math.min(900f, m.width - 60f);
		float lineH = ui.lineHeight(BODY);
		int rows = Math.max(left.length, right.length);
		float ph = 96f + rows * (lineH + 2f);
		float px = (m.width - pw) * 0.5f;
		float py = Math.max(20f, (m.height - ph) * 0.5f);
		ui.rect(0, 0, m.width, m.height, 0x8C060912);
		ui.panel(px, py, pw, ph, 0xF5121828, COL_BORDER);
		ui.textCentered(px + pw * 0.5f, py + 18f, "CONTROLS", COL_ACCENT, TITLE);
		ui.textCentered(px + pw * 0.5f, py + 56f, "Input is captured while playing; press Esc to release the mouse.", COL_DIM, SMALL);
		float colW = (pw - 60f) / 2f;
		float lx = px + 26f;
		float rx = px + 26f + colW + 10f;
		float y = py + 88f;
		float keyW = ui.textWidth("Shift + [ ] / Wheel", BODY) + 14f;
		for (int i = 0; i < left.length; i++) {
			ui.text(lx, y, left[i][0], COL_ACCENT, BODY);
			ui.text(lx + keyW + 16f, y, left[i][1], COL_TEXT, BODY);
			y += lineH + 2f;
		}
		y = py + 88f;
		for (int i = 0; i < right.length; i++) {
			ui.text(rx, y, right[i][0], COL_ACCENT, BODY);
			ui.text(rx + keyW + 16f, y, right[i][1], COL_TEXT, BODY);
			y += lineH + 2f;
		}
		ui.textCentered(px + pw * 0.5f, py + ph - lineH - 12f, "Press F1 to close", COL_DIM, SMALL);
	}

	private void drawPause(UiRenderer ui, Model m) {
		ui.rect(0, 0, m.width, m.height, 0xB8060A14);
		float pw = 460f;
		float total = 3 * 46f + 2 * 12f;
		float ph = 190f + total;
		float px = (m.width - pw) * 0.5f;
		float py = (m.height - ph) * 0.5f;
		ui.panel(px, py, pw, ph, 0xF2131929, COL_BORDER);
		ui.textCentered(px + pw * 0.5f, py + 22f, "PAUSED", COL_ACCENT, TITLE * 1.3f);
		String sub = m.status != null && m.status.kind() == GameSession.Kind.MULTIPLAYER
			? m.status.serverName() + "  |  " + m.worldName
			: "Local world  |  " + m.worldName;
		ui.textCentered(px + pw * 0.5f, py + 70f, fit(ui, sub, BODY, pw - 30f), COL_DIM, BODY);
		String[] labels = {"Resume  (Esc / Enter)", "Help overlay: " + (m.showHelp ? "ON" : "OFF") + "  (F1)", "Save & Leave World  (Q)"};
		for (int i = 0; i < labels.length; i++) {
			drawButton(ui, m, buttonRect(m.width, m.height, i, 3), labels[i], i == 0);
		}
	}

	private void drawDisconnected(UiRenderer ui, Model m) {
		GameSession.Status st = m.status;
		ui.rect(0, 0, m.width, m.height, 0xC00A0608);
		float pw = 520f;
		int buttons = st.kicked() ? 1 : 2;
		float total = buttons * 46f + (buttons - 1) * 12f;
		float ph = 180f + total;
		float px = (m.width - pw) * 0.5f;
		float py = (m.height - ph) * 0.5f;
		ui.panel(px, py, pw, ph, 0xF21A1218, 0xFFB0503E);
		ui.textCentered(px + pw * 0.5f, py + 20f, st.kicked() ? "REMOVED FROM SERVER" : "CONNECTION LOST", COL_WARN, TITLE);
		String reason = st.disconnectReason() == null || st.disconnectReason().isBlank()
			? "The connection to the server was closed." : st.disconnectReason();
		wrappedScratch.clear();
		wrappedScratch.addAll(ui.wrap(reason, pw - 56f, BODY));
		float lineH = ui.lineHeight(BODY);
		float ty = py + 68f;
		int shown = Math.min(wrappedScratch.size(), 3);
		for (int i = 0; i < shown; i++) {
			ui.textCentered(px + pw * 0.5f, ty, wrappedScratch.get(i), COL_TEXT, BODY);
			ty += lineH;
		}
		if (st.kicked()) {
			drawButton(ui, m, buttonRect(m.width, m.height, 0, 1), "Leave  (Esc)", true);
		} else {
			drawButton(ui, m, buttonRect(m.width, m.height, 0, 2), "Reconnect  (R)", true);
			drawButton(ui, m, buttonRect(m.width, m.height, 1, 2), "Leave  (Esc)", false);
		}
	}

	private void drawButton(UiRenderer ui, Model m, float[] r, String label, boolean primary) {
		boolean hover = inside(r, m.mouseX, m.mouseY);
		int fill = hover ? 0xFF3D5BE0 : (primary ? 0xFF2A3E9E : 0xFF232B45);
		int border = hover ? 0xFF9FB4FF : 0xFF5F79D8;
		ui.panel(r[0], r[1], r[2], r[3], fill, border);
		float th = ui.lineHeight(BODY);
		ui.textCentered(r[0] + r[2] * 0.5f, r[1] + (r[3] - th) * 0.5f + 1f, label, 0xFFFFFFFF, BODY);
	}

	// ------------------------------------------------------------------
	// Helpers
	// ------------------------------------------------------------------

	private static String clock(float hours) {
		float h = ((hours % 24f) + 24f) % 24f;
		int hh = (int) h;
		int mm = (int) ((h - hh) * 60f);
		return String.format(Locale.ROOT, "%02d:%02d", hh, mm);
	}

	private static String capitalize(String s) {
		if (s == null || s.isEmpty()) {
			return "Sandbox";
		}
		return Character.toUpperCase(s.charAt(0)) + s.substring(1);
	}

	private static String fmt(float v) {
		if (Math.abs(v - Math.round(v)) < 0.001f) {
			return Integer.toString(Math.round(v));
		}
		return String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "").replaceAll("\\.$", "");
	}

	/** Truncates a string with an ellipsis so it fits in maxWidth pixels. */
	private static String fit(UiRenderer ui, String text, float scale, float maxWidth) {
		if (text == null) {
			return "";
		}
		if (ui.textWidth(text, scale) <= maxWidth) {
			return text;
		}
		String ellipsis = "...";
		int len = text.length();
		while (len > 1 && ui.textWidth(text.substring(0, len) + ellipsis, scale) > maxWidth) {
			len--;
		}
		return len <= 1 ? ellipsis : text.substring(0, len) + ellipsis;
	}

	public Brick targetBrick(Model m) {
		return m.target != null ? m.target.brick() : null;
	}
}
