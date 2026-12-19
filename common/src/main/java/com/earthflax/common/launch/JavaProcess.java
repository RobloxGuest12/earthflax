package com.earthflax.common.launch;

import com.earthflax.common.paths.EarthflaxPaths;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

/**
 * Launches earthflax desktop entry points (game client, Studio, dedicated
 * server) as child Java processes using the same JVM and classpath as the
 * current process. This is what the CLI uses for "Play", "Studio" and server
 * hosting so each window has its own GLFW/OpenGL context and can be closed
 * independently.
 */
public final class JavaProcess {

	private JavaProcess() {
	}

	/** Absolute path of the java executable running this process. */
	public static Path javaExecutable() {
		String exe = System.getProperty("os.name", "").toLowerCase().contains("win") ? "java.exe" : "java";
		return Paths.get(System.getProperty("java.home"), "bin", exe);
	}

	/**
	 * Builds the command line for a child earthflax process. The
	 * {@code earthflax.dataDir} override (if set for this process or passed in)
	 * is forwarded so child processes see the same data directory.
	 */
	public static List<String> command(String mainClass, List<String> args, Path dataDirOverride) {
		List<String> cmd = new ArrayList<>();
		cmd.add(javaExecutable().toString());
		Path dataDir = dataDirOverride;
		if (dataDir == null) {
			String prop = System.getProperty(EarthflaxPaths.DATA_DIR_PROPERTY);
			if (prop != null && !prop.isBlank()) {
				dataDir = Paths.get(prop);
			}
		}
		if (dataDir != null) {
			cmd.add("-D" + EarthflaxPaths.DATA_DIR_PROPERTY + "=" + dataDir.toAbsolutePath());
		}
		cmd.add("-cp");
		cmd.add(System.getProperty("java.class.path"));
		cmd.add(mainClass);
		cmd.addAll(args);
		return cmd;
	}

	public static List<String> command(String mainClass, List<String> args) {
		return command(mainClass, args, null);
	}

	/** Starts a child process that shares this process's stdin/stdout/stderr. */
	public static Process launch(String mainClass, List<String> args) throws IOException {
		return launch(mainClass, args, null);
	}

	public static Process launch(String mainClass, List<String> args, Path dataDirOverride) throws IOException {
		ProcessBuilder pb = new ProcessBuilder(command(mainClass, args, dataDirOverride));
		pb.directory(new File(System.getProperty("user.dir")));
		pb.inheritIO();
		return pb.start();
	}
}
