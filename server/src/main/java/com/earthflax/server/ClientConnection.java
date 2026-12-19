package com.earthflax.server;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.physics.PlayerBody;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.protocol.PacketCodec;
import com.earthflax.common.world.SpawnPoint;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.Socket;
import java.util.Queue;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Server-side state for one TCP connection. Network threads only read frames
 * and append packets to {@link #inbox}; all game state is mutated exclusively
 * by the server tick thread.
 */
final class ClientConnection {

	final Socket socket;
	final DataInputStream in;
	final DataOutputStream out;
	final Object writeLock = new Object();
	final String remoteIp;
	final int remotePort;
	final long connectedAtMs;
	final Queue<Packet> inbox = new ConcurrentLinkedQueue<>();

	volatile long lastActivityMs;
	volatile boolean open = true;
	volatile boolean consumedHello;
	volatile boolean closedByServer;

	// Populated after a successful HELLO. Only touched by the tick thread.
	UUID playerId;
	String username;
	ServerRole role = ServerRole.PLAYER;
	AvatarConfig avatar = new AvatarConfig();
	boolean muted;
	boolean trusted;
	PlayerBody body = new PlayerBody();
	SpawnPoint respawnPoint = new SpawnPoint(0, 0, 0, 0);
	String checkpointName = "Spawn";
	volatile InputState input = new InputState(0, 0f, 0f, false, 0f, 0f);
	int lastInputSeq;
	long joinedAtMs;
	long lastChatAtMs;
	long lastBuildAtMs;
	volatile long rttMs = -1;

	ClientConnection(Socket socket) throws IOException {
		this.socket = socket;
		this.in = new DataInputStream(new java.io.BufferedInputStream(socket.getInputStream()));
		this.out = new DataOutputStream(new java.io.BufferedOutputStream(socket.getOutputStream()));
		this.remoteIp = socket.getInetAddress() == null ? "?" : socket.getInetAddress().getHostAddress();
		this.remotePort = socket.getPort();
		this.connectedAtMs = System.currentTimeMillis();
		this.lastActivityMs = connectedAtMs;
	}

	/** Thread-safe write of one frame. Returns false when the socket is broken. */
	boolean send(Packet packet) {
		synchronized (writeLock) {
			try {
				PacketCodec.writeFrame(out, packet);
				return true;
			} catch (IOException | RuntimeException e) {
				return false;
			}
		}
	}

	void close() {
		open = false;
		try {
			socket.close();
		} catch (IOException ignored) {
			// ignore
		}
	}

	PlayerSummary summary() {
		return new PlayerSummary(playerId, username, username, role, avatar, trusted);
	}

	PlayerState state() {
		int flags = (body.onGround ? PlayerState.FLAG_ON_GROUND : 0)
			| (Math.abs(body.vx) + Math.abs(body.vz) > 0.5f ? PlayerState.FLAG_MOVING : 0);
		return new PlayerState(playerId, body.x, body.y, body.z, body.yaw, body.pitch, flags);
	}

	/** Immutable latest input sample from the client. */
	record InputState(int seq, float moveX, float moveZ, boolean jump, float yaw, float pitch) {
	}
}
