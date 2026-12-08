package basementhost.randomchad.lang;

import basementhost.randomchad.UWUChatFork;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiFunction;

// l18n manager
public final class LanguageManager {
	private static final String DEFAULT_LANGUAGE = "en_us.yml";
	private static final List<String> BUNDLED_LANGUAGES = List.of(DEFAULT_LANGUAGE, "zh_cn.yml", "zh_tw.yml",
			"ja_jp.yml", "fr_fr.yml", "de_de.yml");
	private final UWUChatFork plugin;
	private final MiniMessage miniMessage = MiniMessage.builder().strict(true).build();
	private final Map<String, String> bundledEnglish;
	private final Set<String> warnedMissingKeys = ConcurrentHashMap.newKeySet();

	public LanguageManager(UWUChatFork plugin) throws IOException, InvalidConfigurationException {
		this.plugin = plugin;
		try (InputStream input = plugin.getResource("lang/" + DEFAULT_LANGUAGE)) {
			if (input == null) {
				throw new IOException("Bundled English language resource is missing");
			}
			bundledEnglish = parseTemplates(new String(input.readAllBytes(), StandardCharsets.UTF_8), "bundled English");
		}
	}

	public LanguageBundle prepare(String fileName) throws IOException, InvalidConfigurationException {
		if (!fileName.matches("[a-zA-Z0-9_-]+\\.yml")) {
			throw new IllegalArgumentException("lang must be a single .yml file name, for example en_us.yml");
		}
		for (String bundled : BUNDLED_LANGUAGES) {
			Path file = plugin.getDataFolder().toPath().resolve("lang").resolve(bundled);
			if (!Files.exists(file)) {
				plugin.saveResource("lang/" + bundled, false);
			}
		}
		Path selected = plugin.getDataFolder().toPath().resolve("lang").resolve(fileName);
		if (!Files.isRegularFile(selected)) {
			plugin.getLogger().warning("Language file " + fileName + " is missing; using bundled English.");
			return new LanguageBundle(DEFAULT_LANGUAGE, bundledEnglish);
		}
		Map<String, String> selectedTemplates = parseTemplates(Files.readString(selected), "lang/" + fileName);
		Set<String> missing = new HashSet<>(bundledEnglish.keySet());
		missing.removeAll(selectedTemplates.keySet());
		if (!missing.isEmpty()) {
			plugin.getLogger().warning("Missing language keys in " + fileName + ": " + missing
					+ ". Using bundled templates for these keys.");
		}
		Map<String, String> complete = new HashMap<>(bundledEnglish);
		if (!DEFAULT_LANGUAGE.equals(fileName)) {
			try (InputStream input = plugin.getResource("lang/" + fileName)) {
				if (input != null) {
					complete.putAll(parseTemplates(new String(input.readAllBytes(), StandardCharsets.UTF_8), "bundled " + fileName));
				}
			}
		}
		selectedTemplates.forEach((key, template) -> complete.put(key, key.startsWith("command.help.")
				? refreshHelpAccent(template, complete.get(key)) : template));
		return new LanguageBundle(fileName, complete);
	}

	private static String refreshHelpAccent(String template, String bundled) {
		if (bundled == null) {
			return template;
		}
		// Refresh the old stock wrappers while retaining the command and description text.
		String oldTag;
		if (template.startsWith("<white>/{label} ") && template.contains("</white> <gray>")) {
			oldTag = "white";
		} else if (template.startsWith("<light_purple><bold>") && template.endsWith("</bold></light_purple>")) {
			oldTag = "light_purple";
		} else {
			return template;
		}
		int openingEnd = bundled.indexOf('>');
		String oldClose = "</" + oldTag + ">";
		int start = oldTag.length() + 2;
		int close = template.indexOf(oldClose);
		if (!bundled.startsWith("<") || openingEnd < 2 || close < start) {
			return template;
		}
		if ("white".equals(oldTag) && template.indexOf('<', start) != close) {
			return template;
		}
		if ("light_purple".equals(oldTag) && template.indexOf('<', start + "<bold>".length()) != close - "</bold>".length()) {
			return template;
		}
		String openingTag = bundled.substring(1, openingEnd);
		String closingTag = openingTag.split(":", 2)[0];
		return bundled.substring(0, openingEnd + 1) + template.substring(start, close)
				+ "</" + closingTag + ">" + template.substring(close + oldClose.length());
	}

	private Map<String, String> parseTemplates(String text, String description) throws InvalidConfigurationException {
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(text);
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException(description + ": " + exception.getMessage(), exception);
		}
		Map<String, String> templates = new HashMap<>();
		for (String key : yaml.getKeys(true)) {
			if (yaml.isConfigurationSection(key)) {
				continue;
			}
			Object value = yaml.get(key);
			if (!(value instanceof String template)) {
				throw new IllegalArgumentException(description + ": " + key + " must be a string");
			}
			try {
				miniMessage.deserialize(template);
			} catch (RuntimeException exception) {
				throw new IllegalArgumentException(description + ": invalid MiniMessage at " + key, exception);
			}
			templates.put(key, template);
		}
		return Map.copyOf(templates);
	}

	public Component getMessage(String key) {
		return getMessage(key, Map.of());
	}

	public Component getMessage(String key, Map<String, String> placeholders) {
		return getMessage(key, placeholders, Placeholder::unparsed);
	}

	public Component getMessage(String key, String placeholder, Component value) {
		return getMessage(key, Map.of(placeholder, value), Placeholder::component);
	}

	private <T> Component getMessage(String key, Map<String, T> placeholders, BiFunction<String, T, TagResolver> resolver) {
		LanguageBundle bundle = plugin.getSettingsManager().snapshot().language();
		String template = bundle.templates().get(key);
		if (template == null) {
			if (warnedMissingKeys.add(key)) {
				plugin.getLogger().warning("Unknown language key: " + key);
			}
			return Component.text(key);
		}
		return renderTemplate(template, placeholders, resolver);
	}

	public Component renderTemplate(String template, Map<String, String> placeholders) {
		return renderTemplate(template, placeholders, Placeholder::unparsed);
	}

	private <T> Component renderTemplate(String template, Map<String, T> placeholders, BiFunction<String, T, TagResolver> resolver) {
		ArrayList<TagResolver> resolvers = new ArrayList<>();
		for (Map.Entry<String, T> entry : placeholders.entrySet()) {
			String name = entry.getKey().toLowerCase(Locale.ROOT);
			if (!name.matches("[a-z0-9_-]+")) {
				throw new IllegalArgumentException("Invalid language placeholder name: " + name);
			}
			template = template.replace("{" + entry.getKey() + "}", "<" + name + ">");
			resolvers.add(resolver.apply(name, entry.getValue()));
		}
		return miniMessage.deserialize(template, resolvers.toArray(TagResolver[]::new));
	}

	public String plain(String key) {
		return PlainTextComponentSerializer.plainText().serialize(getMessage(key));
	}

	public String getCurrentLanguageName() {
		return plugin.getSettingsManager().snapshot().language().name();
	}

	public record LanguageBundle(String name, Map<String, String> templates) {
		public LanguageBundle {
			templates = Map.copyOf(templates);
		}
	}
}
