package basementhost.randomchad.service;

import basementhost.randomchad.model.MariaDbSettings;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;

public final class MariaDbConfigStore {
	private static final int MAX_BYTES = 1_048_576;
	private final MariaDbConnection database;
	private final MariaDbSettings settings;
	private final UUID serverId;
	private final UUID session = UUID.randomUUID();
	private boolean initialized;

	public MariaDbConfigStore(MariaDbSettings settings, UUID serverId) {
		this.settings = settings;
		this.serverId = serverId;
		database = new MariaDbConnection(settings);
	}

	public Poll poll(long seenVersion, String draft) throws SQLException {
		try (Connection connection = database.open()) {
			initialize(connection);
			return MariaDbConnection.transaction(connection, () -> {
				Head head = lockGroup(connection);
				UUID leader = renewAndElect(connection, head.now());
				if (serverId.equals(leader) && draft != null && head.version() >= seenVersion
						&& (head.version() == 0 || settings.priority() > head.highestPriority())) {
					Snapshot published = append(connection, head, draft);
					return new Poll(leader, published.version(), published);
				}
				Snapshot pending = null;
				if (head.version() > seenVersion) {
					pending = read(connection, head.version());
					if (pending == null) {
						pending = new Snapshot(head.version(), null);
					}
				}
				return new Poll(leader, head.version(), pending);
			});
		}
	}

	public Snapshot publish(String payload, long seenVersion) throws SQLException {
		try (Connection connection = database.open()) {
			initialize(connection);
			return MariaDbConnection.transaction(connection, () -> {
				Head head = lockGroup(connection);
				if (!serverId.equals(renewAndElect(connection, head.now()))) {
					return null;
				}
				if (head.version() < seenVersion) {
					throw new SQLException("UWUChat database version is older than the version observed by this server.");
				}
				return append(connection, head, payload);
			});
		}
	}

	public Snapshot history(long version) throws SQLException {
		try (Connection connection = database.open()) {
			initialize(connection);
			return read(connection, version);
		}
	}

	private Head lockGroup(Connection connection) throws SQLException {
		try (var insert = connection.prepareStatement("INSERT INTO uwuchat_config_groups (group_id) VALUES (?) "
				+ "ON DUPLICATE KEY UPDATE group_id = group_id")) {
			insert.setString(1, settings.group());
			insert.executeUpdate();
		}
		try (var select = connection.prepareStatement("""
				SELECT version, highest_priority, CAST(UNIX_TIMESTAMP(CURRENT_TIMESTAMP(3)) * 1000 AS SIGNED)
				FROM uwuchat_config_groups WHERE group_id = ? FOR UPDATE
				""")) {
			select.setString(1, settings.group());
			try (var row = select.executeQuery()) {
				if (!row.next()) {
					throw new SQLException("UWUChat configuration group disappeared.");
				}
				return new Head(row.getLong(1), row.getInt(2), row.getLong(3));
			}
		}
	}

	private UUID renewAndElect(Connection connection, long now) throws SQLException {
		try (var expired = connection.prepareStatement("DELETE FROM uwuchat_config_members WHERE group_id = ? AND expires_ms <= ?")) {
			expired.setString(1, settings.group());
			expired.setLong(2, now);
			expired.executeUpdate();
		}
		try (var find = connection.prepareStatement("SELECT session_id FROM uwuchat_config_members WHERE group_id = ? AND server_id = ?")) {
			find.setString(1, settings.group());
			find.setString(2, serverId.toString());
			try (var row = find.executeQuery()) {
				if (row.next() && !session.toString().equals(row.getString(1))) {
					throw new SQLException("Another active server is using this config-sync-server-id.");
				}
			}
		}
		try (var renew = connection.prepareStatement("""
				INSERT INTO uwuchat_config_members (group_id, server_id, session_id, priority, eligible, expires_ms)
				VALUES (?, ?, ?, ?, ?, ?) ON DUPLICATE KEY UPDATE priority = VALUES(priority),
				eligible = VALUES(eligible), expires_ms = VALUES(expires_ms)
				""")) {
			renew.setString(1, settings.group());
			renew.setString(2, serverId.toString());
			renew.setString(3, session.toString());
			renew.setInt(4, settings.priority());
			renew.setBoolean(5, settings.eligible());
			renew.setLong(6, now + settings.leaseMillis());
			renew.executeUpdate();
		}
		try (var elect = connection.prepareStatement("""
				SELECT server_id FROM uwuchat_config_members WHERE group_id = ? AND eligible = TRUE
				ORDER BY priority DESC, server_id ASC LIMIT 1
				""")) {
			elect.setString(1, settings.group());
			try (var row = elect.executeQuery()) {
				return row.next() ? UUID.fromString(row.getString(1)) : null;
			}
		}
	}

