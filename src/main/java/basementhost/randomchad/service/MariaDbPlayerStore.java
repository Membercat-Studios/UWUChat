package basementhost.randomchad.service;

import basementhost.randomchad.model.MariaDbSettings;
import basementhost.randomchad.model.PlayerPreferences;
import org.bukkit.configuration.InvalidConfigurationException;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;

public final class MariaDbPlayerStore {
	private static final String TABLE = "uwuchat_players";
	private final MariaDbConnection database;
	private final String group;
	private boolean initialized;

	public MariaDbPlayerStore(MariaDbSettings settings) {
		database = new MariaDbConnection(settings);
		group = settings.group();
	}

	public Map<UUID, PlayerPreferences> load(Collection<UUID> players) throws SQLException {
		Map<UUID, PlayerPreferences> result = new HashMap<>();
		if (players.isEmpty()) {
			return result;
		}
		List<UUID> ids = new ArrayList<>(players);
		try (Connection connection = database.open()) {
			initialize(connection);
			for (int offset = 0; offset < ids.size(); offset += 100) {
				List<UUID> batch = ids.subList(offset, Math.min(offset + 100, ids.size()));
				String values = String.join(",", Collections.nCopies(batch.size(), "?"));
				try (var query = connection.prepareStatement("SELECT player_id, preferences FROM " + TABLE
						+ " WHERE group_id = ? AND player_id IN (" + values + ")")) {
					query.setString(1, group);
					for (int index = 0; index < batch.size(); index++) {
						query.setString(index + 2, batch.get(index).toString());
					}
					try (ResultSet rows = query.executeQuery()) {
						while (rows.next()) {
							UUID id = UUID.fromString(rows.getString(1));
							result.put(id, decode(id, rows.getString(2)));
						}
					}
				}
			}
		}
		return result;
	}

	public PlayerPreferences update(UUID id, UnaryOperator<PlayerPreferences> mutation) throws SQLException {
		try (Connection connection = database.open()) {
			initialize(connection);
			return MariaDbConnection.transaction(connection, () -> {
				// Ensure there is a row to lock even when both servers write a new player concurrently.
				try (var insert = connection.prepareStatement("INSERT INTO " + TABLE
						+ " (group_id, player_id, preferences) VALUES (?, ?, '{}') ON DUPLICATE KEY UPDATE player_id = player_id")) {
					insert.setString(1, group);
					insert.setString(2, id.toString());
					insert.executeUpdate();
				}
				PlayerPreferences current;
				try (var query = connection.prepareStatement("SELECT preferences FROM " + TABLE
						+ " WHERE group_id = ? AND player_id = ? FOR UPDATE")) {
					query.setString(1, group);
					query.setString(2, id.toString());
					try (ResultSet row = query.executeQuery()) {
						if (!row.next()) {
							throw new SQLException("UWUChat player row is missing inside the write transaction.");
						}
						current = decode(id, row.getString(1));
					}
				}
				PlayerPreferences updated = mutation.apply(current.withoutExpiredOverrides(System.currentTimeMillis()));
				if (!current.equals(updated)) {
					try (var save = connection.prepareStatement("UPDATE " + TABLE + " SET preferences = ? WHERE group_id = ? AND player_id = ?")) {
						save.setString(1, YamlPlayerDataStore.encode(Map.of(id, updated)));
						save.setString(2, group);
						save.setString(3, id.toString());
						save.executeUpdate();
					}
				}
				return updated;
			});
		}
	}

	private static PlayerPreferences decode(UUID id, String content) throws SQLException {
		try {
			Map<UUID, PlayerPreferences> preferences = YamlPlayerDataStore.decode(content);
			if (!preferences.isEmpty() && !preferences.keySet().equals(java.util.Set.of(id))) {
				throw new IllegalArgumentException("Unexpected player ID in MariaDB profile.");
			}
			return preferences.getOrDefault(id, PlayerPreferences.EMPTY);
		} catch (InvalidConfigurationException | IllegalArgumentException exception) {
			throw new SQLException("Invalid UWUChat MariaDB player profile for " + id, exception);
		}
	}

	private void initialize(Connection connection) throws SQLException {
		if (initialized) {
			return;
		}
		try (var statement = connection.createStatement()) {
			statement.executeUpdate("""
					CREATE TABLE IF NOT EXISTS uwuchat_players (
						group_id VARCHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
						player_id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
						preferences TEXT CHARACTER SET utf8mb4 NOT NULL,
						PRIMARY KEY (group_id, player_id)
					) ENGINE=InnoDB
					""");
		}
		initialized = true;
	}
}
