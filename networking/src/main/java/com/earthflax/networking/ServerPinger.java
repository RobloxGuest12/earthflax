package com.earthflax.networking;

import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.protocol.Packet;
import com.earthflax.common.protocol.PacketCodec;
import com.earthflax.common.protocol.ProtocolException;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;

/**
 * Queries a server's public status over the earthflax game protocol (never
 * HTTP). Used by the server browser, favorites refresh and connection checks.
 */
public final class ServerPinger {

	private ServerPinger() {
	}

	/**
	 * Sends STATUS_REQUEST and returns the parsed status.
	 *
	 * @throws IOException when the host cannot be resolved, the connection fails,
	 *                     times out, or the peer does not speak the earthflax protocol
	 */
	public static ServerStatus ping(ServerAddress address, int timeoutMillis, String source) throws IOException {
		try (NetConnector.Connection connection = NetConnector.open(address, timeoutMillis)) {
			Socket socket = connection.socket();
			socket.setSoTimeout(Math.max(500, timeoutMillis));
			long start = System.nanoTime();
			OutputStream out = new BufferedOutputStream(socket.getOutputStream());
			InputStream in = new BufferedInputStream(socket.getInputStream());
			PacketCodec.writeFrame(out, new Packet.StatusRequest());
			Packet reply = PacketCodec.readFrame(in);
			int ping = (int) Math.max(0L, (System.nanoTime() - start) / 1_000_000L);
			if (!(reply instanceof Packet.StatusResponse r)) {
				throw new IOException("unexpected reply from server: " + (reply == null ? "closed" : reply.type()));
			}
			String resolved = connection.remote().getAddress().getHostAddress() + ":" + connection.remote().getPort();
			return new ServerStatus(r.name(), r.description(), r.motd(), address.toConnectionTarget(), resolved,
				r.players(), r.maxPlayers(), r.gameMode(), r.serverVersion(), r.worldName(), r.worldSize(),
				r.passwordRequired(), r.whitelistOnly(), r.uptimeSeconds(), ping, true, source);
		} catch (ProtocolException e) {
			throw new IOException("not an earthflax server (" + e.getMessage() + ")", e);
		}
	}

	public static ServerStatus ping(ServerAddress address, int timeoutMillis) throws IOException {
		return ping(address, timeoutMillis, "direct");
	}
}
