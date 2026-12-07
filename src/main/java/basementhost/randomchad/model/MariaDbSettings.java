package basementhost.randomchad.model;

public record MariaDbSettings(String host, int port, String database, String user, String password, String sslMode,
		boolean syncEnabled, String group, boolean eligible, int priority, int checkSeconds) {
	public MariaDbSettings {
		if (!host.matches("[A-Za-z0-9.-]+|\\[[0-9A-Fa-f:]+]")) {
			throw new IllegalArgumentException("mysql_settings.host must be a hostname, IP address or bracketed IPv6 address.");
		}
		if (!database.matches("[A-Za-z0-9_-]{1,64}") || user.isBlank()) {
			throw new IllegalArgumentException("mysql_settings requires a database name and a nonempty user.");
		}
		if (!group.matches("[A-Za-z0-9][A-Za-z0-9_-]{0,63}")) {
			throw new IllegalArgumentException("config-sync.group must contain 1-64 letters, digits, underscores or hyphens.");
		}
	}

	public String connectionUrl() {
		return "jdbc:mariadb://" + host + ":" + port + "/" + database;
	}

	public long leaseMillis() {
		return Math.max(30_000L, checkSeconds * 3_000L);
	}

	@Override
	public String toString() {
		return "MariaDB group " + group;
	}
}
