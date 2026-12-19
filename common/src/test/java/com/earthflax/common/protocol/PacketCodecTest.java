package com.earthflax.common.protocol;

import com.earthflax.common.identity.AvatarConfig;
import com.earthflax.common.player.PlayerState;
import com.earthflax.common.player.PlayerSummary;
import com.earthflax.common.player.ServerRole;
import com.earthflax.common.world.Brick;
import com.earthflax.common.world.Material;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PacketCodecTest {

	private static void roundTrip(Packet packet) throws ProtocolException {
		byte[] frame = PacketCodec.encodeFrame(packet);
		Packet decoded = PacketCodec.decodeFrame(frame);
		assertEquals(packet, decoded, "round trip of " + packet.type());
		// streaming API as well
		try {
			PacketCodec.writeFrame(new ByteArrayOutputStream(), packet);
		} catch (java.io.IOException e) {
			fail(e);
		}
	}

	@Test
	void everyPacketTypeRoundTrips() throws ProtocolException {
		UUID id = UUID.randomUUID();
		AvatarConfig avatar = new AvatarConfig();
		avatar.setHead("112233");
		avatar.setFace("cool");
		avatar.setHat("crown");
		PlayerSummary summary = new PlayerSummary(id, "Alex", "Alex the Great", ServerRole.MODERATOR, avatar, true);
		Brick brick = new Brick(7, 1.5f, 2.5f, -3.5f, 4f, 2f, 6f, 3, 0xABCDEF, Material.METAL);

		roundTrip(new Packet.Hello(id, "Alex", "secret", avatar, "efxc1.token.sig", "0.1.0"));
		roundTrip(new Packet.StatusRequest());
		roundTrip(new Packet.Ping(123456789L));
		roundTrip(new Packet.Input(42, 0.5f, -0.5f, true, 91.5f, -12f));
		roundTrip(new Packet.Chat("hello world"));
		roundTrip(new Packet.PlaceBrick(brick.withId(0)));
		roundTrip(new Packet.UpdateBrick(brick));
		roundTrip(new Packet.DeleteBrick(7));
		roundTrip(new Packet.Disconnect("bye"));
		roundTrip(new Packet.RequestWorld());
		roundTrip(new Packet.Respawn());
		roundTrip(new Packet.Report("Troll", "griefing"));
		roundTrip(new Packet.PlayerListRequest());
		roundTrip(new Packet.AuthCredential("efxc1.payload.signature"));
		roundTrip(new Packet.HelloOk(id, "My Server", "Welcome!", "baseplate", 128, "sandbox", 20,
			ServerRole.ADMINISTRATOR, "0.1.0", 1700000000000L, "0123456789abcdef0123456789abcdef"));
		roundTrip(new Packet.HelloReject(Protocol.REJECT_PASSWORD, "Wrong password"));
		roundTrip(new Packet.StatusResponse("My Server", "hi", "desc", 3, 20, "obby", true, "0.1.0",
			"baseplate", 128, 3600L, true));
		roundTrip(new Packet.Pong(99L, 12345L));
		roundTrip(new Packet.Snapshot(10, 20, List.of(new PlayerState(id, 1, 2, 3, 45, 10, 3))));
		roundTrip(new Packet.PlayerJoin(summary));
		roundTrip(new Packet.PlayerLeave(id, "Alex", "left"));
		roundTrip(new Packet.ChatMessage(id, "Alex", "hey", Packet.ChatMessage.KIND_PLAYER));
		roundTrip(new Packet.WorldDataPacket(5, "{\"format\":\"efworld\",\"name\":\"x\"}"));
		roundTrip(new Packet.BrickAdded(brick, 6));
		roundTrip(new Packet.BrickUpdated(brick, 7));
		roundTrip(new Packet.BrickRemoved(7, 8));
		roundTrip(new Packet.RoleChanged(id, ServerRole.GUEST));
		roundTrip(new Packet.Kicked("kicked for testing"));
		roundTrip(new Packet.Credential("efxc1.payload.signature"));
		roundTrip(new Packet.Error("something went wrong"));
		roundTrip(new Packet.PlayerTrusted(id, true));
		roundTrip(new Packet.WorldSaved(123L, 55));
		roundTrip(new Packet.PlayerList(List.of(summary)));
		roundTrip(new Packet.GameState("{\"score\":10}"));
	}

	@Test
	void frameStartsWithMagic() {
		byte[] frame = PacketCodec.encodeFrame(new Packet.Ping(1L));
		assertEquals(0x45, frame[0]);
		assertEquals('E', frame[0]);
		assertEquals('F', frame[1]);
		assertEquals('X', frame[2]);
		assertEquals('1', frame[3]);
	}

	@Test
	void malformedFramesAreRejected() {
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(null));
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(new byte[0]));

		byte[] good = PacketCodec.encodeFrame(new Packet.Ping(5L));
		byte[] badMagic = good.clone();
		badMagic[0] = 0;
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(badMagic));

		byte[] huge = good.clone();
		huge[4] = 0x7F; // enormous length
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(huge));

		byte[] negative = good.clone();
		negative[4] = (byte) 0xFF;
		negative[5] = (byte) 0xFF;
		negative[6] = (byte) 0xFF;
		negative[7] = (byte) 0xFF;
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(negative));

		byte[] unknownType = PacketCodec.rawFrame(111, new byte[0]);
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(unknownType));

		byte[] truncated = new byte[good.length - 2];
		System.arraycopy(good, 0, truncated, 0, truncated.length);
		// fix the declared length so the header is consistent but the payload is short
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(truncated));

		byte[] trailing = PacketCodec.rawFrame(PacketType.PING.id(), new byte[9]);
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(trailing));

		byte[] shortPing = PacketCodec.rawFrame(PacketType.PING.id(), new byte[4]);
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(shortPing));
	}

	@Test
	void nonFiniteFloatsAreRejected() {
		byte[] payload = new byte[4];
		java.nio.ByteBuffer.wrap(payload).putFloat(Float.NaN);
		byte[] frame = PacketCodec.rawFrame(PacketType.PING.id() + 0, payload);
		// PING is a long, 4 bytes payload -> malformed
		assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(frame));

		// Input with NaN moveX
		try {
			ByteArrayOutputStream bytes = new ByteArrayOutputStream();
			java.io.DataOutputStream out = new java.io.DataOutputStream(bytes);
			out.writeInt(1);
			out.writeFloat(Float.NaN);
			out.writeFloat(0);
			out.writeBoolean(false);
			out.writeFloat(0);
			out.writeFloat(0);
			byte[] input = PacketCodec.rawFrame(PacketType.INPUT.id(), bytes.toByteArray());
			assertThrows(ProtocolException.class, () -> PacketCodec.decodeFrame(input));
		} catch (java.io.IOException e) {
			fail(e);
		}
	}

	@Test
	void cleanEndOfStreamReturnsNull() throws java.io.IOException {
		assertNull(PacketCodec.readFrame(new ByteArrayInputStream(new byte[0])));
	}
}
