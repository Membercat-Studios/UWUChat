package basementhost.randomchad.manager;

import basementhost.randomchad.model.TranslationColor;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class SharedConfigCodec {
	static final int MAX_BYTES = 1_048_576;
	static final List<String> STYLE_KEYS = List.of("enabled", "insert-uwu-before-punctuation", "suffix-enabled",
			"protect-urls", "protect-emails");
	private static final List<String> CHANCE_KEYS = List.of("high-translation-chance", "medium-translation-chance", "low-translation-chance");
	private static final List<String> RULE_KEYS = List.of("suffixes", "hint-characters", "hint-words", "replacements");
	private static final List<String> LANGUAGES = List.of("ja", "zh-hant", "zh-hans", "en");
	private static final Set<String> PALETTE_KEYS = Set.of("default-translation-color", "translation-colors", "translation-color-groups");
	private static final List<String> TRANSFORM_KEYS = List.of("priority", "fallback-to-english", "ending-variants");
	private static final List<String> MARK_KEYS = List.of("marks", "required", "insert-before");

	private SharedConfigCodec() {
	}

	static String capture(YamlConfiguration config, YamlConfiguration colors, YamlConfiguration rules,
			Map<String, TranslationColor> presets) throws IOException {
		YamlConfiguration snapshot = new YamlConfiguration();
		snapshot.set("format", 1);
		for (String key : CHANCE_KEYS) {
			snapshot.set("settings." + key, config.get(key));
		}
		for (String key : STYLE_KEYS) {
			snapshot.set("settings.translation." + key, config.get("translation." + key));
		}
		snapshot.set("settings.default-player-enabled", config.get("player-settings.default-enabled"));
		for (String key : List.of("default-translation-color", "translation-colors")) {
			snapshot.set("colors." + key, value(colors.get(key)));
		}
		ConfigurationSection sharedGroups = snapshot.createSection("colors.translation-color-groups");
		ConfigurationSection localGroups = section(colors, "translation-color-groups");
		for (String id : localGroups.getKeys(false)) {
			if (presets.get(id) instanceof TranslationColor.Group) {
				sharedGroups.set(id, value(localGroups.get(id)));
			}
		}
		for (String key : TRANSFORM_KEYS) {
			snapshot.set("transformations." + key, value(rules.get(key)));
		}
		for (String key : MARK_KEYS) {
			snapshot.set("transformations.punctuation." + key, rules.get("punctuation." + key));
		}
		for (String language : LANGUAGES) {
			String path = "rules." + language + ".";
			for (String key : ruleKeys(language)) {
				snapshot.set("transformations." + path + key, value(rules.get(path + key)));
			}
		}
		String content = snapshot.saveToString();
		requireSize(content);
		return content;
	}

	static Snapshot read(String content) throws IOException, InvalidConfigurationException {
		requireSize(content);
		YamlConfiguration snapshot = new YamlConfiguration();
		snapshot.loadFromString(content);
		keys(snapshot, Set.of("format", "settings", "colors", "transformations"));
		if (!Integer.valueOf(1).equals(snapshot.get("format"))) {
			throw new IllegalArgumentException("Unsupported UWUChat shared configuration format.");
		}
		YamlConfiguration settings = document(section(snapshot, "settings"));
		keys(settings, Set.of("high-translation-chance", "medium-translation-chance", "low-translation-chance",
				"translation", "default-player-enabled"));
		keys(section(settings, "translation"), Set.copyOf(STYLE_KEYS));
		YamlConfiguration colors = document(section(snapshot, "colors"));
		keys(colors, PALETTE_KEYS);
		YamlConfiguration rules = document(section(snapshot, "transformations"));
		keys(rules, Set.of("priority", "fallback-to-english", "ending-variants", "punctuation", "rules"));
		keys(section(rules, "punctuation"), Set.copyOf(MARK_KEYS));
		keys(section(rules, "rules"), Set.copyOf(LANGUAGES));
		for (String language : LANGUAGES) {
			keys(section(rules, "rules." + language), Set.copyOf(ruleKeys(language)));
		}
		return new Snapshot(settings, colors, rules);
	}

	private static List<String> ruleKeys(String language) {
		return "en".equals(language) ? List.of("suffixes", "replacements") : RULE_KEYS;
	}

	private static YamlConfiguration document(ConfigurationSection section) {
		YamlConfiguration yaml = new YamlConfiguration();
		section.getValues(false).forEach((key, entry) -> {
			if (entry instanceof ConfigurationSection child) {
				yaml.createSection(key, fields(child));
			} else {
				yaml.set(key, entry);
			}
		});
		return yaml;
	}

	private static Object value(Object entry) {
		if (!(entry instanceof ConfigurationSection section)) {
			return entry;
		}
		return fields(section);
	}

	private static Map<String, Object> fields(ConfigurationSection section) {
		Map<String, Object> fields = new LinkedHashMap<>();
		section.getValues(false).forEach((key, child) -> fields.put(key, value(child)));
		return fields;
	}

	private static ConfigurationSection section(ConfigurationSection config, String path) {
		ConfigurationSection section = config.getConfigurationSection(path);
		if (section == null) {
			throw new IllegalArgumentException("Shared configuration is missing section " + path + ".");
		}
		return section;
	}

	private static void keys(ConfigurationSection section, Set<String> expected) {
		if (!section.getKeys(false).equals(expected)) {
			throw new IllegalArgumentException("Shared configuration has unexpected or missing fields at " + section.getCurrentPath() + ".");
		}
	}

	private static void requireSize(String content) throws IOException {
		if (content.length() > MAX_BYTES || content.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
			throw new IOException("Shared configuration exceeds 1 MiB.");
		}
	}

	record Snapshot(YamlConfiguration settings, YamlConfiguration colors, YamlConfiguration rules) {
	}
}
