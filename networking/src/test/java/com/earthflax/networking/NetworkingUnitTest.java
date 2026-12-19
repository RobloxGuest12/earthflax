package com.earthflax.networking;

import com.earthflax.common.networking.ServerAddress;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NetworkingUnitTest {

	@Test
	void serverAddressTracksExplicitPorts() {
		assertFalse(ServerAddress.parse("play.example.com").hasExplicitPort());
		assertEquals(27015, ServerAddress.parse("play.example.com").port());
		assertTrue(ServerAddress.parse("play.example.com:27020").hasExplicitPort());
		assertEquals(27020, ServerAddress.parse("play.example.com:27020").port());
		assertFalse(ServerAddress.parse("[::1]").hasExplicitPort());
		assertTrue(ServerAddress.parse("[::1]:27020").hasExplicitPort());
		assertEquals("::1", ServerAddress.parse("[::1]:27020").host());
		assertEquals(27020, ServerAddress.parse("[::1]:27020").withPort(27020).port());
		assertEquals("play.example.com:27100", ServerAddress.parse("play.example.com").withPort(27100).toConnectionTarget());
		assertThrows(IllegalArgumentException.class, () -> ServerAddress.parse("play.example.com").withPort(0));
	}

	@Test
	void ipLiteralDetection() {
		assertTrue(DnsResolver.isIpLiteral("127.0.0.1"));
		assertTrue(DnsResolver.isIpLiteral("::1"));
		assertTrue(DnsResolver.isIpLiteral("2001:db8::1"));
		assertTrue(DnsResolver.isIpLiteral("::ffff:192.168.0.1"));
		assertFalse(DnsResolver.isIpLiteral("play.example.com"));
		assertFalse(DnsResolver.isIpLiteral("localhost"));
		assertFalse(DnsResolver.isIpLiteral(""));
		assertFalse(DnsResolver.isIpLiteral(null));
	}

	@Test
	void srvRecordsAreParsedFilteredAndSorted() {
		List<String> raw = new ArrayList<>(List.of(
			"20 5 27016 backup.example.com.",
			"10 10 27020 play2.example.com.",
			"10 50 27015 play1.example.com.",
			"not a record",
			"10 1 0 zero-port.example.com.",
			"15 1 27015 .",
			"x y z w"));
		List<DnsResolver.SrvRecord> records = DnsResolver.parseSrvRecords(raw);
		assertEquals(3, records.size());
		assertEquals("play1.example.com", records.get(0).target());
		assertEquals(27015, records.get(0).port());
		assertEquals("play2.example.com", records.get(1).target());
		assertEquals("backup.example.com", records.get(2).target());
		assertTrue(DnsResolver.parseSrvRecords(List.of()).isEmpty());
		assertTrue(DnsResolver.parseSrvRecords(java.util.Arrays.asList((String) null, "")).isEmpty());
	}

	@Test
	void resolvingLocalhostAndAddress() throws Exception {
		List<DnsResolver.Target> targets = DnsResolver.resolve(ServerAddress.parse("127.0.0.1:27015"));
		assertEquals(1, targets.size());
		assertEquals(27015, targets.get(0).port());
		assertFalse(targets.get(0).fromSrv());
		assertEquals("127.0.0.1", targets.get(0).address().getHostAddress());

		List<DnsResolver.Target> local = DnsResolver.resolve(ServerAddress.parse("localhost:27015"));
		assertFalse(local.isEmpty());
		assertTrue(local.stream().allMatch(t -> t.port() == 27015));
	}

	@Test
	void lanAnnouncementValidatesInput() {
		LanAnnouncement a = new LanAnnouncement();
		a.id = "run1:27015";
		a.name = "LAN Party";
		a.port = 27015;
		a.players = 2;
		a.maxPlayers = 16;
		a.gameMode = "obby";
		String json = a.toJson();
		LanAnnouncement parsed = LanAnnouncement.parse(json);
		assertNotNull(parsed);
		assertEquals("LAN Party", parsed.name);
		assertEquals(16, parsed.maxPlayers);

		ServerStatus status = parsed.toStatus("192.168.1.20");
		assertEquals("192.168.1.20:27015", status.address());
		assertTrue(status.online());
		assertEquals("lan", status.source());
		assertEquals("192.168.1.20:27015", parsed.toStatus("192.168.1.20").address());
		assertEquals("[fe80::1]:27015", parsed.toStatus("fe80::1").address());

		assertNull(LanAnnouncement.parse(null));
		assertNull(LanAnnouncement.parse("not json"));
		assertNull(LanAnnouncement.parse("{\"efx\":99,\"name\":\"x\",\"port\":27015}"));
		assertNull(LanAnnouncement.parse("{\"efx\":1,\"name\":\"x\",\"port\":0}"));
		assertNull(LanAnnouncement.parse("{\"efx\":1,\"name\":\"x\",\"port\":99999}"));
		assertNull(LanAnnouncement.parse("{\"efx\":1,\"port\":27015}"));
		assertNull(LanAnnouncement.parse("{\"efx\":1,\"name\":\"" + "a".repeat(5000) + "\",\"port\":27015}"));
	}

	@Test
	void lanBeaconIsDiscoveredLocally() throws Exception {
		LanAnnouncement a = new LanAnnouncement();
		a.id = "test-run:" + System.nanoTime();
		a.name = "Local Test Server";
		a.port = 27015;
		a.maxPlayers = 8;
		a.gameMode = "sandbox";
		int port = 28000 + (int) (System.nanoTime() % 1000);
		try (LanBeacon beacon = new LanBeacon(port, () -> a)) {
			beacon.start();
			List<ServerStatus> found = List.of();
			long deadline = System.currentTimeMillis() + 4000;
			while (System.currentTimeMillis() < deadline) {
				found = LanDiscovery.discover(port, Duration.ofMillis(700));
				if (!found.isEmpty()) {
					break;
				}
			}
			assertFalse(found.isEmpty(), "beacon should be visible via loopback");
			ServerStatus s = found.stream().filter(x -> x.name().equals("Local Test Server")).findFirst().orElseThrow();
			assertEquals(27015, Integer.parseInt(s.address().substring(s.address().lastIndexOf(':') + 1)));
			assertEquals("sandbox", s.gameMode());
			// The announcement can arrive via loopback or any local interface; both are this machine.
			assertTrue(s.address().matches("(\\[[0-9a-fA-F:]+\\]|[0-9.]+):27015"), "unexpected address " + s.address());
		}
	}
}