	public void leave() throws SQLException {
		if (!initialized) {
			return;
		}
		try (Connection connection = database.open()) {
			MariaDbConnection.transaction(connection, () -> {
				lockGroup(connection);
				try (var delete = connection.prepareStatement("DELETE FROM uwuchat_config_members WHERE group_id = ? AND server_id = ? AND session_id = ?")) {
					delete.setString(1, settings.group());
					delete.setString(2, serverId.toString());
					delete.setString(3, session.toString());
					delete.executeUpdate();
				}
				return null;
			});
		}
	}

	private Snapshot append(Connection connection, Head head, String payload) throws SQLException {
		byte[] bytes = payload.getBytes(StandardCharsets.UTF_8);
		if (bytes.length > MAX_BYTES) {
			throw new SQLException("UWUChat configuration snapshot exceeds 1 MiB.");
		}
		long version = Math.addExact(head.version(), 1);
		try (var insert = connection.prepareStatement("""
				INSERT INTO uwuchat_config_versions (group_id, version, publisher, payload) VALUES (?, ?, ?, ?)
				""")) {
			insert.setString(1, settings.group());
			insert.setLong(2, version);
			insert.setString(3, serverId.toString());
			insert.setBytes(4, bytes);
			insert.executeUpdate();
		}
		try (var update = connection.prepareStatement("UPDATE uwuchat_config_groups SET version = ?, highest_priority = ? WHERE group_id = ?")) {
			update.setLong(1, version);
			update.setInt(2, Math.max(head.highestPriority(), settings.priority()));
			update.setString(3, settings.group());
			update.executeUpdate();
		}
		return new Snapshot(version, payload);
	}

	private Snapshot read(Connection connection, long version) throws SQLException {
		try (var select = connection.prepareStatement("""
				SELECT CASE WHEN OCTET_LENGTH(payload) <= 1048576 THEN payload END
				FROM uwuchat_config_versions WHERE group_id = ? AND version = ?
				""")) {
			select.setString(1, settings.group());
			select.setLong(2, version);
			try (var row = select.executeQuery()) {
				if (!row.next()) {
					return null;
				}
				byte[] bytes = row.getBytes(1);
				try {
					return new Snapshot(version, bytes == null ? null : StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
				} catch (CharacterCodingException exception) {
					return new Snapshot(version, null);
				}
			}
		}
	}

	private void initialize(Connection connection) throws SQLException {
		if (initialized) {
			return;
		}
		try (var ddl = connection.createStatement()) {
			ddl.executeUpdate("""
					CREATE TABLE IF NOT EXISTS uwuchat_config_groups (
						group_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin PRIMARY KEY,
						version BIGINT NOT NULL DEFAULT 0,
						highest_priority INT NOT NULL DEFAULT -2147483648
					) ENGINE=InnoDB
					""");
			ddl.executeUpdate("""
					CREATE TABLE IF NOT EXISTS uwuchat_config_members (
						group_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
						server_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
						session_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
						priority INT NOT NULL, eligible BOOLEAN NOT NULL, expires_ms BIGINT NOT NULL,
						PRIMARY KEY (group_id, server_id)
					) ENGINE=InnoDB
					""");
			ddl.executeUpdate("""
					CREATE TABLE IF NOT EXISTS uwuchat_config_versions (
						group_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
						version BIGINT NOT NULL, publisher CHAR(36) CHARACTER SET ascii NOT NULL,
						payload MEDIUMBLOB NOT NULL, PRIMARY KEY (group_id, version)
					) ENGINE=InnoDB
					""");
		}
		initialized = true;
	}

	private record Head(long version, int highestPriority, long now) {
	}

	public record Snapshot(long version, String payload) {
	}

	public record Poll(UUID leader, long version, Snapshot snapshot) {
	}
}
