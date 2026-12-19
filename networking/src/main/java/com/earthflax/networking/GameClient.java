package com.earthflax.networking;

import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.protocol.PacketCodec;
import com.earthflax.common.protocol.Protocol;
import com.earthflax.common.protocol.ProtocolException;
import com.earthflax.common.security.CredentialStore;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * TCP game client for the earthflax protocol.
 *
 * <p>A background reader thread decodes incoming frames into a queue that the
 * game loop (or a test) drains with {@link #poll()} / {@link #drain()}. Writer
 * access is synchronized so the game thread and the keep-alive thread can send
 * safely. The client never decides authoritative state: it sends inputs and
 * requests, and renders whatever the server broadcasts.
 */
public final class GameClient implements Closeable {

	/** Thrown when a server refuses the handshake (banned, wrong password, full, ...). */
	public static final class ServerRejectException extends IOException {
		private final String code;

		public ServerRejectException(String code, String message) {
			super(message == null || message.isBlank() ? "server rejected the connection" : message);
			this.code = code == null ? "" : code;
		}

		public String code() {
			return code;
		}
	}

	private final LinkedBlockingQueue<Packet> inbox = new LinkedBlockingQueue<>();
	private final CredentialStore credentials;
	private final Object writeLock = new Object();

	private volatile Socket socket;
	private volatile DataOutputStream out;
	private volatile boolean connected;
	private volatile boolean closing = true;
	private volatile boolean kicked;
	private volatile String closeReason = "Not connected";
	private volatile long rttMs = -1;
	private volatile Packet.HelloOk hello;
	private volatile long connectedAtMs;
	private volatile Thread readerThread;
	private volatile Thread pingerThread;

	private ServerAddress address;
	private PlayerIdentity identity;
	private String password = "";
	private int timeoutMs = NetConnector.DEFAULT_TIMEOUT_MS;

	private GameClient(CredentialStore credentials) {
		this.credentials = credentials;
	}

	/**
	 * Connects, performs the HELLO handshake and returns a live client.
	 *
	 * @throws ServerRejectException when the server refuses the join
	 * @throws IOException           on DNS, connection, timeout or protocol errors
	 */
	public static GameClient connect(ServerAddress address, PlayerIdentity identity, String password,
		CredentialStore credentials, int timeoutMs) throws IOException {
		if (identity == null) {
			throw new IllegalArgumentException("identity is required");
		}
		GameClient client = new GameClient(credentials);
		client.address = address;
		client.identity = identity;
		client.password = password == null ? "" : password;
		client.timeoutMs = timeoutMs > 0 ? timeoutMs : NetConnector.DEFAULT_TIMEOUT_MS;
		client.open();
		return client;
	}

	private void open() throws IOException {
		closing = false;
		kicked = false;
		inbox.clear();
		NetConnector.Connection conn = NetConnector.open(address, timeoutMs);
		Socket s = conn.socket();
		boolean success = false;
		try {
			s.setSoTimeout(Math.max(1000, timeoutMs));
			DataInputStream in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
			DataOutputStream o = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));

			Packet.Hello helloPacket = new Packet.Hello(identity.playerId(), identity.username(), password,
				identity.avatar(), "", Protocol.VERSION);
			// The stored credential (if any) is keyed by the server fingerprint from HELLO_OK
			// and presented with AUTH_CREDENTIAL once the handshake succeeds.
			PacketCodec.writeFrame(o, helloPacket);
			Packet first = PacketCodec.readFrame(in);
			if (first instanceof Packet.HelloReject reject) {
				throw new ServerRejectException(reject.code(), reject.message());
			}
			if (!(first instanceof Packet.HelloOk ok)) {
				throw new IOException("unexpected handshake reply: " + (first == null ? "connection closed" : first.type()));
			}
			s.setSoTimeout(0);
			this.socket = s;
			this.out = o;
			this.hello = ok;
			this.connectedAtMs = System.currentTimeMillis();
			this.rttMs = -1;
			this.closeReason = "";
			this.connected = true;

			final InputStream input = in;
			Thread reader = new Thread(() -> readLoop(input), "earthflax-client-reader");
			reader.setDaemon(true);
			this.readerThread = reader;
			reader.start();

			// Deliver the handshake reply to the game loop first.
			inbox.offer(ok);

			// Present the signed credential for this server, if we have one.
			String token = credentials == null ? null : credentials.tokenFor(ok.serverFingerprint());
			if (token != null && !token.isBlank()) {
				send(new Packet.AuthCredential(token));
			}
			startPinger();
			success = true;
		} catch (ProtocolException e) {
			throw new IOException("server sent an invalid handshake: " + e.getMessage(), e);
		} finally {
			if (!success) {
				connected = false;
				closing = true;
				try {
					s.close();
				} catch (IOException ignored) {
					// ignore
				}
			}
		}
	}

	private void startPinger() {
		Thread pinger = new Thread(() -> {
			try {
				send(new Packet.Ping(System.nanoTime()));
				while (connected && !closing) {
					Thread.sleep(1500);
					if (!connected || closing) {
						break;
					}
					send(new Packet.Ping(System.nanoTime()));
				}
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		}, "earthflax-client-ping");
		pinger.setDaemon(true);
		this.pingerThread = pinger;
		pinger.start();
	}

	private void readLoop(InputStream input) {
		try {
			while (!closing) {
				Packet packet = PacketCodec.readFrame(input);
				if (packet == null) {
					connectionLost(kicked ? closeReason : "Server closed the connection");
					break;
				}
				if (packet instanceof Packet.Pong pong) {
					long rtt = (System.nanoTime() - pong.clientTimeNanos()) / 1_000_000L;
					rttMs = Math.max(0L, rtt);
				}
				if (packet instanceof Packet.Ping serverPing) {
					// Answer the server's keep-alive so it can measure round-trip time.
					send(new Packet.Pong(serverPing.clientTimeNanos(), System.currentTimeMillis()));
				}
				if (packet instanceof Packet.Kicked kick) {
					kicked = true;
					closeReason = "Kicked: " + kick.reason();
					inbox.offer(packet);
					connectionLost(closeReason);
					break;
				}
				inbox.offer(packet);
			}
		} catch (ProtocolException e) {
			connectionLost("Protocol error: " + e.getMessage());
		} catch (IOException e) {
			connectionLost("Connection lost: " + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
		}
	}

	private void connectionLost(String reason) {
		if (closing) {
			return;
		}
		closing = true;
		if (!kicked) {
			closeReason = reason;
		}
		connected = false;
		closeSocketQuietly();
	}

	/**
	 * Sends a packet to the server.
	 *
	 * @return true when it was written; false when the client is not connected or the write failed
	 */
	public boolean send(Packet packet) {
		DataOutputStream o = out;
		if (o == null || !connected) {
			return false;
		}
		synchronized (writeLock) {
			try {
				PacketCodec.writeFrame(o, packet);
				return true;
			} catch (IOException | RuntimeException e) {
				connectionLost("Send failed: " + e.getMessage());
				return false;
			}
		}
	}

	/** Drains and returns all packets received so far without blocking. */
	public List<Packet> drain() {
		List<Packet> list = new ArrayList<>();
		inbox.drainTo(list);
		return list;
	}

	/** Returns the next packet, or null when none is queued. */
	public Packet poll() {
		return inbox.poll();
	}

	/** Waits up to {@code timeoutMillis} for the next packet; null on timeout. */
	public Packet poll(long timeoutMillis) throws InterruptedException {
		return inbox.poll(timeoutMillis, TimeUnit.MILLISECONDS);
	}

	/**
	 * Closes the current connection and opens a fresh one using the same
	 * address, identity and password. The queue is cleared first, so the caller
	 * receives a new HELLO_OK, world state and snapshots.
	 */
	public void reconnect() throws IOException {
		closing = true;
		connected = false;
		closeSocketQuietly();
		joinQuietly(readerThread, 1000);
		joinQuietly(pingerThread, 500);
		open();
	}

	/** Cleanly disconnects: sends DISCONNECT and closes the socket. */
	@Override
	public void close() {
		boolean wasConnected = connected;
		closing = true;
		if (wasConnected) {
			send(new Packet.Disconnect("client quit"));
		}
		if (!kicked) {
			closeReason = "Disconnected";
		}
		connected = false;
		closeSocketQuietly();
		Thread p = pingerThread;
		if (p != null) {
			p.interrupt();
		}
	}

	private void closeSocketQuietly() {
		Socket s = socket;
		if (s != null) {
			try {
				s.close();
			} catch (IOException ignored) {
				// ignore
			}
		}
	}

	private static void joinQuietly(Thread thread, long millis) {
		if (thread == null) {
			return;
		}
		try {
			thread.join(millis);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	public UUID playerId() {
		Packet.HelloOk h = hello;
		return h == null ? identity.playerId() : h.playerId();
	}

	public Packet.HelloOk hello() {
		return hello;
	}

	public String username() {
		return identity.username();
	}

	public PlayerIdentity identity() {
		return identity;
	}

	public ServerAddress address() {
		return address;
	}

	public boolean isConnected() {
		return connected;
	}

	/** Human-readable reason for the last disconnect ("Kicked: ...", "Server closed the connection", ...). */
	public String closeReason() {
		return closeReason;
	}

	public boolean wasKicked() {
		return kicked;
	}

	public long rttMs() {
		return rttMs;
	}

	public long connectedAtMs() {
		return connectedAtMs;
	}
}
