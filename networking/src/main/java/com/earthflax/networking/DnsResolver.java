package com.earthflax.networking;

import com.earthflax.common.networking.ServerAddress;

import javax.naming.Context;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Hashtable;
import java.util.List;

/**
 * Turns a user-entered {@link ServerAddress} (domain, IPv4, IPv6, custom port)
 * into an ordered list of concrete socket targets.
 *
 * <p>Resolution order:
 * <ol>
 *   <li>Literal IPv4/IPv6 addresses are used directly.</li>
 *   <li>When no explicit port was typed, DNS SRV records for
 *       {@code _earthflax._tcp.<domain>} are tried (priority ascending).</li>
 *   <li>Otherwise A/AAAA records for the domain are used with the given port
 *       (27015 by default).</li>
 * </ol>
 * All records are returned so connection attempts can fall back to the next
 * candidate (for example IPv4 when IPv6 is unreachable).
 */
public final class DnsResolver {

	public static final String SRV_PREFIX = "_earthflax._tcp.";
	private static final int MAX_SRV_RECORDS = 8;

	private DnsResolver() {
	}

	/** One resolved connection target. */
	public record Target(String host, int port, InetAddress address, boolean fromSrv) {
	}

	/** A parsed SRV record. */
	public record SrvRecord(int priority, int weight, int port, String target) {
	}

	/** Resolves a server address into one or more connection candidates, best first. */
	public static List<Target> resolve(ServerAddress address) throws UnknownHostException {
		String host = address.host();
		List<Target> targets = new ArrayList<>();
		if (isIpLiteral(host)) {
			InetAddress literal = InetAddress.getByName(host);
			targets.add(new Target(host, address.port(), literal, false));
			return targets;
		}
		if (!address.hasExplicitPort() && !host.equalsIgnoreCase("localhost")) {
			for (SrvRecord record : lookupSrv(SRV_PREFIX + host)) {
				try {
					for (InetAddress inet : InetAddress.getAllByName(record.target())) {
						targets.add(new Target(record.target(), record.port(), inet, true));
					}
				} catch (UnknownHostException ignored) {
					// SRV points at a host that does not resolve; skip it.
				}
			}
		}
		if (targets.isEmpty()) {
			for (InetAddress inet : InetAddress.getAllByName(host)) {
				targets.add(new Target(host, address.port(), inet, false));
			}
		}
		if (targets.isEmpty()) {
			throw new UnknownHostException("no addresses found for " + host);
		}
		return targets;
	}

	/** True for IPv4 dotted quads and IPv6 literals (anything containing a colon). */
	public static boolean isIpLiteral(String host) {
		if (host == null || host.isEmpty()) {
			return false;
		}
		if (host.indexOf(':') >= 0) {
			for (int i = 0; i < host.length(); i++) {
				char c = host.charAt(i);
				if (!(Character.digit(c, 16) >= 0 || c == ':' || c == '.')) {
					return false;
				}
			}
			return true;
		}
		return host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
	}

	/**
	 * Looks up and parses {@code _earthflax._tcp.<domain>} SRV records. Returns an
	 * empty list when the system resolver has no DNS provider, no records exist
	 * or the lookup times out - callers then fall back to plain A/AAAA records.
	 */
	public static List<SrvRecord> lookupSrv(String srvName) {
		DirContext context = null;
		try {
			Hashtable<String, String> env = new Hashtable<>();
			env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
			env.put(Context.PROVIDER_URL, "dns:");
			env.put("com.sun.jndi.dns.timeout.initial", "2000");
			env.put("com.sun.jndi.dns.timeout.retries", "1");
			context = new InitialDirContext(env);
			Attributes attributes = context.getAttributes(srvName, new String[] {"SRV"});
			Attribute srv = attributes.get("SRV");
			if (srv == null) {
				return List.of();
			}
			List<String> raw = new ArrayList<>();
			for (int i = 0; i < srv.size() && raw.size() < 32; i++) {
				Object value = srv.get(i);
				if (value != null) {
					raw.add(value.toString());
				}
			}
			return parseSrvRecords(raw);
		} catch (NamingException | RuntimeException e) {
			return List.of();
		} finally {
			if (context != null) {
				try {
					context.close();
				} catch (NamingException ignored) {
					// ignore
				}
			}
		}
	}

	/** Parses SRV record strings ("priority weight port target") and sorts them for use. */
	public static List<SrvRecord> parseSrvRecords(List<String> raw) {
		List<SrvRecord> records = new ArrayList<>();
		for (String line : raw) {
			if (line == null) {
				continue;
			}
			String[] parts = line.trim().split("\\s+");
			if (parts.length < 4) {
				continue;
			}
			try {
				int priority = Integer.parseInt(parts[0]);
				int weight = Integer.parseInt(parts[1]);
				int port = Integer.parseInt(parts[2]);
				String target = parts[3];
				if (target.equals(".")) {
					continue; // service explicitly unavailable
				}
				if (target.endsWith(".")) {
					target = target.substring(0, target.length() - 1);
				}
				if (target.isEmpty() || port < 1 || port > 65535) {
					continue;
				}
				records.add(new SrvRecord(priority, weight, port, target));
			} catch (NumberFormatException ignored) {
				// skip malformed record
			}
		}
		records.sort(Comparator.comparingInt(SrvRecord::priority).thenComparing(Comparator.comparingInt(SrvRecord::weight).reversed()));
		return records.size() > MAX_SRV_RECORDS ? List.copyOf(records.subList(0, MAX_SRV_RECORDS)) : List.copyOf(records);
	}
}
