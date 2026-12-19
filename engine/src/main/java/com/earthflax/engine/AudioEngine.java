package com.earthflax.engine;

import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC;
import org.lwjgl.openal.ALC10;
import org.lwjgl.openal.ALCCapabilities;

import java.nio.ByteBuffer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Random;

/**
 * Tiny procedural sound engine built on OpenAL. Every effect is synthesized
 * at startup (no audio files are loaded, which avoids unsafe asset parsing),
 * and the engine silently disables itself when no audio device is available.
 */
public final class AudioEngine implements AutoCloseable {

	private static final int SAMPLE_RATE = 22050;
	private static final int SOURCE_COUNT = 10;

	private long device;
	private long context;
	private final Map<String, Integer> buffers = new LinkedHashMap<>();
	private final int[] sources = new int[SOURCE_COUNT];
	private final Random random = new Random(7);
	private int nextSource;
	private float masterGain = 0.7f;
	private boolean enabled = true;
	private boolean available;
	private boolean closed;

	public AudioEngine() {
		try {
			device = ALC10.alcOpenDevice((ByteBuffer) null);
			if (device == 0L) {
				return;
			}
			ALCCapabilities alcCaps = ALC.createCapabilities(device);
			context = ALC10.alcCreateContext(device, (java.nio.IntBuffer) null);
			if (context == 0L || !ALC10.alcMakeContextCurrent(context)) {
				return;
			}
			AL.createCapabilities(alcCaps);
			register("click", chime(0.045, 760, 620, 0.5, 1));
			register("move", chime(0.035, 520, 470, 0.32, 0));
			register("place", thunk(0.13, 170, 95, 0.85));
			register("delete", thunk(0.11, 300, 130, 0.6));
			register("jump", sweep(0.2, 230, 610, 0.42, 2));
			register("land", thunk(0.09, 120, 70, 0.6));
			register("hurt", sweep(0.32, 440, 110, 0.6, 1));
			register("checkpoint", notes(new double[] {660, 990}, 0.17, 0.5));
			register("chat", chime(0.06, 1040, 1040, 0.3, 0));
			register("start", notes(new double[] {392, 523, 659, 784}, 0.11, 0.5));
			for (int i = 0; i < SOURCE_COUNT; i++) {
				sources[i] = AL10.alGenSources();
			}
			available = true;
		} catch (Throwable t) {
			available = false;
		}
	}

	public boolean isAvailable() {
		return available;
	}

	public boolean isEnabled() {
		return enabled;
	}

	public void setEnabled(boolean value) {
		this.enabled = value;
	}

	public float masterGain() {
		return masterGain;
	}

	public void setMasterGain(float gain) {
		this.masterGain = Math.max(0f, Math.min(1f, gain));
	}

	/** Plays a named effect if audio is available and enabled. Unknown names are ignored. */
	public void play(String name) {
		if (!available || !enabled || closed) {
			return;
		}
		Integer buffer = buffers.get(name);
		if (buffer == null) {
			return;
		}
		try {
			int source = pickSource();
			AL10.alSourceStop(source);
			AL10.alSourcei(source, AL10.AL_BUFFER, buffer);
			AL10.alSourcef(source, AL10.AL_GAIN, masterGain);
			AL10.alSourcef(source, AL10.AL_PITCH, 0.94f + random.nextFloat() * 0.12f);
			AL10.alSourcePlay(source);
		} catch (Throwable ignored) {
			// Audio glitches must never interrupt gameplay.
		}
	}

	public void playClick() {
		play("click");
	}

	public void playPlace() {
		play("place");
	}

	public void playDelete() {
		play("delete");
	}

	public void playJump() {
		play("jump");
	}

	public void playCheckpoint() {
		play("checkpoint");
	}

	public void playHurt() {
		play("hurt");
	}

	public void playChat() {
		play("chat");
	}

	private int pickSource() {
		for (int i = 0; i < SOURCE_COUNT; i++) {
			int idx = (nextSource + i) % SOURCE_COUNT;
			if (AL10.alGetSourcei(sources[idx], AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
				nextSource = (idx + 1) % SOURCE_COUNT;
				return sources[idx];
			}
		}
		int idx = nextSource;
		nextSource = (nextSource + 1) % SOURCE_COUNT;
		return sources[idx];
	}

	private void register(String name, short[] samples) {
		int buffer = AL10.alGenBuffers();
		AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, samples, SAMPLE_RATE);
		buffers.put(name, buffer);
	}

