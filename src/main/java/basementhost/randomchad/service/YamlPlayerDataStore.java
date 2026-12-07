package basementhost.randomchad.service;

import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.ColorSelection;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.TimedOverride;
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
	private static final int DATA_VERSION = 3;

	private final Path file;

	public YamlPlayerDataStore(Path file) {
		this.file = file;
	}

	@Override
	public Map<UUID, PlayerPreferences> load() throws IOException, InvalidConfigurationException {
		if (Files.notExists(file)) {
			return Map.of();
		}
		return decode(Files.readString(file));
	}

	static Map<UUID, PlayerPreferences> decode(String source) throws InvalidConfigurationException {
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(source);
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException("players.yml: " + exception.getMessage(), exception);
		}
		Object dataVersion = yaml.get("data-version", 1);
		if (!(dataVersion instanceof Integer version) || version < 1 || version > DATA_VERSION) {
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
		ConfigurationSection timedChances = getSection(yaml, "timed-chances");
		if (timedChances != null) {
			for (String key : timedChances.getKeys(false)) {
				Object points = timedChances.get(key + ".basis-points");
				if (!(points instanceof Integer basisPoints) || basisPoints < 0 || basisPoints > ChanceSetting.FULL_CHANCE) {
					throw new IllegalArgumentException("players.yml: invalid timed chance for " + key);
				}
				long expiresAt = readExpiration(timedChances, key);
				UUID id = parsePlayerId(key);
				result.put(id, result.getOrDefault(id, PlayerPreferences.EMPTY)
						.withTimedChance(new TimedOverride<>(new ChanceSetting(basisPoints, true), expiresAt)));
			}
		}
		ConfigurationSection timedColors = getSection(yaml, "timed-colors");
		if (timedColors != null) {
			for (String key : timedColors.getKeys(false)) {
				if (!(timedColors.get(key + ".preset") instanceof String preset)
						|| !(ColorUtil.DEFAULT_PRESET.equals(preset) || ColorUtil.isPresetId(preset))) {
					throw new IllegalArgumentException("players.yml: invalid timed color preset for " + key);
				}
				long expiresAt = readExpiration(timedColors, key);
				UUID id = parsePlayerId(key);
				result.put(id, result.getOrDefault(id, PlayerPreferences.EMPTY)
						.withTimedColor(new TimedOverride<>(preset, expiresAt)));
			}
		}
		return result;
	}

	@Override
	public void save(Map<UUID, PlayerPreferences> snapshot) throws IOException {
		AtomicFileUtil.writeUtf8(file, encode(snapshot));
	}

	static String encode(Map<UUID, PlayerPreferences> snapshot) {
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
			TimedOverride<ChanceSetting> timedChance = preference.timedChance();
			if (timedChance != null) {
				yaml.set("timed-chances." + id + ".basis-points", timedChance.value().basisPoints());
				yaml.set("timed-chances." + id + ".expires-at-ms", timedChance.expiresAtMillis());
			}
			TimedOverride<String> timedColor = preference.timedColor();
			if (timedColor != null) {
				yaml.set("timed-colors." + id + ".preset", timedColor.value());
				yaml.set("timed-colors." + id + ".expires-at-ms", timedColor.expiresAtMillis());
			}
		});
		return yaml.saveToString();
	}

	private static long readExpiration(ConfigurationSection section, String key) {
		Object value = section.get(key + ".expires-at-ms");
		if ((value instanceof Integer || value instanceof Long) && ((Number) value).longValue() > 0) {
			return ((Number) value).longValue();
		}
		throw new IllegalArgumentException("players.yml: invalid expiration in " + section.getName() + " for " + key);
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
