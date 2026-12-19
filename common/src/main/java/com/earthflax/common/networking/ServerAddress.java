package com.earthflax.common.networking;

import java.util.Objects;

/**
 * A server connection target: host plus port.
 *
 * <p>The host may be a domain name (resolved via DNS, including SRV records
 * at connection time) or a literal IPv4/IPv6 address. The default game port
 * is 27015.
 */
public final class ServerAddress {

	public static final int DEFAULT_PORT = 27015;

	private final String host;
	private final int port;
	private final boolean explicitPort;

	private ServerAddress(String host, int port, boolean explicitPort) {
		this.host = host;
		this.port = port;
		this.explicitPort = explicitPort;
	}

	/**
	 * Parses one of the supported user-input formats:
	 * <pre>
	 *   play.example.com
	 *   play.example.com:27015
	 *   192.168.1.50
	 *   192.168.1.50:27015
	 *   localhost
	 *   localhost:27015
	 * </pre>
	 *
	 * @throws IllegalArgumentException if the input is empty or the port is invalid.
	 */
	public static ServerAddress parse(String input) {
		Objects.requireNonNull(input, "input");
		String text = input.trim();
		if (text.isEmpty()) {
			throw new IllegalArgumentException("empty server address");
		}

		// Bracketed IPv6 literal: [::1]:27015
		if (text.startsWith("[") && text.contains("]")) {
			int close = text.indexOf(']');
			String host = text.substring(1, close);
			int port = DEFAULT_PORT;
			if (close + 1 < text.length()) {
				if (text.charAt(close + 1) != ':') {
					throw new IllegalArgumentException("malformed IPv6 address: " + text);
				}
				port = parsePort(text.substring(close + 2), text);
			}
			if (host.isEmpty()) {
				throw new IllegalArgumentException("empty IPv6 address");
			}
			return new ServerAddress(host, port, close + 1 < text.length());
		}

		// Unbracketed IPv6 literal (two or more colons): the whole string is the host
		// and the default port is used. IPv6 with a custom port must use [addr]:port.
		int firstColon = text.indexOf(':');
		if (firstColon >= 0 && text.indexOf(':', firstColon + 1) >= 0) {
			return new ServerAddress(text, DEFAULT_PORT, false);
		}
		if (firstColon >= 0) {
			String hostPart = text.substring(0, firstColon);
			if (hostPart.isEmpty()) {
				throw new IllegalArgumentException("missing host in: " + text);
			}
			int port = parsePort(text.substring(firstColon + 1), text);
			return new ServerAddress(hostPart, port, true);
		}
		return new ServerAddress(text, DEFAULT_PORT, false);
	}

	private static int parsePort(String raw, String original) {
		try {
			int port = Integer.parseInt(raw.trim());
			if (port < 1 || port > 65535) {
				throw new NumberFormatException("port out of range");
			}
			return port;
		} catch (NumberFormatException e) {
			throw new IllegalArgumentException("invalid port in server address: " + original);
		}
	}

	public String host() {
		return host;
	}

	public int port() {
		return port;
	}

	/** True when the user typed an explicit port (an explicit port wins over DNS SRV records). */
	public boolean hasExplicitPort() {
		return explicitPort;
	}

	/** Returns a copy with the given port marked as explicit. */
	public ServerAddress withPort(int newPort) {
		if (newPort < 1 || newPort > 65535) {
			throw new IllegalArgumentException("port must be 1..65535");
		}
		return new ServerAddress(host, newPort, true);
	}

	/** The connection string players are expected to type. */
	public String toConnectionTarget() {
		return host + ":" + port;
	}

	@Override
	public boolean equals(Object o) {
		if (this == o) {
			return true;
		}
		if (!(o instanceof ServerAddress other)) {
			return false;
		}
		return port == other.port && host.equalsIgnoreCase(other.host);
	}

	@Override
	public int hashCode() {
		return Objects.hash(host.toLowerCase(), port);
	}

	@Override
	public String toString() {
		return host.contains(":") ? "[" + host + "]:" + port : host + ":" + port;
	}
}
