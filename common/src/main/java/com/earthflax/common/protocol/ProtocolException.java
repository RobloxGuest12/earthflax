package com.earthflax.common.protocol;

import java.io.IOException;

/** Raised when a frame is malformed, truncated, too large or of an unknown type. */
public final class ProtocolException extends IOException {

	public ProtocolException(String message) {
		super(message);
	}

	public ProtocolException(String message, Throwable cause) {
		super(message, cause);
	}
}
