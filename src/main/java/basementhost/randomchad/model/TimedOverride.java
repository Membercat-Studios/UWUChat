package basementhost.randomchad.model;

import java.time.Instant;
import java.util.Objects;

public record TimedOverride<T>(T value, long expiresAtMillis) {
	public TimedOverride {
		Objects.requireNonNull(value, "value");
		if (expiresAtMillis <= 0) {
			throw new IllegalArgumentException("An override requires a positive expiration timestamp.");
		}
	}

	public boolean isActive(long nowMillis) {
		return nowMillis < expiresAtMillis;
	}

	public String expirationText() {
		return Instant.ofEpochMilli(expiresAtMillis).toString();
	}
}