	// ------------------------------------------------------------------
	// Waveform synthesis
	// ------------------------------------------------------------------

	private static short clampSample(double v) {
		int s = (int) Math.round(Math.max(-1.0, Math.min(1.0, v)) * 32760.0);
		return (short) s;
	}

	private static double envelope(double t, double duration, double attack) {
		if (t < attack) {
			return t / attack;
		}
		double remaining = (t - attack) / Math.max(0.0001, duration - attack);
		return Math.pow(Math.max(0.0, 1.0 - remaining), 1.6);
	}

	private static double wave(int type, double phase) {
		return switch (type) {
			case 1 -> Math.sin(phase) >= 0 ? 0.72 : -0.72; // square-ish
			case 2 -> (2.0 / Math.PI) * Math.asin(Math.sin(phase)); // triangle
			default -> Math.sin(phase);
		};
	}

	/** A single tone sweeping from startHz to endHz. */
	private static short[] sweep(double seconds, double startHz, double endHz, double gain, int type) {
		int n = (int) (seconds * SAMPLE_RATE);
		short[] out = new short[n];
		double phase = 0;
		for (int i = 0; i < n; i++) {
			double t = (double) i / SAMPLE_RATE;
			double u = (double) i / n;
			double freq = startHz + (endHz - startHz) * u;
			phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
			double env = envelope(t, seconds, 0.006);
			out[i] = clampSample(wave(type, phase) * env * gain);
		}
		return out;
	}

	private short[] chime(double seconds, double startHz, double endHz, double gain, int type) {
		return sweep(seconds, startHz, endHz, gain, type);
	}

	/** Percussive low thunk: a downward tone plus a short noise transient. */
	private short[] thunk(double seconds, double startHz, double endHz, double gain) {
		int n = (int) (seconds * SAMPLE_RATE);
		short[] out = new short[n];
		double phase = 0;
		Random noise = new Random(99);
		for (int i = 0; i < n; i++) {
			double t = (double) i / SAMPLE_RATE;
			double u = (double) i / n;
			double freq = startHz + (endHz - startHz) * u;
			phase += 2.0 * Math.PI * freq / SAMPLE_RATE;
			double env = envelope(t, seconds, 0.003);
			double crackle = i < SAMPLE_RATE * 0.012 ? (noise.nextDouble() * 2 - 1) * 0.35 * (1.0 - (double) i / (SAMPLE_RATE * 0.012)) : 0;
			double body = Math.sin(phase) * 0.8 + (Math.sin(phase) >= 0 ? 0.2 : -0.2);
			out[i] = clampSample((body * env + crackle) * gain);
		}
		return out;
	}

	/** A sequence of soft sine notes. */
	private short[] notes(double[] freqs, double noteSeconds, double gain) {
		int perNote = (int) (noteSeconds * SAMPLE_RATE);
		short[] out = new short[perNote * freqs.length];
		for (int k = 0; k < freqs.length; k++) {
			double phase = 0;
			for (int i = 0; i < perNote; i++) {
				double t = (double) i / SAMPLE_RATE;
				phase += 2.0 * Math.PI * freqs[k] / SAMPLE_RATE;
				double env = envelope(t, noteSeconds, 0.008);
				double v = (Math.sin(phase) + 0.25 * Math.sin(phase * 2.0)) * env * gain;
				out[k * perNote + i] = clampSample(v);
			}
		}
		return out;
	}

	@Override
	public void close() {
		if (closed) {
			return;
		}
		closed = true;
		if (!available) {
			if (device != 0L && context == 0L) {
				try {
					ALC10.alcCloseDevice(device);
				} catch (Throwable ignored) {
				}
			}
			return;
		}
		try {
			for (int s : sources) {
				if (s != 0) {
					AL10.alSourceStop(s);
					AL10.alDeleteSources(s);
				}
			}
			for (int b : buffers.values()) {
				AL10.alDeleteBuffers(b);
			}
			buffers.clear();
			ALC10.alcMakeContextCurrent(0L);
			if (context != 0L) {
				ALC10.alcDestroyContext(context);
			}
			if (device != 0L) {
				ALC10.alcCloseDevice(device);
			}
		} catch (Throwable ignored) {
			// Shutting down: nothing useful to do with audio errors.
		}
		available = false;
	}
}
