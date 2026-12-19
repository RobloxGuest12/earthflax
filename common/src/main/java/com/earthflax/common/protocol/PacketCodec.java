package com.earthflax.common.protocol;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Binary framing and packet (de)serialization for the earthflax protocol.
 *
 * <p>Frame layout (big-endian):
 * <pre>
 *   int   MAGIC   0x45465831 ("EFX1")
 *   int   length  number of bytes that follow (1 + payload length)
 *   byte  typeId  {@link PacketType#id()}
 *   byte[length - 1] payload
 * </pre>
 * Every decoder validates lengths before allocating so a malformed or hostile
 * frame can never trigger an unbounded allocation.
 */
public final class PacketCodec {

	private static final int MAX_SMALL = 64;

	private PacketCodec() {
	}

	// ------------------------------------------------------------------
	// Framing
	// ------------------------------------------------------------------

	public static void writeFrame(OutputStream rawOut, Packet packet) throws IOException {
		byte[] body = encodeBody(packet);
		if (body.length + 1 > Protocol.MAX_FRAME_BYTES) {
			throw new IOException("packet too large: " + packet.type());
		}
		DataOutputStream out = rawOut instanceof DataOutputStream d ? d : new DataOutputStream(rawOut);
		out.writeInt(Protocol.MAGIC);
		out.writeInt(body.length + 1);
		out.writeByte(packet.type().id());
		out.write(body);
		out.flush();
	}

	/**
	 * Reads one frame from the stream.
	 *
	 * @return the decoded packet, or null when the stream ended cleanly at a frame boundary
	 * @throws ProtocolException when the frame is malformed or too large
	 */
	public static Packet readFrame(InputStream rawIn) throws IOException {
		DataInputStream in = rawIn instanceof DataInputStream d ? d : new DataInputStream(rawIn);
		int b0 = in.read();
		if (b0 == -1) {
			return null;
		}
		int b1 = in.read();
		int b2 = in.read();
		int b3 = in.read();
		if (b1 == -1 || b2 == -1 || b3 == -1) {
			throw new ProtocolException("truncated frame header");
		}
		int magic = (b0 << 24) | (b1 << 16) | (b2 << 8) | b3;
		if (magic != Protocol.MAGIC) {
			throw new ProtocolException("bad protocol magic");
		}
		int length;
		try {
			length = in.readInt();
		} catch (EOFException e) {
			throw new ProtocolException("truncated frame length");
		}
		if (length < 1 || length > Protocol.MAX_FRAME_BYTES) {
			throw new ProtocolException("invalid frame length: " + length);
		}
		byte[] data = new byte[length];
		try {
			in.readFully(data);
		} catch (EOFException e) {
			throw new ProtocolException("truncated frame payload");
		}
		int typeId = data[0] & 0xFF;
		PacketType type = PacketType.fromId(typeId);
		if (type == null) {
			throw new ProtocolException("unknown packet type: " + typeId);
		}
		byte[] payload = new byte[length - 1];
		System.arraycopy(data, 1, payload, 0, payload.length);
		return decodeBody(type, payload);
	}

	/** Encodes a complete frame (including magic and length) into a byte array. */
	public static byte[] encodeFrame(Packet packet) {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			writeFrame(bytes, packet);
			return bytes.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Decodes one complete frame from a byte array. Trailing bytes are rejected. */
	public static Packet decodeFrame(byte[] frame) throws ProtocolException {
		if (frame == null) {
			throw new ProtocolException("frame is null");
		}
		ByteArrayInputStream bytes = new ByteArrayInputStream(frame);
		Packet packet;
		try {
			packet = readFrame(bytes);
		} catch (ProtocolException e) {
			throw e;
		} catch (IOException e) {
			throw new ProtocolException("unreadable frame: " + e.getMessage(), e);
		}
		if (packet == null) {
			throw new ProtocolException("empty frame");
		}
		if (bytes.available() != 0) {
			throw new ProtocolException("trailing bytes after frame");
		}
		return packet;
	}

	// ------------------------------------------------------------------
	// Encoding
	// ------------------------------------------------------------------

	private interface BodyWriter {
		void write(DataOutputStream out) throws IOException;
	}

	private static byte[] body(BodyWriter writer) {
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream(64);
			DataOutputStream out = new DataOutputStream(bytes);
			writer.write(out);
			out.flush();
			return bytes.toByteArray();
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	/** Encodes only the payload (no type byte) of a packet. */
	public static byte[] encodeBody(Packet packet) {
		if (packet == null) {
			throw new IllegalArgumentException("packet is null");
		}
		return switch (packet) {
			case Packet.Hello p -> body(out -> {
				writeUuid(out, p.playerId());
				writeString(out, p.username(), 32);
				writeString(out, p.password(), 128);
				writeAvatar(out, p.avatar());
				writeBoundedString(out, p.credential(), Protocol.MAX_CREDENTIAL_BYTES);
				writeString(out, p.clientVersion(), 32);
			});
			case Packet.StatusRequest p -> new byte[0];
			case Packet.Ping p -> body(out -> out.writeLong(p.clientTimeNanos()));
			case Packet.Input p -> body(out -> {
				out.writeInt(p.seq());
				out.writeFloat(p.moveX());
				out.writeFloat(p.moveZ());
				out.writeBoolean(p.jump());
				out.writeFloat(p.yaw());
				out.writeFloat(p.pitch());
			});
			case Packet.Chat p -> body(out -> writeString(out, p.text(), Protocol.MAX_CHAT_CHARS));
			case Packet.PlaceBrick p -> body(out -> writeBrick(out, p.brick(), false));
			case Packet.UpdateBrick p -> body(out -> writeBrick(out, p.brick(), true));
			case Packet.DeleteBrick p -> body(out -> out.writeInt(p.brickId()));
			case Packet.Disconnect p -> body(out -> writeString(out, p.reason(), 128));
			case Packet.RequestWorld p -> new byte[0];
			case Packet.Respawn p -> new byte[0];
			case Packet.Report p -> body(out -> {
				writeString(out, p.targetUsername(), 32);
				writeString(out, p.reason(), Protocol.MAX_REASON_CHARS);
			});
			case Packet.PlayerListRequest p -> new byte[0];
			case Packet.AuthCredential p -> body(out -> writeBoundedString(out, p.token(), Protocol.MAX_CREDENTIAL_BYTES));
			case Packet.HelloOk p -> body(out -> {
				writeUuid(out, p.playerId());
				writeString(out, p.serverName(), 64);
				writeString(out, p.motd(), 160);
				writeString(out, p.worldName(), 64);
				out.writeInt(p.worldSize());
				writeString(out, p.gameMode(), 32);
				out.writeInt(p.tickRate());
				out.writeByte(p.role() == null ? ServerRole.PLAYER.ordinal() : p.role().ordinal());
				writeString(out, p.serverVersion(), 32);
				out.writeLong(p.serverTimeMs());
				writeString(out, p.serverFingerprint(), 64);
			});
			case Packet.HelloReject p -> body(out -> {
				writeString(out, p.code(), 32);
				writeString(out, p.message(), 256);
			});
			case Packet.StatusResponse p -> body(out -> {
				writeString(out, p.name(), 64);
				writeString(out, p.motd(), 160);
				writeString(out, p.description(), 256);
				out.writeInt(p.players());
				out.writeInt(p.maxPlayers());
				writeString(out, p.gameMode(), 32);
				out.writeBoolean(p.passwordRequired());
				writeString(out, p.serverVersion(), 32);
				writeString(out, p.worldName(), 64);
				out.writeInt(p.worldSize());
				out.writeLong(p.uptimeSeconds());
				out.writeBoolean(p.whitelistOnly());
			});
			case Packet.Pong p -> body(out -> {
				out.writeLong(p.clientTimeNanos());
				out.writeLong(p.serverTimeMs());
			});
			case Packet.Snapshot p -> body(out -> {
				out.writeInt(p.tick());
				out.writeInt(p.ackSeq());
				out.writeShort(p.players().size());
				for (PlayerState s : p.players()) {
					writeUuid(out, s.playerId());
					out.writeFloat(s.x());
					out.writeFloat(s.y());
					out.writeFloat(s.z());
					out.writeFloat(s.yaw());
					out.writeFloat(s.pitch());
					out.writeByte(s.flags());
				}
			});
			case Packet.PlayerJoin p -> body(out -> writeSummary(out, p.player()));
			case Packet.PlayerLeave p -> body(out -> {
				writeUuid(out, p.playerId());
				writeString(out, p.username(), 32);
				writeString(out, p.reason(), Protocol.MAX_REASON_CHARS);
			});
			case Packet.ChatMessage p -> body(out -> {
				writeUuid(out, p.sender());
				writeString(out, p.username(), 32);
				writeString(out, p.text(), Protocol.MAX_CHAT_CHARS * 2);
				out.writeByte(p.kind());
			});
			case Packet.WorldDataPacket p -> body(out -> {
				out.writeInt(p.revision());
				writeBoundedString(out, p.worldJson(), Protocol.MAX_WORLD_BYTES);
			});
			case Packet.BrickAdded p -> body(out -> {
				writeBrick(out, p.brick(), true);
				out.writeInt(p.revision());
			});
			case Packet.BrickUpdated p -> body(out -> {
				writeBrick(out, p.brick(), true);
				out.writeInt(p.revision());
			});
			case Packet.BrickRemoved p -> body(out -> {
				out.writeInt(p.brickId());
				out.writeInt(p.revision());
			});
			case Packet.RoleChanged p -> body(out -> {
				writeUuid(out, p.playerId());
				writeRole(out, p.role());
			});
			case Packet.Kicked p -> body(out -> writeString(out, p.reason(), Protocol.MAX_REASON_CHARS));
			case Packet.Credential p -> body(out -> writeBoundedString(out, p.token(), Protocol.MAX_CREDENTIAL_BYTES));
			case Packet.Error p -> body(out -> writeString(out, p.message(), 300));
			case Packet.PlayerTrusted p -> body(out -> {
				writeUuid(out, p.playerId());
				out.writeBoolean(p.trusted());
			});
			case Packet.WorldSaved p -> body(out -> {
				out.writeLong(p.timeMs());
				out.writeInt(p.bricks());
			});
			case Packet.PlayerList p -> body(out -> {
				out.writeShort(p.players().size());
				for (PlayerSummary s : p.players()) {
					writeSummary(out, s);
				}
			});
			case Packet.GameState p -> body(out -> writeBoundedString(out, p.json(), 64 * 1024));
		};
	}

	// ------------------------------------------------------------------
	// Decoding
	// ------------------------------------------------------------------

	/** Decodes a packet payload for the given type. */
	public static Packet decodeBody(PacketType type, byte[] payload) throws ProtocolException {
		if (type == null) {
			throw new ProtocolException("packet type is null");
		}
		if (payload == null) {
			throw new ProtocolException("payload is null");
		}
		DataInputStream in = new DataInputStream(new ByteArrayInputStream(payload));
		try {
			Packet packet = switch (type) {
				case HELLO -> new Packet.Hello(readUuid(in), readString(in, 32), readString(in, 128),
					readAvatar(in), readBoundedString(in, Protocol.MAX_CREDENTIAL_BYTES), readString(in, 32));
				case STATUS_REQUEST -> new Packet.StatusRequest();
				case PING -> new Packet.Ping(in.readLong());
				case INPUT -> new Packet.Input(in.readInt(), readFinite(in), readFinite(in), in.readBoolean(),
					readFinite(in), readFinite(in));
				case CHAT -> new Packet.Chat(readString(in, Protocol.MAX_CHAT_CHARS));
				case PLACE_BRICK -> new Packet.PlaceBrick(readBrick(in, false));
				case UPDATE_BRICK -> new Packet.UpdateBrick(readBrick(in, true));
				case DELETE_BRICK -> new Packet.DeleteBrick(in.readInt());
				case DISCONNECT -> new Packet.Disconnect(readString(in, 128));
				case REQUEST_WORLD -> new Packet.RequestWorld();
				case RESPAWN -> new Packet.Respawn();
				case REPORT -> new Packet.Report(readString(in, 32), readString(in, Protocol.MAX_REASON_CHARS));
				case PLAYER_LIST_REQUEST -> new Packet.PlayerListRequest();
				case AUTH_CREDENTIAL -> new Packet.AuthCredential(readBoundedString(in, Protocol.MAX_CREDENTIAL_BYTES));
				case HELLO_OK -> new Packet.HelloOk(readUuid(in), readString(in, 64), readString(in, 160),
					readString(in, 64), in.readInt(), readString(in, 32), in.readInt(), readRole(in),
					readString(in, 32), in.readLong(), readString(in, 64));
				case HELLO_REJECT -> new Packet.HelloReject(readString(in, 32), readString(in, 256));
				case STATUS_RESPONSE -> new Packet.StatusResponse(readString(in, 64), readString(in, 160),
					readString(in, 256), in.readInt(), in.readInt(), readString(in, 32), in.readBoolean(),
					readString(in, 32), readString(in, 64), in.readInt(), in.readLong(), in.readBoolean());
				case PONG -> new Packet.Pong(in.readLong(), in.readLong());
				case SNAPSHOT -> {
					int tick = in.readInt();
					int ack = in.readInt();
					int count = in.readUnsignedShort();
					if (count > Protocol.MAX_PLAYERS_IN_LIST) {
						throw new ProtocolException("snapshot player count out of range: " + count);
					}
					List<PlayerState> players = new ArrayList<>(count);
					for (int i = 0; i < count; i++) {
						players.add(new PlayerState(readUuid(in), readFinite(in), readFinite(in), readFinite(in),
							readFinite(in), readFinite(in), in.readUnsignedByte()));
					}
					yield new Packet.Snapshot(tick, ack, players);
				}
				case PLAYER_JOIN -> new Packet.PlayerJoin(readSummary(in));
				case PLAYER_LEAVE -> new Packet.PlayerLeave(readUuid(in), readString(in, 32),
					readString(in, Protocol.MAX_REASON_CHARS));
				case CHAT_MESSAGE -> new Packet.ChatMessage(readUuid(in), readString(in, 32),
					readString(in, Protocol.MAX_CHAT_CHARS * 2), in.readUnsignedByte());
				case WORLD_DATA -> new Packet.WorldDataPacket(in.readInt(),
					readBoundedString(in, Protocol.MAX_WORLD_BYTES));
				case BRICK_ADDED -> new Packet.BrickAdded(readBrick(in, true), in.readInt());
				case BRICK_UPDATED -> new Packet.BrickUpdated(readBrick(in, true), in.readInt());
				case BRICK_REMOVED -> new Packet.BrickRemoved(in.readInt(), in.readInt());
				case ROLE_CHANGED -> new Packet.RoleChanged(readUuid(in), readRole(in));
				case KICKED -> new Packet.Kicked(readString(in, Protocol.MAX_REASON_CHARS));
				case CREDENTIAL -> new Packet.Credential(readBoundedString(in, Protocol.MAX_CREDENTIAL_BYTES));
				case ERROR -> new Packet.Error(readString(in, 300));
				case PLAYER_TRUSTED -> new Packet.PlayerTrusted(readUuid(in), in.readBoolean());
				case WORLD_SAVED -> new Packet.WorldSaved(in.readLong(), in.readInt());
				case PLAYER_LIST -> {
					int count = in.readUnsignedShort();
					if (count > Protocol.MAX_PLAYERS_IN_LIST) {
						throw new ProtocolException("player list count out of range: " + count);
					}
					List<PlayerSummary> players = new ArrayList<>(count);
					for (int i = 0; i < count; i++) {
						players.add(readSummary(in));
					}
					yield new Packet.PlayerList(players);
				}
				case GAME_STATE -> new Packet.GameState(readBoundedString(in, 64 * 1024));
			};
			if (in.available() > 0) {
				throw new ProtocolException("trailing bytes in " + type + " payload");
			}
			return packet;
		} catch (ProtocolException e) {
			throw e;
		} catch (IOException | RuntimeException e) {
			throw new ProtocolException("malformed " + type + " packet: " + e.getMessage(), e);
		}
	}

	// ------------------------------------------------------------------
	// Field helpers
	// ------------------------------------------------------------------

	private static void writeUuid(DataOutputStream out, UUID uuid) throws IOException {
		UUID u = uuid == null ? new UUID(0L, 0L) : uuid;
		out.writeLong(u.getMostSignificantBits());
		out.writeLong(u.getLeastSignificantBits());
	}

	private static UUID readUuid(DataInputStream in) throws IOException {
		return new UUID(in.readLong(), in.readLong());
	}

	private static void writeRole(DataOutputStream out, ServerRole role) throws IOException {
		out.writeByte(role == null ? ServerRole.PLAYER.ordinal() : role.ordinal());
	}

	private static ServerRole readRole(DataInputStream in) throws IOException {
		int ordinal = in.readUnsignedByte();
		ServerRole[] values = ServerRole.values();
		if (ordinal >= values.length) {
			throw new ProtocolException("unknown role: " + ordinal);
		}
		return values[ordinal];
	}

	/** Writes a string capped at {@code maxChars * 4} UTF-8 bytes. */
	private static void writeString(DataOutputStream out, String value, int maxChars) throws IOException {
		String v = value == null ? "" : value;
		byte[] bytes = v.getBytes(StandardCharsets.UTF_8);
		if (bytes.length > maxChars * 4) {
			throw new IOException("string too long (" + bytes.length + " bytes)");
		}
		out.writeInt(bytes.length);
		out.write(bytes);
	}

	private static String readString(DataInputStream in, int maxChars) throws IOException {
		long limit = (long) maxChars * 4L;
		int length = in.readInt();
		if (length < 0 || length > limit) {
			throw new ProtocolException("string length out of range: " + length);
		}
		byte[] bytes = new byte[length];
		in.readFully(bytes);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static void writeBoundedString(DataOutputStream out, String value, int maxBytes) throws IOException {
		String v = value == null ? "" : value;
		byte[] bytes = v.getBytes(StandardCharsets.UTF_8);
		if (bytes.length > maxBytes) {
			throw new IOException("string too long (" + bytes.length + " bytes)");
		}
		out.writeInt(bytes.length);
		out.write(bytes);
	}

	private static String readBoundedString(DataInputStream in, int maxBytes) throws IOException {
		int length = in.readInt();
		if (length < 0 || length > maxBytes) {
			throw new ProtocolException("string length out of range: " + length);
		}
		byte[] bytes = new byte[length];
		in.readFully(bytes);
		return new String(bytes, StandardCharsets.UTF_8);
	}

	private static float readFinite(DataInputStream in) throws IOException {
		float v = in.readFloat();
		if (!Float.isFinite(v)) {
			throw new ProtocolException("non-finite float");
		}
		return v;
	}

	private static void writeAvatar(DataOutputStream out, AvatarConfig avatar) throws IOException {
		AvatarConfig a = avatar == null ? new AvatarConfig() : avatar.sanitized();
		writeString(out, a.head(), 6);
		writeString(out, a.torso(), 6);
		writeString(out, a.arms(), 6);
		writeString(out, a.legs(), 6);
		writeString(out, a.face(), 12);
		writeString(out, a.shirt(), 12);
		writeString(out, a.pants(), 12);
		writeString(out, a.hat(), 12);
		writeString(out, a.accessory(), 12);
	}

	private static AvatarConfig readAvatar(DataInputStream in) throws IOException {
		String head = readString(in, 6);
		String torso = readString(in, 6);
		String arms = readString(in, 6);
		String legs = readString(in, 6);
		String face = readString(in, 12);
		String shirt = readString(in, 12);
		String pants = readString(in, 12);
		String hat = readString(in, 12);
		String accessory = readString(in, 12);
		AvatarConfig a = new AvatarConfig();
		try {
			a.setHead(head);
			a.setTorso(torso);
			a.setArms(arms);
			a.setLegs(legs);
		} catch (IllegalArgumentException e) {
			throw new ProtocolException("invalid avatar color");
		}
		a.setFace(face);
		a.setShirt(shirt);
		a.setPants(pants);
		a.setHat(hat);
		a.setAccessory(accessory);
		return a;
	}

	private static void writeBrick(DataOutputStream out, Brick brick, boolean includeId) throws IOException {
		if (brick == null) {
			throw new IOException("brick is null");
		}
		if (includeId) {
			out.writeInt(brick.id());
		}
		out.writeFloat(brick.x());
		out.writeFloat(brick.y());
		out.writeFloat(brick.z());
		out.writeFloat(brick.sx());
		out.writeFloat(brick.sy());
		out.writeFloat(brick.sz());
		out.writeByte(brick.rotation());
		out.writeInt(brick.color());
		out.writeByte(brick.material().id());
	}

	private static Brick readBrick(DataInputStream in, boolean includeId) throws IOException {
		int id = includeId ? in.readInt() : 0;
		float x = readFinite(in);
		float y = readFinite(in);
		float z = readFinite(in);
		float sx = readFinite(in);
		float sy = readFinite(in);
		float sz = readFinite(in);
		int rotation = in.readUnsignedByte();
		int color = in.readInt();
		int materialId = in.readUnsignedByte();
		return new Brick(id, x, y, z, sx, sy, sz, rotation & 3, color, Material.fromId(materialId));
	}

	private static void writeSummary(DataOutputStream out, PlayerSummary s) throws IOException {
		writeUuid(out, s.playerId());
		writeString(out, s.username(), 32);
		writeString(out, s.displayName(), 64);
		writeRole(out, s.role());
		writeAvatar(out, s.avatar());
		out.writeBoolean(s.trusted());
	}

	private static PlayerSummary readSummary(DataInputStream in) throws IOException {
		UUID id = readUuid(in);
		String username = readString(in, 32);
		String displayName = readString(in, 64);
		ServerRole role = readRole(in);
		AvatarConfig avatar = readAvatar(in);
		boolean trusted = in.readBoolean();
		return new PlayerSummary(id, username, displayName, role, avatar, trusted);
	}

	/** Small helper used by tests: encodes arbitrary bytes as a frame with the given type id. */
	public static byte[] rawFrame(int typeId, byte[] payload) {
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		DataOutputStream out = new DataOutputStream(bytes);
		try {
			out.writeInt(Protocol.MAGIC);
			out.writeInt(1 + payload.length);
			out.writeByte(typeId);
			out.write(payload);
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
		return bytes.toByteArray();
	}

	static {
		// Guard against accidentally reusing ids while editing the protocol.
		java.util.Set<Integer> seen = new java.util.HashSet<>();
		for (PacketType t : PacketType.values()) {
			if (!seen.add(t.id())) {
				throw new ExceptionInInitializerError("duplicate packet type id " + t.id());
			}
			if (t.id() > 127 || t.id() < 1) {
				throw new ExceptionInInitializerError("packet type id out of range: " + t.id());
			}
		}
	}
}
