package basementhost.randomchad.model;

import java.util.Locale;

public enum StorageMode {
	YAML("players.yml"),
	SQLITE("data.db"),
	MARIADB("MariaDB");

	private final String fileName;

	StorageMode(String fileName) {
		this.fileName = fileName;
	}

	public String fileName() {
		return fileName;
	}

	public static StorageMode parse(String value) {
		return switch (value.trim().toLowerCase(Locale.ROOT)) {
			case "yaml" -> YAML;
			case "sqlite" -> SQLITE;
			case "mariadb" -> MARIADB;
			default -> throw new IllegalArgumentException("config.yml: storage.mode must be yaml, sqlite or mariadb.");
		};
	}
}
