package basementhost.randomchad.service;

import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.ColorSelection;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.TimedOverride;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.configuration.InvalidConfigurationException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class SqlitePlayerDataStore implements PlayerDataStore {
	private static final int APPLICATION_ID = 0x55575543; // ASCII : UWUC
	private static final int SCHEMA_VERSION = 2;
	private static final String CREATE_TABLE = """
			CREATE TABLE player_preferences (
				player_id TEXT PRIMARY KEY NOT NULL,
				enabled INTEGER CHECK (enabled IN (0, 1)),
				chance_basis_points INTEGER CHECK (chance_basis_points BETWEEN 0 AND 10000),
				chance_overwritten INTEGER NOT NULL CHECK (chance_overwritten IN (0, 1)),
				color_preset TEXT,
				color_overwritten INTEGER NOT NULL CHECK (color_overwritten IN (0, 1)),
				timed_chance_basis_points INTEGER CHECK (timed_chance_basis_points BETWEEN 0 AND 10000),
				timed_chance_expires_at_ms INTEGER CHECK (timed_chance_expires_at_ms > 0),
				timed_color_preset TEXT,
				timed_color_expires_at_ms INTEGER CHECK (timed_color_expires_at_ms > 0),
				CHECK (chance_basis_points IS NOT NULL OR chance_overwritten = 0),
				CHECK (color_preset IS NOT NULL OR color_overwritten = 0),
				CHECK ((timed_chance_basis_points IS NULL) = (timed_chance_expires_at_ms IS NULL)),
				CHECK ((timed_color_preset IS NULL) = (timed_color_expires_at_ms IS NULL)),
				CHECK (enabled IS NOT NULL OR chance_basis_points IS NOT NULL OR color_preset IS NOT NULL
					OR timed_chance_basis_points IS NOT NULL OR timed_color_preset IS NOT NULL)
			) STRICT
			""";
	private static final String UPSERT = """
			INSERT INTO player_preferences (player_id, enabled, chance_basis_points, chance_overwritten,
				color_preset, color_overwritten, timed_chance_basis_points, timed_chance_expires_at_ms,
				timed_color_preset, timed_color_expires_at_ms)
			VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
			ON CONFLICT (player_id) DO UPDATE SET
				enabled = excluded.enabled,
				chance_basis_points = excluded.chance_basis_points,
				chance_overwritten = excluded.chance_overwritten,
				color_preset = excluded.color_preset,
				color_overwritten = excluded.color_overwritten,
				timed_chance_basis_points = excluded.timed_chance_basis_points,
				timed_chance_expires_at_ms = excluded.timed_chance_expires_at_ms,
				timed_color_preset = excluded.timed_color_preset,
				timed_color_expires_at_ms = excluded.timed_color_expires_at_ms
			""";

	private final Path file;
	private final YamlPlayerDataStore migrationSource;
	// After startup only the single save thread accesses this snapshot.
	private Map<UUID, PlayerPreferences> persisted = Map.of();

	public SqlitePlayerDataStore(Path file, YamlPlayerDataStore migrationSource) {
		this.file = file;
		this.migrationSource = migrationSource;
	}

	@Override
	public Map<UUID, PlayerPreferences> load() throws IOException, InvalidConfigurationException {
		try {
			Class.forName("org.sqlite.JDBC");
		} catch (ClassNotFoundException | LinkageError exception) {
			throw new IOException("Paper's SQLite JDBC driver is unavailable.", exception);
		}
		Files.createDirectories(file.toAbsolutePath().getParent());
		try (Connection connection = connect()) {
			connection.setAutoCommit(false);
			try {
				Map<UUID, PlayerPreferences> loaded = loadOrInitialize(connection);
				connection.commit();
				persisted = Map.copyOf(loaded);
				return persisted;
			} catch (SQLException | IOException | InvalidConfigurationException | RuntimeException exception) {
				rollback(connection, exception);
				throw exception;
			}
		} catch (SQLException exception) {
			throw new IOException("Could not load or initialize data.db: " + exception.getMessage(), exception);
		}
	}

	private Map<UUID, PlayerPreferences> loadOrInitialize(Connection connection)
			throws SQLException, IOException, InvalidConfigurationException {
		try (Statement statement = connection.createStatement()) {
			int applicationId = readPragma(statement, "application_id");
			int version = readPragma(statement, "user_version");
			if (applicationId != 0 || version != 0) {
				if (applicationId == APPLICATION_ID && version == 1) {
					upgradeVersionOne(statement);
					version = SCHEMA_VERSION;
				}
				validateSchema(applicationId, version);
				return readPreferences(statement);
			}
			try (ResultSet tables = statement.executeQuery("SELECT 1 FROM sqlite_schema LIMIT 1")) {
				if (tables.next()) {
					throw new SQLException("data.db is not an empty or initialized UWUChat database.");
				}
			}
			Map<UUID, PlayerPreferences> imported = migrationSource == null ? Map.of() : migrationSource.load();
			// Commit the migration marker and all imported rows together.
			statement.executeUpdate(CREATE_TABLE);
			writeChanges(connection, imported);
			statement.executeUpdate("PRAGMA application_id = " + APPLICATION_ID);
			statement.executeUpdate("PRAGMA user_version = " + SCHEMA_VERSION);
			return imported;
		}
	}

	private static void upgradeVersionOne(Statement statement) throws SQLException {
		// The original table requires a saved preference, so replace it to support players with only an override.
		statement.executeUpdate("ALTER TABLE player_preferences RENAME TO player_preferences_v1");
		statement.executeUpdate(CREATE_TABLE);
		statement.executeUpdate("""
				INSERT INTO player_preferences (player_id, enabled, chance_basis_points, chance_overwritten,
					color_preset, color_overwritten)
				SELECT player_id, enabled, chance_basis_points, chance_overwritten, color_preset, color_overwritten
				FROM player_preferences_v1
				""");
		statement.executeUpdate("DROP TABLE player_preferences_v1");
		statement.executeUpdate("PRAGMA user_version = " + SCHEMA_VERSION);
	}

	@Override
	public void save(Map<UUID, PlayerPreferences> snapshot) throws IOException {
		if (persisted.equals(snapshot)) {
			return;
		}
		if (Files.notExists(file)) {
			throw new IOException("data.db disappeared while UWUChat was running.");
		}
		try (Connection connection = connect()) {
			connection.setAutoCommit(false);
			try (Statement statement = connection.createStatement()) {
				validateSchema(readPragma(statement, "application_id"), readPragma(statement, "user_version"));
				writeChanges(connection, snapshot);
				connection.commit();
				persisted = snapshot;
			} catch (SQLException | RuntimeException exception) {
				rollback(connection, exception);
				throw exception;
			}
		} catch (SQLException exception) {
			throw new IOException("Could not save data.db: " + exception.getMessage(), exception);
		}
	}

	private Connection connect() throws SQLException {
		return DriverManager.getConnection("jdbc:sqlite:" + file.toAbsolutePath());
	}

	private void writeChanges(Connection connection, Map<UUID, PlayerPreferences> snapshot) throws SQLException {
		try (PreparedStatement upsert = connection.prepareStatement(UPSERT);
			 PreparedStatement delete = connection.prepareStatement("DELETE FROM player_preferences WHERE player_id = ?")) {
			for (Map.Entry<UUID, PlayerPreferences> entry : snapshot.entrySet()) {
				if (!entry.getValue().equals(persisted.get(entry.getKey()))) {
					bindPlayer(upsert, entry.getKey(), entry.getValue());
					upsert.addBatch();
				}
			}
			for (UUID id : persisted.keySet()) {
				if (!snapshot.containsKey(id)) {
					delete.setString(1, id.toString());
					delete.addBatch();
				}
			}
			upsert.executeBatch();
			delete.executeBatch();
		}
	}

	private static void bindPlayer(PreparedStatement statement, UUID id, PlayerPreferences preferences)
			throws SQLException {
		ChanceSetting chance = preferences.chance();
		ColorSelection color = preferences.color();
		statement.setString(1, id.toString());
		statement.setObject(2, preferences.enabled(), Types.INTEGER);
		statement.setObject(3, chance == null ? null : chance.basisPoints(), Types.INTEGER);
		statement.setBoolean(4, chance != null && chance.overwritten());
		statement.setString(5, color == null ? null : color.preset());
		statement.setBoolean(6, color != null && color.overwritten());
		TimedOverride<ChanceSetting> timedChance = preferences.timedChance();
		TimedOverride<String> timedColor = preferences.timedColor();
		statement.setObject(7, timedChance == null ? null : timedChance.value().basisPoints(), Types.INTEGER);
		statement.setObject(8, timedChance == null ? null : timedChance.expiresAtMillis(), Types.BIGINT);
		statement.setString(9, timedColor == null ? null : timedColor.value());
		statement.setObject(10, timedColor == null ? null : timedColor.expiresAtMillis(), Types.BIGINT);
	}

	private static Map<UUID, PlayerPreferences> readPreferences(Statement statement) throws SQLException {
		Map<UUID, PlayerPreferences> result = new HashMap<>();
		try (ResultSet rows = statement.executeQuery("""
				SELECT player_id, enabled, chance_basis_points, chance_overwritten, color_preset, color_overwritten,
					timed_chance_basis_points, timed_chance_expires_at_ms, timed_color_preset, timed_color_expires_at_ms
				FROM player_preferences
				""")) {
			while (rows.next()) {
				String key = rows.getString("player_id");
				UUID id = UUID.fromString(key);
				if (!id.toString().equals(key)) {
					throw new SQLException("Invalid player UUID in data.db: " + key);
				}
				boolean enabled = rows.getBoolean("enabled");
				Boolean savedEnabled = rows.wasNull() ? null : enabled;
				int points = rows.getInt("chance_basis_points");
				ChanceSetting chance = rows.wasNull() ? null
						: new ChanceSetting(points, rows.getBoolean("chance_overwritten"));
				String preset = rows.getString("color_preset");
				if (preset != null && !ColorUtil.isPresetId(preset)) {
					throw new SQLException("Invalid color preset in data.db for " + key);
				}
				ColorSelection color = preset == null ? null : new ColorSelection(preset, rows.getBoolean("color_overwritten"));
				int overridePoints = rows.getInt("timed_chance_basis_points");
				TimedOverride<ChanceSetting> timedChance = rows.wasNull() ? null
						: new TimedOverride<>(new ChanceSetting(overridePoints, true), rows.getLong("timed_chance_expires_at_ms"));
				String overridePreset = rows.getString("timed_color_preset");
				if (overridePreset != null && !(ColorUtil.DEFAULT_PRESET.equals(overridePreset) || ColorUtil.isPresetId(overridePreset))) {
					throw new SQLException("Invalid timed color preset in data.db for " + key);
				}
				TimedOverride<String> timedColor = overridePreset == null ? null
						: new TimedOverride<>(overridePreset, rows.getLong("timed_color_expires_at_ms"));
				result.put(id, new PlayerPreferences(savedEnabled, chance, color, timedChance, timedColor));
			}
		}
		return result;
	}

	private static int readPragma(Statement statement, String pragma) throws SQLException {
		try (ResultSet result = statement.executeQuery("PRAGMA " + pragma)) {
			if (!result.next()) {
				throw new SQLException("Missing SQLite pragma " + pragma);
			}
			return result.getInt(1);
		}
	}

	private static void validateSchema(int applicationId, int version) throws SQLException {
		if (applicationId != APPLICATION_ID || version != SCHEMA_VERSION) {
			throw new SQLException("data.db is not an initialized UWUChat database with schema version " + SCHEMA_VERSION + ".");
		}
	}

	private static void rollback(Connection connection, Exception failure) {
		try {
			connection.rollback();
		} catch (SQLException exception) {
			failure.addSuppressed(exception);
		}
	}
}
