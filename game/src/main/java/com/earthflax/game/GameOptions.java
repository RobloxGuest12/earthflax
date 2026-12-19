package com.earthflax.game;

import java.nio.file.Path;
import java.nio.file.Paths;

/** Command-line options for the game client process. */
public final class GameOptions {

	public static final String USAGE = """
		earthflax game client
		Usage:
		  game [--world <name|file.efworld>] [--nosave]
		  game --server <host[:port]> [--password <password>]
		  game --smoke [--demo] [--frames <n>] [--screenshot <file.png>] [--width <w>] [--height <h>]
		Options:
		  --world <ref>       Single-player world: saved world name, template (baseplate, starter, obby, showcase) or .efworld file
		  --nosave            Single-player: do not write changes back to disk (Studio playtest)
		  --server <addr>     Join a dedicated server: domain, IPv4, [IPv6] or host:port
		  --password <pw>     Password for a password-protected server
		  --smoke             Run a fixed number of frames without real input, then exit (automated check)
		  --demo              With --smoke: script walking, building and chat so the screenshot shows gameplay
		  --frames <n>        Number of frames to run in --smoke mode (default 48)
		  --screenshot <png>  With --smoke: save the last frame as a PNG
		  --width <w>         Window width (default 1280)
		  --height <h>        Window height (default 720)
		""";

	public String world;
	public String server;
	public String password = "";
	public boolean noSave;
	public boolean smoke;
	public boolean demo;
	public int smokeFrames = 48;
	public Path screenshot;
	public int width = 1280;
	public int height = 720;

	public static GameOptions parse(String[] args) {
		GameOptions o = new GameOptions();
		for (int i = 0; i < args.length; i++) {
			String a = args[i];
			switch (a) {
				case "--world" -> o.world = value(args, ++i, a);
				case "--server" -> o.server = value(args, ++i, a);
				case "--password" -> o.password = value(args, ++i, a);
				case "--nosave" -> o.noSave = true;
				case "--smoke" -> o.smoke = true;
				case "--demo" -> o.demo = true;
				case "--frames" -> {
					try {
						o.smokeFrames = Math.max(1, Math.min(100000, Integer.parseInt(value(args, ++i, a))));
					} catch (NumberFormatException e) {
						throw new IllegalArgumentException("--frames expects a number");
					}
				}
				case "--screenshot" -> o.screenshot = Paths.get(value(args, ++i, a));
				case "--width" -> o.width = intValue(value(args, ++i, a), a, 320, 7680);
				case "--height" -> o.height = intValue(value(args, ++i, a), a, 180, 4320);
				case "--help", "-h" -> throw new IllegalArgumentException("");
				default -> throw new IllegalArgumentException("Unknown option: " + a);
			}
		}
		if (o.server != null && o.server.isBlank()) {
			throw new IllegalArgumentException("--server expects an address");
		}
		if (o.server != null && o.world != null) {
			throw new IllegalArgumentException("--world and --server cannot be combined");
		}
		return o;
	}

	private static String value(String[] args, int index, String option) {
		if (index >= args.length) {
			throw new IllegalArgumentException(option + " expects a value");
		}
		return args[index];
	}

	private static int intValue(String raw, String option, int min, int max) {
		try {
			int v = Integer.parseInt(raw);
			if (v < min || v > max) {
				throw new IllegalArgumentException(option + " must be between " + min + " and " + max);
			}
			return v;
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException(option + " expects a number");
		}
	}
}
