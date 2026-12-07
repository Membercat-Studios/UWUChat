package basementhost.randomchad.manager;

import basementhost.randomchad.model.PlayerMenuSettings.DialogueDisplay;
import basementhost.randomchad.model.PlayerMenuSettings.DialogueLabel;
import basementhost.randomchad.model.TranslationColor;
import basementhost.randomchad.model.TranslationColor.Group;
import basementhost.randomchad.model.TranslationColor.Paint;
import basementhost.randomchad.model.TranslationColor.Rainbow;
import basementhost.randomchad.model.TranslationColor.WeightedPaint;
import basementhost.randomchad.util.AtomicFileUtil;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ColorSettingsLoader {
	private static final String FILE = "colors.yml";
	private static final String DEFAULT_COLOR = "default-translation-color";
	private static final String LEGACY_DEFAULT_COLOR = "translation-color";
	private static final String PRESETS = "translation-colors";
	private static final String GROUPS = "translation-color-groups";
	private static final String DIALOGUE_DISPLAY = "dialogue-display";
	private static final String EXAMPLE = "sunset";
	private static final List<String> PALETTE_KEYS = List.of(DEFAULT_COLOR, PRESETS, GROUPS);

	private ColorSettingsLoader() {
	}

	static Settings load(Path directory, String bundled, ConfigurationSection legacy) throws IOException, InvalidConfigurationException {
		Path file = directory.resolve(FILE);
		YamlConfiguration defaults = readYaml(bundled, "Bundled " + FILE);
		boolean create = Files.notExists(file);
		YamlConfiguration existing = create ? null : readYaml(Files.readString(file), FILE);
		if (existing != null && (existing.contains("config-version") || existing.contains("fallback-icon")
				|| hasPaletteKeys(existing))) {
			boolean renamed = !existing.contains(DEFAULT_COLOR) && existing.contains(LEGACY_DEFAULT_COLOR);
			if (renamed) {
				existing.set(DEFAULT_COLOR, existing.get(LEGACY_DEFAULT_COLOR));
				existing.setComments(DEFAULT_COLOR, existing.getComments(LEGACY_DEFAULT_COLOR));
				existing.setInlineComments(DEFAULT_COLOR, existing.getInlineComments(LEGACY_DEFAULT_COLOR));
				existing.set(LEGACY_DEFAULT_COLOR, null);
			}
			Settings settings = settings(existing, defaults);
			if (renamed) {
				AtomicFileUtil.writeUtf8(file, existing.saveToString());
			}
			return settings;
		}

		YamlConfiguration migrated = readYaml(bundled, "Bundled " + FILE);
		for (String key : PALETTE_KEYS) {
			copy(legacy, migrated, key);
		}
		if (!legacy.contains(DEFAULT_COLOR) && legacy.contains(LEGACY_DEFAULT_COLOR)) {
			migrated.set(DEFAULT_COLOR, legacy.get(LEGACY_DEFAULT_COLOR));
		}
		addExampleAndPruneGroups(migrated, defaults, legacy);

		Object fallback = legacyFallback(directory, legacy);
		if (fallback != null) {
			migrated.set("fallback-icon", fallback);
		}
		if (existing != null) {
			migrated.set("icons", null);
			copy(existing, migrated, "icons");
			copy(existing, migrated, DIALOGUE_DISPLAY);
		}
		Settings settings = settings(migrated, defaults);
		if (create) {
			boolean unchanged = fallback == null && !hasPaletteKeys(legacy);
			Files.writeString(file, unchanged ? bundled : migrated.saveToString(), StandardOpenOption.CREATE_NEW);
		} else {
			AtomicFileUtil.writeUtf8(file, migrated.saveToString());
		}
		return settings;
	}

	private static boolean hasPaletteKeys(ConfigurationSection yaml) {
		return yaml.contains(LEGACY_DEFAULT_COLOR) || PALETTE_KEYS.stream().anyMatch(yaml::contains);
	}

	private static void addExampleAndPruneGroups(YamlConfiguration migrated, YamlConfiguration defaults, ConfigurationSection legacy) {
		ConfigurationSection presets = migrated.getConfigurationSection(PRESETS);
		ConfigurationSection groups = migrated.getConfigurationSection(GROUPS);
		if (presets == null || groups == null) {
			return;
		}
		if (legacy.contains(PRESETS)) {
			if (!presets.getKeys(false).isEmpty() && !presets.contains(EXAMPLE) && !groups.contains(EXAMPLE)) {
				presets.set(EXAMPLE, defaults.get(PRESETS + "." + EXAMPLE));
			}
		} else if (groups.contains(EXAMPLE)) {
			// Old groups can already use the name of the new example.
			presets.set(EXAMPLE, null);
		}
		if (!legacy.contains(GROUPS)) {
			Set<String> names = presets.getKeys(false);
			for (String group : groups.getKeys(false)) {
				ConfigurationSection members = groups.getConfigurationSection(group);
				if (members != null && (names.contains(group) || members.getKeys(false).stream()
						.anyMatch(name -> !names.contains(name) && !ColorUtil.RAINBOW_PRESET.equals(name)))) {
					groups.set(group, null);
				}
			}
		}
	}

	private static Object legacyFallback(Path directory, ConfigurationSection legacy) throws IOException, InvalidConfigurationException {
		Path guiFile = directory.resolve("gui.yml");
		if (!Files.notExists(guiFile)) {
			YamlConfiguration gui = readYaml(Files.readString(guiFile), "gui.yml");
			if (gui.contains("colors.option-icon")) {
				return gui.get("colors.option-icon");
			}
		}
		return legacy.get("menu.buttons.colors.icon");
	}

	private static void copy(ConfigurationSection source, YamlConfiguration target, String key) {
		if (source.contains(key)) {
			Object value = source.get(key);
			if (value instanceof ConfigurationSection section) {
				target.createSection(key, entries(section));
			} else {
				target.set(key, value);
			}
		}
	}

	private static Map<String, Object> entries(ConfigurationSection section) {
		Map<String, Object> values = new LinkedHashMap<>();
		section.getValues(false).forEach((key, value) ->
				values.put(key, value instanceof ConfigurationSection child ? entries(child) : value));
		return values;
	}

	private static YamlConfiguration readYaml(String text, String name) throws InvalidConfigurationException {
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(text);
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException(name + ": " + exception.getMessage(), exception);
		}
		return yaml;
	}

	private static Settings settings(YamlConfiguration yaml, YamlConfiguration defaults) {
		yaml.setDefaults(defaults);
		if (!Integer.valueOf(1).equals(yaml.get("config-version"))) {
			throw invalid("config-version", "the supported version 1");
		}
		Paint defaultColor = ColorUtil.parse(yaml.get(DEFAULT_COLOR), DEFAULT_COLOR);
		Map<String, TranslationColor> options = sharedPresets(yaml);
		Map<String, Material> icons = new HashMap<>();
		if (yaml.contains("icons", true)) {
			ConfigurationSection section = section(yaml, "icons");
			for (String preset : section.getKeys(false)) {
				if (!ColorUtil.DEFAULT_PRESET.equals(preset)) {
					validateId(preset, "icons." + preset);
				}
				icons.put(preset, readIcon(FILE, "icons." + preset, section.get(preset)));
			}
		}
		return new Settings(defaultColor, Map.copyOf(options), readIcon(FILE, "fallback-icon", yaml.get("fallback-icon")),
				Map.copyOf(icons), dialogueDisplay(yaml));
	}

	private static DialogueDisplay dialogueDisplay(YamlConfiguration yaml) {
		ConfigurationSection display = section(yaml, DIALOGUE_DISPLAY);
		String buttonPath = DIALOGUE_DISPLAY + ".button";
		DialogueLabel button = display.contains("button")
				? dialogueLabel(section(yaml, buttonPath), buttonPath) : DialogueLabel.DEFAULT;
		Map<String, DialogueLabel> labels = new HashMap<>();
		if (display.contains("presets")) {
			String listPath = DIALOGUE_DISPLAY + ".presets";
			ConfigurationSection entries = section(yaml, listPath);
			for (String preset : entries.getKeys(false)) {
				String path = listPath + "." + preset;
				if (!ColorUtil.DEFAULT_PRESET.equals(preset)) {
					validateId(preset, path);
				}
				labels.put(preset, dialogueLabel(section(yaml, path), path));
			}
		}
		return new DialogueDisplay(button, labels);
	}

	private static DialogueLabel dialogueLabel(ConfigurationSection section, String path) {
		String text = optionalLabelField(section, "text", path);
		String color = optionalLabelField(section, "color", path);
		return new DialogueLabel(text, color.isBlank() ? null : ColorUtil.parseTextColor(color, path + ".color"));
	}

	private static String optionalLabelField(ConfigurationSection section, String field, String path) {
		Object value = section.get(field, "");
		if (!(value instanceof String text) || text.codePoints().anyMatch(Character::isISOControl)) {
			throw invalid(path + "." + field, "a single-line string");
		}
		return text;
	}

	static Map<String, TranslationColor> sharedPresets(YamlConfiguration yaml) {
		Map<String, Paint> paints = presets(yaml);
		Map<String, TranslationColor> options = new HashMap<>(paints);
		options.putAll(groups(yaml, paints));
		return options;
	}

	private static Map<String, Paint> presets(YamlConfiguration yaml) {
		ConfigurationSection section = section(yaml, PRESETS);
		Map<String, Paint> paints = new HashMap<>();
		for (String id : section.getKeys(false)) {
			String path = PRESETS + "." + id;
			validateId(id, path);
			paints.put(id, ColorUtil.parse(section.get(id), path));
		}
		paints.putIfAbsent(ColorUtil.RAINBOW_PRESET, Rainbow.INSTANCE);
		return paints;
	}

	private static Map<String, Group> groups(YamlConfiguration yaml, Map<String, Paint> paints) {
		ConfigurationSection section = section(yaml, GROUPS);
		boolean explicit = yaml.contains(GROUPS, true);
		Map<String, Group> result = new HashMap<>();
		for (String id : section.getKeys(false)) {
			String path = GROUPS + "." + id;
			validateId(id, path);
			ConfigurationSection weights = section.getConfigurationSection(id);
			if (weights == null || weights.getKeys(false).isEmpty()) {
				throw invalid(path, "a nonempty map of colors to positive weights");
			}
			if (!explicit && (paints.containsKey(id) || !paints.keySet().containsAll(weights.getKeys(false)))) {
				continue;
			}
			if (paints.containsKey(id)) {
				throw invalid(path, "a name different from the existing color presets");
			}
			List<WeightedPaint> members = new ArrayList<>();
			for (String member : weights.getKeys(false)) {
				String weightPath = path + "." + member;
				Paint paint = paints.get(member);
				if (paint == null) {
					throw invalid(weightPath, "a color from " + PRESETS + " or rainbow");
				}
				if (!(weights.get(member) instanceof Integer weight) || weight <= 0) {
					throw invalid(weightPath, "a positive whole number");
				}
				members.add(new WeightedPaint(paint, weight));
			}
			result.put(id, new Group(members));
		}
		return result;
	}

	private static ConfigurationSection section(YamlConfiguration yaml, String path) {
		if (!(yaml.get(path) instanceof ConfigurationSection section)) {
			throw invalid(path, "a configuration section");
		}
		return section;
	}

	private static void validateId(String id, String path) {
		if (!ColorUtil.isPresetId(id) || "overwrite".equals(id)) {
			throw invalid(path, "an ID of up to 32 lowercase letters, digits, hyphens or underscores, "
					+ "starting with a letter (default and overwrite are reserved)");
		}
	}

	static Material readIcon(String source, String path, Object configured) {
		Material icon = configured instanceof String name ? Material.matchMaterial(name.trim()) : null;
		if (icon == null || !icon.isItem() || icon.isAir()) {
			throw new IllegalArgumentException(source + ": " + path + " must be a valid item material other than air");
		}
		return icon;
	}

	private static IllegalArgumentException invalid(String path, String expected) {
		return new IllegalArgumentException(FILE + ": " + path + " must be " + expected);
	}

	record Settings(Paint defaultColor, Map<String, TranslationColor> presets, Material fallbackIcon, Map<String, Material> icons,
			DialogueDisplay dialogueDisplay) {
	}
}
