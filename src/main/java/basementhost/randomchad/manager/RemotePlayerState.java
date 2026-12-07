package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.model.MariaDbSettings;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.service.MariaDbPlayerStore;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

final class RemotePlayerState implements AutoCloseable {
	private static final long SYNC_COOLDOWN_NANOS = TimeUnit.SECONDS.toNanos(2);
	private final UWUChatFork plugin;
	private final MariaDbPlayerStore store;
	private final Map<UUID, Profile> online = new ConcurrentHashMap<>();
	private final ScheduledThreadPoolExecutor worker;
	private volatile boolean closing;
	private boolean outageLogged;

	RemotePlayerState(UWUChatFork plugin, MariaDbSettings settings) {
		this.plugin = plugin;
		store = new MariaDbPlayerStore(settings);
		worker = new ScheduledThreadPoolExecutor(1, task -> Thread.ofPlatform().daemon().name("UWUChat-player-db").unstarted(task));
		worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
		worker.scheduleWithFixedDelay(() -> refresh(Map.copyOf(online)), settings.checkSeconds(), settings.checkSeconds(), TimeUnit.SECONDS);
	}

	void join(UUID player) {
		Profile profile = new Profile();
		online.put(player, profile);
		worker.execute(() -> refresh(Map.of(player, profile)));
	}

	void leave(UUID player) {
		online.remove(player);
	}

	boolean ready(UUID player) {
		Profile profile = online.get(player);
		return profile != null && profile.preferences != null;
	}

	PlayerPreferences preferences(UUID player) {
		Profile profile = online.get(player);
		PlayerPreferences preferences = profile == null ? null : profile.preferences;
		return preferences == null ? PlayerPreferences.EMPTY : preferences;
	}

	void sync(Player player) {
		UUID id = player.getUniqueId();
		Profile profile = online.get(id);
		if (profile == null) {
			player.sendMessage(plugin.getLanguageManager().getMessage("command.storage-loading"));
			return;
		}
		long now = System.nanoTime();
		if (profile.syncPending || now - profile.nextSyncNanos < 0) {
			player.sendMessage(plugin.getLanguageManager().getMessage("command.sync.busy"));
			return;
		}
		profile.syncPending = true;
		profile.nextSyncNanos = now + SYNC_COOLDOWN_NANOS;
		worker.execute(() -> {
			if (online.get(id) != profile) {
				return;
			}
			Map<UUID, PlayerPreferences> fetched = refresh(Map.of(id, profile));
			main(() -> {
				if (online.get(id) != profile) {
					return;
				}
				profile.syncPending = false;
				if (fetched == null) {
					player.sendMessage(plugin.getLanguageManager().getMessage(profile.preferences == null
							? "command.sync.failed-unloaded" : "command.sync.failed-cached"));
				} else {
					player.sendMessage(plugin.getLanguageManager().getMessage(fetched.containsKey(id)
							? "command.sync.loaded" : "command.sync.no-row"));
				}
			});
		});
	}

	void update(UUID player, UnaryOperator<PlayerPreferences> mutation, CommandSender sender, Consumer<PlayerPreferences> saved) {
		worker.execute(() -> {
			Profile profile = online.get(player);
			try {
				PlayerPreferences committed = store.update(player, mutation);
				if (profile != null) {
					profile.update(committed);
				}
				outageLogged = false;
				main(() -> saved.accept(committed));
			} catch (SQLException | RuntimeException exception) {
				unavailable(exception);
				main(() -> sender.sendMessage(plugin.getLanguageManager().getMessage("command.storage-failed")));
			}
		});
	}

	private Map<UUID, PlayerPreferences> refresh(Map<UUID, Profile> batch) {
		if (batch.isEmpty() || closing) {
			return Map.of();
		}
		try {
			Map<UUID, PlayerPreferences> fetched = store.load(batch.keySet());
			batch.forEach((id, profile) -> profile.update(fetched.getOrDefault(id, PlayerPreferences.EMPTY)));
			outageLogged = false;
			return fetched;
		} catch (SQLException | RuntimeException exception) {
			unavailable(exception);
			return null;
		}
	}

	private void unavailable(Exception exception) {
		if (!outageLogged) {
			plugin.getLogger().warning("UWUChat MariaDB player storage is unavailable (" + exception.getClass().getSimpleName() + ").");
			outageLogged = true;
		}
	}

	private void main(Runnable action) {
		if (!closing) {
			try {
				plugin.getServer().getScheduler().runTask(plugin, action);
			} catch (IllegalPluginAccessException ignored) {
				// Changes already committed in the database remain valid during shutdown.
			}
		}
	}

	@Override
	public void close() {
		closing = true;
		worker.shutdown();
		try {
			if (!worker.awaitTermination(8, TimeUnit.SECONDS)) {
				worker.shutdownNow();
				plugin.getLogger().warning("Timed out waiting for UWUChat MariaDB player writes.");
			}
		} catch (InterruptedException exception) {
			worker.shutdownNow();
			Thread.currentThread().interrupt();
		}
	}

	private static final class Profile {
		private volatile PlayerPreferences preferences;
		// Manual request state is only read and written on the server thread.
		private boolean syncPending;
		private long nextSyncNanos = System.nanoTime();

		private void update(PlayerPreferences newValue) {
			if (!newValue.equals(preferences)) {
				preferences = newValue;
			}
		}
	}
}
