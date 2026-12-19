package com.earthflax.server;

import java.io.BufferedWriter;
import java.io.Closeable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;

/**
 * Append-only server log (file + optional in-memory listeners such as the CLI
 * hoster's log viewer). Lines are also mirrored to standard output when the
 * server is run standalone.
 */
public final class ServerLog implements Closeable {

	private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
	private static final int RING_SIZE = 500;

	private final Path file;
	private final Consumer<String> mirror;
	private final Deque<String> ring = new ArrayDeque<>();
	private BufferedWriter writer;

	public ServerLog(Path file, Consumer<String> mirror) {
		this.file = file;
		this.mirror = mirror;
	}

	public synchronized void info(String message) {
		write("INFO", message);
	}

	public synchronized void warn(String message) {
		write("WARN", message);
	}

	public synchronized void error(String message) {
		write("ERROR", message);
	}

	private void write(String level, String message) {
		String line = LocalDateTime.now().format(STAMP) + " [" + level + "] " + message;
		ring.addLast(line);
		while (ring.size() > RING_SIZE) {
			ring.removeFirst();
		}
		try {
			if (writer == null && file != null) {
				Path parent = file.toAbsolutePath().getParent();
				if (parent != null) {
					Files.createDirectories(parent);
				}
				writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
					StandardOpenOption.APPEND);
			}
			if (writer != null) {
				writer.write(line);
				writer.newLine();
				writer.flush();
			}
		} catch (IOException ignored) {
			// Logging must never take the server down.
		}
		if (mirror != null) {
			try {
				mirror.accept(line);
			} catch (RuntimeException ignored) {
				// listener failure is not fatal
			}
		}
	}

	/** Most recent log lines kept in memory (oldest first). */
	public synchronized List<String> recent(int maxLines) {
		List<String> all = new ArrayList<>(ring);
		if (maxLines >= all.size()) {
			return all;
		}
		return new ArrayList<>(all.subList(all.size() - maxLines, all.size()));
	}

	/** Reads the last {@code maxLines} lines from the log file (used by the hoster). */
	public static List<String> tailFile(Path file, int maxLines) throws IOException {
		if (!Files.isRegularFile(file)) {
			return List.of();
		}
		List<String> lines = Files.readAllLines(file, StandardCharsets.UTF_8);
		if (lines.size() <= maxLines) {
			return lines;
		}
		return new ArrayList<>(lines.subList(lines.size() - maxLines, lines.size()));
	}

	@Override
	public synchronized void close() {
		if (writer != null) {
			try {
				writer.close();
			} catch (IOException ignored) {
				// ignore
			}
			writer = null;
		}
	}
}
