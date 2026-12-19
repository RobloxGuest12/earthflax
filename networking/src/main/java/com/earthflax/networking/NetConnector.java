package com.earthflax.networking;

import com.earthflax.common.networking.ServerAddress;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.List;

/**
 * Opens a TCP connection to a server address, trying every resolved candidate
 * (SRV targets, IPv6/IPv4 addresses) within a bounded timeout.
 */
public final class NetConnector {

	public static final int DEFAULT_TIMEOUT_MS = 8000;

	private NetConnector() {
	}

	/** An open connection together with the candidate list that was used. */
	public record Connection(Socket socket, InetSocketAddress remote, List<DnsResolver.Target> targets) implements AutoCloseable {
		@Override
		public void close() {
			try {
				socket.close();
			} catch (IOException ignored) {
				// closing
			}
		}
	}

	/**
	 * Resolves {@code address} and connects to the first reachable target.
	 *
	 * @param timeoutMillis connect timeout applied per candidate
	 */
	public static Connection open(ServerAddress address, int timeoutMillis) throws IOException {
		int timeout = Math.max(250, timeoutMillis);
		List<DnsResolver.Target> targets = DnsResolver.resolve(address);
		IOException lastError = null;
		for (DnsResolver.Target target : targets) {
			Socket socket = new Socket();
			try {
				InetSocketAddress remote = new InetSocketAddress(target.address(), target.port());
				socket.connect(remote, timeout);
				socket.setTcpNoDelay(true);
				socket.setKeepAlive(true);
				return new Connection(socket, remote, targets);
			} catch (IOException e) {
				lastError = e;
				try {
					socket.close();
				} catch (IOException ignored) {
					// ignore
				}
			}
		}
		String reason = lastError == null ? "no route" : (lastError.getMessage() == null ? lastError.getClass().getSimpleName() : lastError.getMessage());
		throw new IOException("could not connect to " + address + " (" + reason + ")", lastError);
	}
}
