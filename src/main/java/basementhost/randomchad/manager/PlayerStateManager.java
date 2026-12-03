package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.ColorSelection;
import basementhost.randomchad.util.AtomicFileUtil;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitTask;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

public final class PlayerStateManager implements AutoCloseable {
	private static final int DATA_VERSION = 2;

	private final UWUChatFork plugin;
	private final Path dataFile;
	private final Map<UUID, Boolean> choices = new ConcurrentHashMap<>();
	private final Map<UUID, ChanceSetting> chances = new ConcurrentHashMap<>();
	private final Map<UUID, ColorSelection> colors = new HashMap<>();
	private final ExecutorService writer;
	private BukkitTask saveTask;
	private boolean persistenceEnabled;
	private long revision;
	private long lastQueuedRevision;
	private volatile long savedRevision;
	private volatile long failedRevision = -1;
	private boolean writeFailureLogged;
	private volatile boolean closing;

	public PlayerStateManager(UWUChatFork plugin, boolean persist) throws IOException, InvalidConfigurationException {
		this.plugin = plugin;
		dataFile = plugin.getDataFolder().toPath().resolve("players.yml");
		persistenceEnabled = persist;
		load();
		writer = Executors.newSingleThreadExecutor(task -> {
			Thread thread = new Thread(task, "UWUChat-player-save");
			thread.setDaemon(true);
			return thread;
		});
	}

	private void load() throws IOException, InvalidConfigurationException {
		if (!Files.exists(dataFile)) {
			return;
		}
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(Files.readString(dataFile));
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException("players.yml: " + exception.getMessage(), exception);
		}
		Object dataVersion = yaml.get("data-version", 1);
		if (!Integer.valueOf(1).equals(dataVersion) && !Integer.valueOf(DATA_VERSION).equals(dataVersion)) {
			throw new IllegalArgumentException("players.yml: unsupported data-version");
		}
		ConfigurationSection players = getSection(yaml, "players");
		if (players != null) {
			for (String key : players.getKeys(false)) {
				if (!(players.get(key) instanceof Boolean enabled)) {
					throw new IllegalArgumentException("players.yml: players." + key + " must be true or false");
				}
				choices.put(parsePlayerId(key), enabled);
			}
		}
		ConfigurationSection savedChances = getSection(yaml, "chances");
		if (savedChances != null) {
			for (String key : savedChances.getKeys(false)) {
				Object points = savedChances.get(key + ".basis-points");
				Object overwritten = savedChances.get(key + ".overwritten");
				if (!(points instanceof Integer basisPoints) || basisPoints < 0 || basisPoints > ChanceSetting.FULL_CHANCE
						|| !(overwritten instanceof Boolean adminOverride)) {
					throw new IllegalArgumentException("players.yml: invalid chance for " + key);
				}
				chances.put(parsePlayerId(key), new ChanceSetting(basisPoints, adminOverride));
			}
		}
		ConfigurationSection savedColors = getSection(yaml, "colors");
		ConfigurationSection colorOverrides = getSection(yaml, "color-overrides");
		if (savedColors != null) {
			for (String key : savedColors.getKeys(false)) {
				if (!(savedColors.get(key) instanceof String preset) || !ColorUtil.isPresetId(preset)) {
					throw new IllegalArgumentException("players.yml: invalid color preset for " + key);
				}
				Object override = colorOverrides == null ? false : colorOverrides.get(key, false);
				if (!(override instanceof Boolean overwritten)) {
					throw new IllegalArgumentException("players.yml: invalid color override for " + key);
				}
				colors.put(parsePlayerId(key), new ColorSelection(preset, overwritten));
			}
		}
	}

	private static ConfigurationSection getSection(YamlConfiguration yaml, String path) {
		ConfigurationSection section = yaml.getConfigurationSection(path);
		if (section == null && yaml.contains(path)) {
			throw new IllegalArgumentException("players.yml: " + path + " must be a section");
		}
		return section;
	}

	private static UUID parsePlayerId(String key) {
		try {
			UUID id = UUID.fromString(key);
			if (!id.toString().equalsIgnoreCase(key)) {
				throw new IllegalArgumentException("Noncanonical UUID");
			}
			return id;
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("players.yml: invalid player UUID " + key, exception);
		}
	}

	public boolean isEnabled(UUID playerId, boolean defaultEnabled) {
		return choices.getOrDefault(playerId, defaultEnabled);
	}

	public ChanceSetting getChance(UUID playerId) {
		return chances.get(playerId);
	}

	public ColorSelection getColor(UUID playerId) {
		return colors.get(playerId);
	}

	// Mutations and YAML serialization run on the server thread.
	public void setEnabled(UUID playerId, boolean enabled) {
		if (!Objects.equals(choices.put(playerId, enabled), enabled)) {
			markChanged();
		}
	}

	public void setChance(UUID playerId, ChanceSetting chance) {
		if (!chance.equals(chances.put(playerId, chance))) {
			markChanged();
		}
	}

	public void setColor(UUID playerId, ColorSelection selection) {
		ColorSelection previous = selection == null ? colors.remove(playerId) : colors.put(playerId, selection);
		if (!Objects.equals(previous, selection)) {
			markChanged();
		}
	}

	private void markChanged() {
		revision++;
		saveIfNeeded();
	}

	public void setPersistenceEnabled(boolean enabled) {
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
		YamlConfiguration yaml = new YamlConfiguration();
		yaml.set("data-version", DATA_VERSION);
		yaml.createSection("players");
		Map<String, Boolean> sorted = new TreeMap<>();
		choices.forEach((id, enabled) -> sorted.put(id.toString(), enabled));
		sorted.forEach((id, enabled) -> yaml.set("players." + id, enabled));
		yaml.createSection("chances");
		new TreeMap<>(chances).forEach((id, chance) -> {
			String path = "chances." + id;
			yaml.set(path + ".basis-points", chance.basisPoints());
			yaml.set(path + ".overwritten", chance.overwritten());
		});
		new TreeMap<>(colors).forEach((id, selection) -> {
			yaml.set("colors." + id, selection.preset());
			if (selection.overwritten()) {
				yaml.set("color-overrides." + id, true);
			}
		});
		String serialized = yaml.saveToString();
		long writingRevision = revision;
		lastQueuedRevision = writingRevision;
		failedRevision = -1;
		// Writer keeps older snapshots from overwriting newer snapshots.
		writer.execute(() -> {
			try {
				AtomicFileUtil.writeUtf8(dataFile, serialized);
				savedRevision = writingRevision;
				writeFailureLogged = false;
			} catch (IOException exception) {
				failedRevision = writingRevision;
				if (!writeFailureLogged) {
					plugin.getLogger().log(Level.SEVERE, "Could not save players.yml; pending changes will be retried.", exception);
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
				plugin.getLogger().severe("Timed out waiting for players.yml writes; the latest choices may not be saved.");
			} else if (persistenceEnabled && revision > savedRevision) {
				plugin.getLogger().severe("Some player choices could not be saved. Check the earlier file error.");
			}
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			plugin.getLogger().severe("Interrupted while saving players.yml; the latest choices may not be saved.");
		}
	}
}
