package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.MariaDbSettings;
import basementhost.randomchad.model.RuntimeSnapshot;
import basementhost.randomchad.model.StorageMode;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.model.UwuSettings.TranslationOptions;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

public final class SettingsManager {
	private final UWUChatFork plugin;
	private volatile RuntimeSnapshot current;

	public SettingsManager(UWUChatFork plugin) {
		this.plugin = plugin;
	}

	public RuntimeSnapshot prepare(LanguageManager languages) throws IOException, InvalidConfigurationException {
		YamlConfiguration defaults = new YamlConfiguration();
		defaults.loadFromString(bundled("config.yml"));
		Path dataFolder = plugin.getDataFolder().toPath();
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(Files.readString(dataFolder.resolve("config.yml")));
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException("config.yml: " + exception.getMessage(), exception);
		}
		for (String section : List.of("translation", "player-settings", "storage", "rewards", "mysql_settings", "config-sync")) {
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
		ColorSettingsLoader.Settings colors = ColorSettingsLoader.load(dataFolder, bundled("colors.yml"), yaml);
		StorageMode storage = StorageMode.parse(values.string("storage.mode"));
		MariaDbSettings mariaDb = storage == StorageMode.MARIADB ? mariaDb(values) : null;
		boolean persist = values.bool("player-settings.persist");
		if (mariaDb != null && !persist) {
			throw invalid("player-settings.persist", "true in MariaDB storage mode");
		}
		UwuSettings settings = new UwuSettings(
				values.bool("enable"), values.string("lang").trim(),
				values.integer("high-translation-chance", 0, 100),
				values.integer("medium-translation-chance", 0, 100),
				values.integer("low-translation-chance", 0, 100),
				translation(values),
				colors.defaultColor(), colors.presets(),
				values.bool("player-settings.default-enabled"), persist,
				storage, values.bool("storage.migrate-yaml"), mariaDb,
				values.bool("rewards.enabled"), values.integer("rewards.cooldown-seconds", 0, Integer.MAX_VALUE),
				commands, values.bool("debug"),
				GuiSettingsLoader.load(dataFolder, bundled("gui.yml"), yaml, languages, colors),
				TransformationSettingsLoader.load(dataFolder, bundled("transformations.yml"), yaml.get("suffixes"),
						yaml.get("translation.replace-r-and-l"))
		);
		LanguageManager.LanguageBundle language = languages.prepare(settings.language());
		if (yaml.contains("brewery-hook")) {
			plugin.getLogger().warning("brewery-hook is obsolete and ignored; Brewery integration is not included.");
		}
		String draft = null;
		if (mariaDb != null && mariaDb.syncEnabled()) {
			yaml.setDefaults(defaults);
			draft = SharedConfigCodec.capture(yaml, generated(dataFolder, "colors.yml"),
					generated(dataFolder, "transformations.yml"), colors.presets());
		}
		RuntimeSnapshot local = new RuntimeSnapshot(settings, language, nextRevision(), draft);
		if (draft != null) {
			withShared(local, draft);
		}
		return local;
	}

	public RuntimeSnapshot withShared(RuntimeSnapshot local, String payload) throws IOException, InvalidConfigurationException {
		SharedConfigCodec.Snapshot shared = SharedConfigCodec.read(payload);
		Values values = new Values(shared.settings(), new YamlConfiguration());
		UwuSettings applied = local.settings().withShared(values.integer("high-translation-chance", 0, 100),
				values.integer("medium-translation-chance", 0, 100), values.integer("low-translation-chance", 0, 100),
				translation(values), ColorUtil.parse(shared.colors().get("default-translation-color"), "default-translation-color"),
				ColorSettingsLoader.sharedPresets(shared.colors()), values.bool("default-player-enabled"),
				TransformationSettingsLoader.read(shared.rules()));
		return new RuntimeSnapshot(applied, local.language(), nextRevision(), local.localDraft());
	}

	private long nextRevision() {
		RuntimeSnapshot published = current;
		return published == null ? 1 : published.revision() + 1;
	}

	private YamlConfiguration generated(Path directory, String name) throws IOException, InvalidConfigurationException {
		YamlConfiguration document = new YamlConfiguration();
		document.loadFromString(Files.readString(directory.resolve(name)));
		YamlConfiguration defaults = new YamlConfiguration();
		defaults.loadFromString(bundled(name));
		document.setDefaults(defaults);
		return document;
	}

	private static TranslationOptions translation(Values values) {
		return new TranslationOptions(values.bool("translation.enabled"), values.bool("translation.insert-uwu-before-punctuation"),
				values.bool("translation.suffix-enabled"), values.bool("translation.protect-urls"),
				values.bool("translation.protect-emails"));
	}

	private static MariaDbSettings mariaDb(Values values) {
		String role = values.string("config-sync.role").trim().toLowerCase(Locale.ROOT);
		if (!List.of("auto", "follower").contains(role)) {
			throw invalid("config-sync.role", "auto or follower");
		}
		String ssl = values.string("mysql_settings.ssl-mode").trim().toLowerCase(Locale.ROOT);
		if (!List.of("disable", "trust", "verify-ca", "verify-full").contains(ssl)) {
			throw invalid("mysql_settings.ssl-mode", "disable, trust, verify-ca or verify-full");
		}
		return new MariaDbSettings(values.string("mysql_settings.host").trim(), values.integer("mysql_settings.port", 1, 65535),
				values.string("mysql_settings.database").trim(), values.string("mysql_settings.user").trim(),
				values.string("mysql_settings.password"), ssl, values.bool("config-sync.enabled"),
				values.string("config-sync.group").trim(), "auto".equals(role),
				values.integer("config-sync.priority", Integer.MIN_VALUE, Integer.MAX_VALUE),
				values.integer("config-sync.check-interval-seconds", 1, 300));
	}

	private String bundled(String name) throws IOException {
		try (InputStream input = plugin.getResource(name)) {
			if (input == null) {
				throw new IOException("Bundled " + name + " is missing");
			}
			return new String(input.readAllBytes(), StandardCharsets.UTF_8);
		}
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
	}
}
