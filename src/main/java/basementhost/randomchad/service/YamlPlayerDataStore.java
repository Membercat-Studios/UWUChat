package basementhost.randomchad.service;

import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.ColorSelection;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.util.AtomicFileUtil;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

public final class YamlPlayerDataStore implements PlayerDataStore {
	private static final int DATA_VERSION = 2;

	private final Path file;

	public YamlPlayerDataStore(Path file) {
		this.file = file;
	}

	@Override
	public Map<UUID, PlayerPreferences> load() throws IOException, InvalidConfigurationException {
		if (Files.notExists(file)) {
			return Map.of();
		}
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(Files.readString(file));
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException("players.yml: " + exception.getMessage(), exception);
		}
		Object dataVersion = yaml.get("data-version", 1);
		if (!Integer.valueOf(1).equals(dataVersion) && !Integer.valueOf(DATA_VERSION).equals(dataVersion)) {
			throw new IllegalArgumentException("players.yml: unsupported data-version");
		}
		Map<UUID, PlayerPreferences> result = new HashMap<>();
		ConfigurationSection players = getSection(yaml, "players");
		if (players != null) {
			for (String key : players.getKeys(false)) {
				if (!(players.get(key) instanceof Boolean enabled)) {
					throw new IllegalArgumentException("players.yml: players." + key + " must be true or false");
				}
				UUID id = parsePlayerId(key);
				result.put(id, result.getOrDefault(id, PlayerPreferences.EMPTY).withEnabled(enabled));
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
				UUID id = parsePlayerId(key);
				result.put(id, result.getOrDefault(id, PlayerPreferences.EMPTY)
						.withChance(new ChanceSetting(basisPoints, adminOverride)));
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
				UUID id = parsePlayerId(key);
				result.put(id, result.getOrDefault(id, PlayerPreferences.EMPTY)
						.withColor(new ColorSelection(preset, overwritten)));
			}
		}
		return result;
	}

	@Override
	public void save(Map<UUID, PlayerPreferences> snapshot) throws IOException {
		YamlConfiguration yaml = new YamlConfiguration();
		yaml.set("data-version", DATA_VERSION);
		ConfigurationSection players = yaml.createSection("players");
		ConfigurationSection chances = yaml.createSection("chances");
		Map<String, PlayerPreferences> sorted = new TreeMap<>();
		snapshot.forEach((id, preference) -> sorted.put(id.toString(), preference));
		sorted.forEach((id, preference) -> {
			players.set(id, preference.enabled());
			ChanceSetting chance = preference.chance();
			if (chance != null) {
				chances.set(id + ".basis-points", chance.basisPoints());
				chances.set(id + ".overwritten", chance.overwritten());
			}
			ColorSelection color = preference.color();
			if (color != null) {
				yaml.set("colors." + id, color.preset());
				if (color.overwritten()) {
					yaml.set("color-overrides." + id, true);
				}
			}
		});
		AtomicFileUtil.writeUtf8(file, yaml.saveToString());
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
			if (id.toString().equalsIgnoreCase(key)) {
				return id;
			}
			throw new IllegalArgumentException("Noncanonical UUID");
		} catch (IllegalArgumentException exception) {
			throw new IllegalArgumentException("players.yml: invalid player UUID " + key, exception);
		}
	}
}
