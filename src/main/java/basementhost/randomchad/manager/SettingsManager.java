package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.RuntimeSnapshot;
import basementhost.randomchad.model.StorageMode;
import basementhost.randomchad.model.TranslationColor;
import basementhost.randomchad.model.TranslationColor.Group;
import basementhost.randomchad.model.TranslationColor.Paint;
import basementhost.randomchad.model.TranslationColor.Rainbow;
import basementhost.randomchad.model.TranslationColor.WeightedPaint;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.model.UwuSettings.TranslationOptions;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class SettingsManager {
	private final UWUChatFork plugin;
	private volatile RuntimeSnapshot current;

	public SettingsManager(UWUChatFork plugin) {
		this.plugin = plugin;
	}

	public RuntimeSnapshot prepare(LanguageManager languages) throws IOException, InvalidConfigurationException {
		YamlConfiguration defaults = new YamlConfiguration();
		try (InputStream input = plugin.getResource("config.yml")) {
			if (input == null) {
				throw new IOException("Bundled config.yml is missing");
			}
			defaults.loadFromString(new String(input.readAllBytes(), StandardCharsets.UTF_8));
		}
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(Files.readString(plugin.getDataFolder().toPath().resolve("config.yml")));
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException("config.yml: " + exception.getMessage(), exception);
		}
		for (String section : List.of("translation", "player-settings", "storage", "rewards")) {
			if (yaml.contains(section) && !yaml.isConfigurationSection(section)) {
				throw invalid(section, "a configuration section");
			}
		}
		Values values = new Values(yaml, defaults);
		if (values.integer("config-version", 1, Integer.MAX_VALUE) != 1) {
			throw invalid("config-version", "the supported version 1");
		}
		List<String> commands = new ArrayList<>();
		for (String configured : values.strings("uwu-commands")) {
			String command = configured.trim();
			if (command.isEmpty() || command.startsWith("/") || command.contains("\n") || command.contains("\r")) {
				throw invalid("uwu-commands", "nonempty, single-line console commands without a leading slash");
			}
			commands.add(command);
		}
		Map<String, Paint> colors = values.colors("translation-colors");
		Map<String, TranslationColor> colorOptions = new HashMap<>(colors);
		colorOptions.putAll(values.colorGroups("translation-color-groups", colors));
		UwuSettings settings = new UwuSettings(
				values.bool("enable"), values.string("lang").trim(),
				values.integer("high-translation-chance", 0, 100),
				values.integer("medium-translation-chance", 0, 100),
				values.integer("low-translation-chance", 0, 100),
				new TranslationOptions(values.bool("translation.enabled"), values.bool("translation.replace-r-and-l"),
						values.bool("translation.insert-uwu-before-punctuation"), values.bool("translation.suffix-enabled"),
						values.bool("translation.protect-urls"), values.bool("translation.protect-emails")),
				ColorUtil.parse(values.string("translation-color"), "translation-color"),
				colorOptions, values.strings("suffixes"),
				values.bool("player-settings.default-enabled"), values.bool("player-settings.persist"),
				StorageMode.parse(values.string("storage.mode")), values.bool("storage.migrate-yaml"),
				values.bool("rewards.enabled"), values.integer("rewards.cooldown-seconds", 0, Integer.MAX_VALUE),
				commands, values.bool("debug")
		);
		LanguageManager.LanguageBundle language = languages.prepare(settings.language());
		if (yaml.contains("brewery-hook")) {
			plugin.getLogger().warning("brewery-hook is obsolete and ignored; Brewery integration is not included.");
		}
		return new RuntimeSnapshot(settings, language, current == null ? 1 : current.revision() + 1);
	}

	// Configuration and language become visible together through this single volatile publication.
	public void publish(RuntimeSnapshot prepared) {
		current = Objects.requireNonNull(prepared, "prepared");
	}

	public RuntimeSnapshot snapshot() {
		return current;
	}

	private static IllegalArgumentException invalid(String path, String expected) {
		return new IllegalArgumentException("config.yml: " + path + " must be " + expected);
	}

	private record Values(YamlConfiguration yaml, YamlConfiguration defaults) {
		private Object value(String path) {
			return yaml.contains(path) ? yaml.get(path) : defaults.get(path);
		}

		private boolean bool(String path) {
			if (!(value(path) instanceof Boolean result)) {
				throw invalid(path, "true or false");
			}
			return result;
		}

		private int integer(String path, int minimum, int maximum) {
			Object raw = value(path);
			if (!(raw instanceof Integer) && !(raw instanceof Long)) {
				throw invalid(path, "a whole number from " + minimum + " to " + maximum);
			}
			long number = ((Number) raw).longValue();
			if (number < minimum || number > maximum) {
				throw invalid(path, "a whole number from " + minimum + " to " + maximum);
			}
			return (int) number;
		}

		private String string(String path) {
			if (!(value(path) instanceof String result)) {
				throw invalid(path, "a string");
			}
			return result;
		}

		private List<String> strings(String path) {
			if (!(value(path) instanceof List<?> entries)) {
				throw invalid(path, "a list of strings");
			}
			List<String> result = new ArrayList<>();
			for (Object entry : entries) {
				if (!(entry instanceof String text)) {
					throw invalid(path, "a list containing only strings");
				}
				result.add(text);
			}
			return result;
		}

		private Map<String, Paint> colors(String path) {
			if (!(value(path) instanceof ConfigurationSection section)) {
				throw invalid(path, "a map of color names to values (or {} for no presets)");
			}
			Map<String, Paint> colors = new HashMap<>();
			for (String id : section.getKeys(false)) {
				String colorPath = path + "." + id;
				validateColorId(id, colorPath);
				if (!(section.get(id) instanceof String configured)) {
					throw invalid(colorPath, "a color string");
				}
				colors.put(id, ColorUtil.parse(configured, colorPath));
			}
			colors.putIfAbsent(ColorUtil.RAINBOW_PRESET, Rainbow.INSTANCE);
			return colors;
		}

		private Map<String, Group> colorGroups(String path, Map<String, Paint> colors) {
			if (!(value(path) instanceof ConfigurationSection section)) {
				throw invalid(path, "a map of group names to weighted colors (or {} for no groups)");
			}
			boolean explicit = yaml.contains(path);
			Map<String, Group> groups = new HashMap<>();
			for (String id : section.getKeys(false)) {
				String groupPath = path + "." + id;
				validateColorId(id, groupPath);
				ConfigurationSection weights = section.getConfigurationSection(id);
				if (weights == null || weights.getKeys(false).isEmpty()) {
					throw invalid(groupPath, "a nonempty map of colors to positive weights");
				}
				// Existing custom palettes may not contain the colors used by bundled groups.
				if (!explicit && (colors.containsKey(id) || !colors.keySet().containsAll(weights.getKeys(false)))) {
					continue;
				}
				if (colors.containsKey(id)) {
					throw invalid(groupPath, "a group name different from the existing color names");
				}
				List<WeightedPaint> members = new ArrayList<>();
				for (String color : weights.getKeys(false)) {
					String weightPath = groupPath + "." + color;
					Paint paint = colors.get(color);
					if (paint == null) {
						throw invalid(weightPath, "a color from translation-colors or rainbow");
					}
					if (!(weights.get(color) instanceof Integer weight) || weight <= 0) {
						throw invalid(weightPath, "a positive whole number");
					}
					members.add(new WeightedPaint(paint, weight));
				}
				groups.put(id, new Group(members));
			}
			return groups;
		}

		private static void validateColorId(String id, String path) {
			if (!ColorUtil.isPresetId(id) || "overwrite".equals(id)) {
				throw invalid(path, "an ID of up to 32 lowercase letters, digits, hyphens or underscores, "
						+ "starting with a letter (default and overwrite are reserved)");
			}
		}
	}
}
