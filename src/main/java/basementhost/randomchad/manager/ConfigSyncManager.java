package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.model.MariaDbSettings;
import basementhost.randomchad.model.RuntimeSnapshot;
import basementhost.randomchad.service.MariaDbConfigStore;
import basementhost.randomchad.service.MariaDbConfigStore.Poll;
import basementhost.randomchad.service.MariaDbConfigStore.Snapshot;
import basementhost.randomchad.util.AtomicFileUtil;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.sql.SQLException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class ConfigSyncManager implements AutoCloseable {
	private final UWUChatFork plugin;
	private final MariaDbSettings settings;
	private final UUID serverId;
	private final MariaDbConfigStore store;
	private final Path cache;
	private final String cacheScope;
	private final ScheduledThreadPoolExecutor worker;
	private volatile RuntimeSnapshot local;
	private volatile Snapshot applied;
	private volatile long seenVersion;
	private volatile UUID leader;
	private volatile long databaseVersion;
	private volatile boolean connected;
	private volatile boolean closed;
	private boolean jobPending;
	private boolean outageLogged;

	public ConfigSyncManager(UWUChatFork plugin, RuntimeSnapshot local) throws IOException {
		this.plugin = plugin;
		this.local = local;
		settings = local.settings().mariaDb();
		Path directory = plugin.getDataFolder().toPath();
		Path identity = directory.resolve("config-sync-server-id");
		if (Files.notExists(identity)) {
			Files.writeString(identity, UUID.randomUUID().toString(), StandardOpenOption.CREATE_NEW);
		}
		serverId = UUID.fromString(Files.readString(identity).trim());
		store = new MariaDbConfigStore(settings, serverId);
		cache = directory.resolve("config-sync-cache.yml");
		cacheScope = settings.connectionUrl() + "#" + settings.group();
		worker = new ScheduledThreadPoolExecutor(1, task -> Thread.ofPlatform().daemon().name("UWUChat-config-sync").unstarted(task));
		worker.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
	}

	public RuntimeSnapshot restore() {
		if (Files.exists(cache)) {
			try {
				if (Files.size(cache) > SharedConfigCodec.MAX_BYTES * 2L) {
					throw new IOException("Configuration cache is too large.");
				}
				YamlConfiguration yaml = new YamlConfiguration();
				yaml.loadFromString(Files.readString(cache));
				String payload = yaml.getString("payload");
				long version = yaml.getLong("version");
				if (cacheScope.equals(yaml.getString("scope")) && version > 0 && payload != null) {
					RuntimeSnapshot restored = plugin.getSettingsManager().withShared(local, payload);
					applied = new Snapshot(version, payload);
					seenVersion = version;
					return restored;
				}
			} catch (IOException | InvalidConfigurationException | IllegalArgumentException exception) {
				plugin.getLogger().warning("Ignoring invalid UWUChat shared configuration cache.");
			}
		}
		return local;
	}

	public void start() {
		worker.scheduleWithFixedDelay(this::poll, 0, settings.checkSeconds(), TimeUnit.SECONDS);
	}

	public RuntimeSnapshot reloadLocal(RuntimeSnapshot replacement) throws IOException, InvalidConfigurationException {
		RuntimeSnapshot effective = applied == null ? replacement : plugin.getSettingsManager().withShared(replacement, applied.payload());
		local = replacement;
		return effective;
	}

	public void status(CommandSender sender) {
		String role = !connected ? "offline" : serverId.equals(leader) ? "leader" : "follower";
		sender.sendMessage(plugin.getLanguageManager().getMessage("config-sync.status", Map.of("group", settings.group(),
				"role", plugin.getLanguageManager().plain("config-sync.role." + role), "priority", Integer.toString(settings.priority()),
				"applied", Long.toString(applied == null ? 0 : applied.version()), "latest", Long.toString(databaseVersion))));
	}

	public void publish(CommandSender sender, String draft) {
		request(sender, draft, 0);
	}

	public void rollback(CommandSender sender, long version) {
		request(sender, null, version);
	}

	private void request(CommandSender sender, String draft, long rollbackVersion) {
		if (jobPending) {
			message(sender, "config-sync.busy", Map.of());
			return;
		}
		jobPending = true;
		worker.execute(() -> {
			try {
				String payload = draft;
				if (rollbackVersion > 0) {
					Snapshot history = store.history(rollbackVersion);
					if (history == null) {
						finish(sender, "config-sync.missing", Map.of("version", Long.toString(rollbackVersion)));
						return;
					}
					payload = history.payload();
				}
				validate(payload);
				Snapshot published = store.publish(payload, seenVersion);
				if (published == null) {
					finish(sender, "config-sync.not-leader", Map.of());
					return;
				}
				connected = true;
				leader = serverId;
				databaseVersion = published.version();
				seenVersion = published.version();
				main(() -> {
					jobPending = false;
					accept(published);
					message(sender, "config-sync.published", Map.of("version", Long.toString(published.version())));
				});
			} catch (IOException | InvalidConfigurationException | SQLException | RuntimeException exception) {
				plugin.getLogger().warning("UWUChat configuration publish failed (" + exception.getClass().getSimpleName() + ").");
				finish(sender, "config-sync.failed", Map.of());
			}
		});
	}

	private void finish(CommandSender sender, String key, Map<String, String> placeholders) {
		main(() -> {
			jobPending = false;
			message(sender, key, placeholders);
		});
	}

	private void message(CommandSender sender, String key, Map<String, String> placeholders) {
		sender.sendMessage(plugin.getLanguageManager().getMessage(key, placeholders));
	}

	private void poll() {
		try {
			Poll result = store.poll(seenVersion, local.localDraft());
			connected = true;
			outageLogged = false;
			leader = result.leader();
			databaseVersion = result.version();
			if (result.snapshot() != null) {
				seenVersion = result.snapshot().version();
				main(() -> accept(result.snapshot()));
			}
		} catch (SQLException | RuntimeException exception) {
			if (!outageLogged) {
				plugin.getLogger().warning("UWUChat configuration polling is unavailable (" + exception.getClass().getSimpleName()
						+ "). Retaining the last valid settings.");
				outageLogged = true;
			}
			connected = false;
		}
	}

	private void validate(String payload) throws IOException, InvalidConfigurationException {
		if (payload == null) {
			throw new IOException("Missing or oversized shared configuration payload.");
		}
		plugin.getSettingsManager().withShared(local, payload);
	}

	private void accept(Snapshot snapshot) {
		if (applied != null && snapshot.version() <= applied.version()) {
			return;
		}
		try {
			if (snapshot.payload() == null) {
				throw new IOException("Missing or oversized shared configuration payload.");
			}
			RuntimeSnapshot accepted = plugin.getSettingsManager().withShared(local, snapshot.payload());
			plugin.applySettings(accepted);
			applied = snapshot;
			YamlConfiguration yaml = new YamlConfiguration();
			yaml.set("scope", cacheScope);
			yaml.set("version", snapshot.version());
			yaml.set("payload", snapshot.payload());
			try {
				AtomicFileUtil.writeUtf8(cache, yaml.saveToString());
			} catch (IOException exception) {
				plugin.getLogger().warning("Could not save UWUChat configuration cache for restart recovery.");
			}
		} catch (IOException | InvalidConfigurationException | IllegalArgumentException exception) {
			plugin.getLogger().warning("Rejected UWUChat configuration version " + snapshot.version() + ". Retaining the last valid settings.");
		}
	}

	private void main(Runnable action) {
		if (!closed) {
			try {
				plugin.getServer().getScheduler().runTask(plugin, () -> {
					if (!closed) {
						action.run();
					}
				});
			} catch (IllegalPluginAccessException ignored) {
				// Disable may race a completed database operation.
			}
		}
	}

	@Override
	public void close() {
		closed = true;
		if (connected) {
			worker.execute(() -> {
				try {
					store.leave();
				} catch (SQLException ignored) {
					// The lease expires if the database cannot be reached during shutdown.
				}
			});
		}
		worker.shutdown();
		try {
			if (!worker.awaitTermination(8, TimeUnit.SECONDS)) {
				worker.shutdownNow();
			}
		} catch (InterruptedException exception) {
			worker.shutdownNow();
			Thread.currentThread().interrupt();
		}
	}
}
