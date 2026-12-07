package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.StorageMode;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.service.PlayerDataStore;
import basementhost.randomchad.service.SqlitePlayerDataStore;
import basementhost.randomchad.service.YamlPlayerDataStore;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.UnaryOperator;
import java.util.function.Consumer;
import java.util.logging.Level;

public final class PlayerStateManager implements AutoCloseable {
	private final UWUChatFork plugin;
	private final StorageMode mode;
	private final PlayerDataStore store;
	private final RemotePlayerState remote;
	private final Map<UUID, PlayerPreferences> preferences;
	private final ExecutorService writer;
	private BukkitTask saveTask;
	private boolean persistenceEnabled;
	private long revision;
	private long lastQueuedRevision;
	private volatile long savedRevision;
	private volatile long failedRevision = -1;
	private boolean writeFailureLogged;
	private volatile boolean closing;

	public PlayerStateManager(UWUChatFork plugin, UwuSettings settings) throws IOException, InvalidConfigurationException {
		this.plugin = plugin;
		mode = settings.storageMode();
		persistenceEnabled = settings.persistPlayers();
		Path directory = plugin.getDataFolder().toPath();
		YamlPlayerDataStore yaml = new YamlPlayerDataStore(directory.resolve(StorageMode.YAML.fileName()));
		store = switch (mode) {
			case YAML -> yaml;
			case SQLITE -> new SqlitePlayerDataStore(directory.resolve(mode.fileName()),
					settings.migrateYaml() ? yaml : null);
			case MARIADB -> null;
		};
		remote = mode == StorageMode.MARIADB ? new RemotePlayerState(plugin, settings.mariaDb()) : null;
		preferences = store == null ? Map.of() : new ConcurrentHashMap<>(store.load());
		writer = store == null ? null : Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, "UWUChat-player-save");
			thread.setDaemon(true);
			return thread;
		});
	}

	public StorageMode mode() {
		return mode;
	}

	public PlayerPreferences preferences(UUID playerId) {
		return remote == null ? preferences.getOrDefault(playerId, PlayerPreferences.EMPTY) : remote.preferences(playerId);
	}

	public boolean isEnabled(UUID playerId, boolean defaultEnabled) {
		return preferences(playerId).isEnabled(defaultEnabled);
	}

	public boolean ready(UUID playerId) {
		return remote == null || remote.ready(playerId);
	}

	public void join(UUID playerId) {
		if (remote != null) {
			remote.join(playerId);
		}
	}

	public void leave(UUID playerId) {
		if (remote != null) {
			remote.leave(playerId);
		}
	}

	public void sync(Player player) {
		if (remote != null) {
			remote.sync(player);
		}
	}

	public void update(UUID playerId, UnaryOperator<PlayerPreferences> change, CommandSender sender, Consumer<PlayerPreferences> saved) {
		if (remote != null) {
			remote.update(playerId, change, sender, saved);
			return;
		}
		PlayerPreferences previous = preferences(playerId);
		PlayerPreferences updated = change.apply(previous.withoutExpiredOverrides(System.currentTimeMillis()));
		if (updated.equals(previous)) {
			saved.accept(updated);
			return;
		}
		if (updated.equals(PlayerPreferences.EMPTY)) {
			preferences.remove(playerId);
		} else {
			preferences.put(playerId, updated);
		}
		revision++;
		saveIfNeeded();
		saved.accept(updated);
	}

	public void setPersistenceEnabled(boolean enabled) {
		if (remote != null) {
			return;
		}
		persistenceEnabled = enabled;
		if (!enabled && saveTask != null) {
			saveTask.cancel();
			saveTask = null;
		}
		saveIfNeeded();
	}

	private void saveIfNeeded() {
		if (!persistenceEnabled || revision <= savedRevision || saveTask != null
				|| (revision <= lastQueuedRevision && failedRevision != lastQueuedRevision)) {
			return;
		}
		saveTask = plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
			saveTask = null;
			if (persistenceEnabled && revision > savedRevision) {
				enqueueSnapshot();
			}
		}, 40L);
	}

	private void enqueueSnapshot() {
		Map<UUID, PlayerPreferences> snapshot = Map.copyOf(preferences);
		long writingRevision = revision;
		lastQueuedRevision = writingRevision;
		failedRevision = -1;
		// Writer keeps older snapshots from overwriting newer snapshots.
		writer.execute(() -> {
			try {
				store.save(snapshot);
				savedRevision = writingRevision;
				writeFailureLogged = false;
			} catch (IOException | RuntimeException exception) {
				failedRevision = writingRevision;
				if (!writeFailureLogged) {
					plugin.getLogger().log(Level.SEVERE,
							"Could not save " + mode.fileName() + "; pending player changes may be lost if the server stops.", exception);
					writeFailureLogged = true;
				}
				if (!closing) {
					scheduleRetry();
				}
			}
		});
	}

	private void scheduleRetry() {
		try {
			// Only a failed write schedules a retry. A newer successful save makes this task a non-op.
			plugin.getServer().getScheduler().runTaskLater(plugin, this::saveIfNeeded, 200L);
		} catch (IllegalPluginAccessException ignored) {
		}
	}

	@Override
	public void close() {
		if (remote != null) {
			remote.close();
			return;
		}
		closing = true;
		if (saveTask != null) {
			saveTask.cancel();
			saveTask = null;
		}
		if (persistenceEnabled && revision > savedRevision) {
			enqueueSnapshot();
		}
		writer.shutdown();
		try {
			if (!writer.awaitTermination(10, TimeUnit.SECONDS)) {
				plugin.getLogger().severe("Timed out waiting for " + mode.fileName() + "; the latest choices may not be saved.");
			} else if (persistenceEnabled && revision > savedRevision) {
				plugin.getLogger().severe("Some player choices could not be saved. Check the earlier file error.");
			}
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			plugin.getLogger().severe("Interrupted while saving " + mode.fileName() + "; the latest choices may not be saved.");
		}
	}
}
