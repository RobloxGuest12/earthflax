package com.earthflax.cli;

import com.earthflax.common.identity.IdentityStore;
import com.earthflax.common.identity.PlayerIdentity;
import com.earthflax.common.launch.JavaProcess;
import com.earthflax.common.networking.ServerAddress;
import com.earthflax.common.networking.ServerBookmarks;
import com.earthflax.common.paths.EarthflaxPaths;
import com.earthflax.networking.DnsResolver;

import java.io.IOException;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Scanner;

/**
 * Join-Server entry point: asks for a server address (host, host:port, a DNS
 * name, or an IP) and an optional password, records it as recently joined,
 * and launches the game client against it.
 *
 * <p>Runs as a child process spawned by {@link EarthflaxCli} so it can start
 * the real {@code game.GameMain} without the CLI needing any compile-time
 * link back to the game module.
 */
public final class JoinServerCli {

	private JoinServerCli() {
	}

	public static void main(String[] args) {
		Scanner in = new Scanner(System.in);
		try {
			EarthflaxPaths paths = EarthflaxPaths.user();
			paths.ensureDirectories();

			PlayerIdentity identity = new IdentityStore(paths).load();
			if (identity == null) {
				System.out.println("No player identity found yet.");
			} else {
				System.out.println("Joining as " + identity.displayName()
					+ " (Player ID " + identity.playerId() + ")");
			}

			System.out.print("Server address (host, host:port, or DNS name, default port "
				+ ServerAddress.DEFAULT_PORT + "): ");
			String address = in.nextLine().trim();
			if (address.isEmpty()) {
				System.out.println("No address entered. Cancelling.");
				return;
			}

			ServerAddress target;
			try {
				target = ServerAddress.parse(address);
			} catch (IllegalArgumentException e) {
				System.out.println("Not a valid address: " + e.getMessage());
				return;
			}

			// Show DNS/SRV resolution if the address is a domain (informational only).
			if (!DnsResolver.isIpLiteral(target.host())) {
				try {
					List<DnsResolver.Target> targets = DnsResolver.resolve(target);
					if (!targets.isEmpty()) {
						System.out.println("Resolved '" + target.host() + "' to:");
						for (DnsResolver.Target t : targets) {
							System.out.println("  " + t.host() + ":" + t.port()
								+ (t.fromSrv() ? " (SRV)" : " (A/AAAA)"));
						}
					} else {
						System.out.println("No DNS/SRV targets found for '" + target.host()
							+ "'; will connect directly to " + target.toConnectionTarget() + ".");
					}
				} catch (UnknownHostException e) {
					System.out.println("Could not resolve '" + target.host() + "': "
						+ e.getMessage() + " (will still try a direct connection).");
				}
			}

			System.out.print("Password (press Enter for none): ");
			String password = in.nextLine().trim();

			List<String> gameArgs = new java.util.ArrayList<>();
			gameArgs.add("--server");
			gameArgs.add(target.toConnectionTarget());
			if (!password.isEmpty()) {
				gameArgs.add("--password");
				gameArgs.add(password);
			}

			System.out.println("Connecting to " + target.toConnectionTarget() + " ...");
			ServerBookmarks bookmarks = new ServerBookmarks(paths).load();
			try {
				bookmarks.addRecent(target);
				bookmarks.save();
			} catch (IOException e) {
				System.out.println("Note: could not record recent join: " + e.getMessage());
			}

			JavaProcess.launch("com.earthflax.game.GameMain", gameArgs).waitFor();
		} catch (IOException e) {
			System.out.println("Failed: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
