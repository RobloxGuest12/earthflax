package com.earthflax.networking;

import com.earthflax.common.protocol.Protocol;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Listens for LAN server announcements for a short window and returns the
 * servers found. Purely local: no internet access is used.
 */
public final class LanDiscovery {

	private LanDiscovery() {
	}

	public static List<ServerStatus> discover(Duration window) {
		return discover(Protocol.DISCOVERY_PORT, window);
	}

	public static List<ServerStatus> discover(int discoveryPort, Duration window) {
		Map<String, ServerStatus> byId = new LinkedHashMap<>();
		Map<String, Boolean> loopback = new LinkedHashMap<>();
		long deadline = System.nanoTime() + Math.max(1, window.toMillis()) * 1_000_000L;
		byte[] buffer = new byte[4096];

		try (DatagramSocket socket = new DatagramSocket(null)) {
			socket.setReuseAddress(true);
			socket.bind(new InetSocketAddress(discoveryPort));
			while (true) {
				long remainingMs = (deadline - System.nanoTime()) / 1_000_000L;
				if (remainingMs <= 0) {
					break;
				}
				socket.setSoTimeout((int) Math.min(remainingMs, 250));
				DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
				try {
					socket.receive(packet);
				} catch (SocketTimeoutException e) {
					continue;
				}
				String json = new String(packet.getData(), packet.getOffset(), packet.getLength(), StandardCharsets.UTF_8);
				LanAnnouncement a = LanAnnouncement.parse(json);
				if (a == null || packet.getAddress() == null) {
					continue;
				}
				String host = packet.getAddress().getHostAddress();
				if (host.startsWith("0:0:0:0:0:0:0:1") || host.equals("127.0.0.1")) {
					host = "127.0.0.1";
				}
				String key = a.id == null || a.id.isBlank() ? host + ":" + a.port + ":" + a.name : a.id;
				boolean isLoopback = host.equals("127.0.0.1");
				Boolean previousLoopback = loopback.get(key);
				if (previousLoopback == null || (previousLoopback && !isLoopback)) {
					byId.put(key, a.toStatus(host));
					loopback.put(key, isLoopback);
				}
			}
		} catch (IOException | RuntimeException e) {
			// Port busy or no network: return whatever was collected (possibly nothing).
		}
		List<ServerStatus> result = new ArrayList<>(byId.values());
		result.sort(Comparator.comparing(s -> s.name().toLowerCase()));
		return result;
	}
}
