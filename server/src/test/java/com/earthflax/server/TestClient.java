package com.earthflax.server;

import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.security.CredentialStore;
import com.earthflax.networking.GameClient;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Test harness around {@link GameClient} that retains every packet received. */
final class TestClient implements AutoCloseable {

	final GameClient client;
	final List<Packet> received = new ArrayList<>();

	private TestClient(GameClient client) {
		this.client = client;
	}

	static TestClient connect(int port, PlayerIdentity identity, String password, CredentialStore credentials) throws IOException {
		GameClient c = GameClient.connect(ServerAddress.parse("127.0.0.1:" + port), identity, password, credentials, 5000);
		TestClient tc = new TestClient(c);
		tc.pump();
		return tc;
	}

	static TestClient connect(int port, PlayerIdentity identity) throws IOException {
		return connect(port, identity, "", null);
	}

	void pump() {
		received.addAll(client.drain());
	}

	/** Waits until a received packet matches, collecting packets the whole time. */
	@SuppressWarnings("unchecked")
	<T extends Packet> T await(Class<T> type, Predicate<T> filter, long timeoutMs) throws InterruptedException {
		long deadline = System.currentTimeMillis() + timeoutMs;
		while (true) {
			pump();
			for (Packet p : received) {
				if (type.isInstance(p) && filter.test((T) p)) {
					return (T) p;
				}
			}
			if (System.currentTimeMillis() > deadline) {
				return null;
			}
			Packet next = client.poll(20);
			if (next != null) {
				received.add(next);
			}
		}
	}

	<T extends Packet> T await(Class<T> type, long timeoutMs) throws InterruptedException {
		return await(type, p -> true, timeoutMs);
	}

	boolean send(Packet packet) {
		return client.send(packet);
	}

	@Override
	public void close() {
		client.close();
	}
}
