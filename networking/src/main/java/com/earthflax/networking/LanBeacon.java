package com.earthflax.networking;

import com.earthflax.common.protocol.Protocol;

import java.io.Closeable;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

/**
 * Periodically broadcasts a server's presence on the local network so earthflax
 * clients can discover LAN servers without any central directory. The beacon
 * only sends datagrams; it never opens or changes firewall rules.
 */
public final class LanBeacon implements Closeable {

	private static final long INTERVAL_MILLIS = 1200;

	private final int discoveryPort;
	private final Supplier<LanAnnouncement> announcement;
	private final DatagramSocket socket;
	private volatile boolean running;
	private Thread thread;

	public LanBeacon(Supplier<LanAnnouncement> announcement) throws SocketException {
		this(Protocol.DISCOVERY_PORT, announcement);
	}

	public LanBeacon(int discoveryPort, Supplier<LanAnnouncement> announcement) throws SocketException {
		this.discoveryPort = discoveryPort;
		this.announcement = announcement;
		this.socket = new DatagramSocket();
		this.socket.setBroadcast(true);
	}

	public synchronized void start() {
		if (running) {
			return;
		}
		running = true;
		thread = new Thread(() -> {
			while (running) {
				sendOnce();
				try {
					Thread.sleep(INTERVAL_MILLIS);
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
					break;
				}
			}
		}, "earthflax-lan-beacon");
		thread.setDaemon(true);
		thread.start();
	}

	/** Sends one announcement to loopback, every interface broadcast address and 255.255.255.255. */
	public void sendOnce() {
		LanAnnouncement a;
		try {
			a = announcement.get();
		} catch (RuntimeException e) {
			return;
		}
		if (a == null) {
			return;
		}
		byte[] data = a.toJson().getBytes(StandardCharsets.UTF_8);
		for (InetAddress target : broadcastTargets()) {
			try {
				socket.send(new DatagramPacket(data, data.length, target, discoveryPort));
			} catch (IOException | RuntimeException ignored) {
				// Some interfaces refuse broadcast; try the others.
			}
		}
	}

	static List<InetAddress> broadcastTargets() {
		List<InetAddress> targets = new ArrayList<>();
		try {
			targets.add(InetAddress.getByName("255.255.255.255"));
		} catch (IOException ignored) {
			// ignore
		}
		try {
			targets.add(InetAddress.getByName("127.0.0.1"));
		} catch (IOException ignored) {
			// ignore
		}
		try {
			for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
				if (!nif.isUp() || nif.isLoopback()) {
					continue;
				}
				for (InterfaceAddress ia : nif.getInterfaceAddresses()) {
					InetAddress broadcast = ia.getBroadcast();
					if (broadcast != null && !targets.contains(broadcast)) {
						targets.add(broadcast);
					}
				}
			}
		} catch (SocketException | RuntimeException ignored) {
			// ignore
		}
		return targets;
	}

	@Override
	public synchronized void close() {
		running = false;
		if (thread != null) {
			thread.interrupt();
			thread = null;
		}
		socket.close();
	}
}
