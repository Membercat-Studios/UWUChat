package basementhost.randomchad.manager;

import basementhost.randomchad.model.TransformationSettings;
import basementhost.randomchad.model.TransformationSettings.Ending;
import basementhost.randomchad.model.TransformationSettings.Language;
import basementhost.randomchad.model.TransformationSettings.Match;
import basementhost.randomchad.model.TransformationSettings.Punctuation;
import basementhost.randomchad.model.TransformationSettings.Replacement;
import basementhost.randomchad.model.TransformationSettings.Rule;
import basementhost.randomchad.util.AtomicFileUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.lang.Character.UnicodeScript;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

final class TransformationSettingsLoader {
	private static final String FILE = "transformations.yml";
	private static final String FALLBACK = "fallback-to-english";
	private static final String ENDING_VARIANTS = "ending-variants";
	private static final String SUFFIX_DEFAULTS_VERSION = "suffix-defaults-version";
	private static final String ENGLISH_SUFFIXES = "rules.en.suffixes";
	private static final Map<String, List<String>> PREVIOUS_ENGLISH_VARIANTS = Map.of(
			"ending-variants.en.question", List.of("owo~", "uwu (・ω・?)", "(・・?)"),
			"ending-variants.en.exclamation", List.of("yay~", "uwu! (≧▽≦)", "✧w✧"),
			"ending-variants.en.mixed", List.of("owo?! (⊙ω⊙)", "Σ(･ω･ﾉ)ﾉ", "uwu (๑°o°๑)"),
			"ending-variants.en.pause", List.of("owo…", "uwu (˘ω˘)", "(´-ω-`)")
	);
	private static final Map<String, List<String>> PREVIOUS_CJK_SUFFIXES = Map.ofEntries(
			Map.entry("rules.ja.suffixes", List.of("にゃ〜", "にゃん", "にゃっ", "にゃ♡", "にゃ～♪", "にゃ (ฅ^•ﻌ•^ฅ)")),
			Map.entry("rules.zh-hant.suffixes", List.of("喵～", "喵呀～", "喵嗚～", "喵喵～", "喵～♪", "喵 (｡•ᴗ•｡)")),
			Map.entry("rules.zh-hans.suffixes", List.of("喵~", "喵呀~", "喵呜~", "喵喵~", "喵~♪", "喵 (｡•ᴗ•｡)")),
			Map.entry("ending-variants.ja.question", List.of("にゃ～", "にゃ (・ω・?)", "にゃん (・・?)")),
			Map.entry("ending-variants.ja.exclamation", List.of("にゃーっ", "にゃ～♪", "にゃっ！(≧▽≦)")),
			Map.entry("ending-variants.ja.mixed", List.of("にゃっ (⊙ω⊙)", "にゃ～？！(ﾟДﾟ)", "にゃんっ (๑°o°๑)")),
			Map.entry("ending-variants.ja.pause", List.of("にゃぅ", "にゃむ", "にゃ (˘ω˘)")),
			Map.entry("ending-variants.zh-hant.question", List.of("喵～", "喵咧 (・ω・)", "喵嗚 (・・?)")),
			Map.entry("ending-variants.zh-hant.exclamation", List.of("喵喵～♪", "喵嗚～", "喵！(≧▽≦)")),
			Map.entry("ending-variants.zh-hant.mixed", List.of("喵嗚 (⊙ω⊙)", "喵？！(ﾟДﾟ)", "喵 (๑°o°๑)")),
			Map.entry("ending-variants.zh-hant.pause", List.of("喵嗯", "喵嗚 (˘ω˘)", "喵 (っ˘ω˘ς)")),
			Map.entry("ending-variants.zh-hans.question", List.of("喵~", "喵呐 (・ω・)", "喵呜 (・・?)")),
			Map.entry("ending-variants.zh-hans.exclamation", List.of("喵喵~♪", "喵呜~", "喵！(≧▽≦)")),
			Map.entry("ending-variants.zh-hans.mixed", List.of("喵呜 (⊙ω⊙)", "喵？！(ﾟДﾟ)", "喵 (๑°o°๑)")),
			Map.entry("ending-variants.zh-hans.pause", List.of("喵嗯", "喵呜 (˘ω˘)", "喵 (っ˘ω˘ς)"))
	);
	private static final Map<Language, List<String>> PREVIOUS_SUFFIXES = Map.of(
			Language.JA, List.of("にゃ〜", "にゃん", "にゃっ", "にゃ♡"),
			Language.ZH_HANT, List.of("喵～", "喵呀～", "喵嗚～", "喵喵～"),
			Language.ZH_HANS, List.of("喵~", "喵呀~", "喵呜~", "喵喵~"),
			Language.EN, List.of("~", "(◡ ω ◡)", "(⑅˘꒳˘)", "Uwu", "uwU", "ÚwÚ", "uwu", "☆w☆", "✧w✧", "♥w♥", "(˘ᵕ˘)")
	);
	private static final Map<String, Object> PREVIOUS_DEFAULTS = Map.of(
			"rules.ja.suffixes", List.of("にゃ〜"),
			"rules.zh-hant.suffixes", List.of("喵～"),
			"rules.zh-hans.suffixes", List.of("喵~"),
			"rules.zh-hant.hint-characters", "這麼嗎們體學聽說讓還對從兩實應歡樂賣灣臺區點寫網關與萬貓沒總樣廣邊讀訊覺讚燈顏麵廚髮厲擁歸專數據",
			"rules.zh-hant.hint-words", List.of("開心", "資訊", "預設"),
			"rules.zh-hans.hint-characters", "这个吗们说话语听让还对从两实应欢乐卖湾网关没总样广边读讯觉赞灯颜厨发厉拥归专简选难护认给请谁过远门书车东买电鸟鱼汉译开",
			"rules.zh-hans.hint-words", List.of()
	);

	private TransformationSettingsLoader() {
	}

	static TransformationSettings load(Path directory, String bundled, Object legacySuffixes, Object legacyReplaceLetters)
			throws IOException, InvalidConfigurationException {
		Path file = directory.resolve(FILE);
		boolean create = Files.notExists(file);
		YamlConfiguration yaml = parse(create ? bundled : Files.readString(file));
		YamlConfiguration defaults = parse(bundled);
		yaml.setDefaults(defaults);
		TransformationSettings settings = read(yaml);
		int previousVersion = yaml.getInt(SUFFIX_DEFAULTS_VERSION, 1);
		int suffixVersion = defaults.getInt(SUFFIX_DEFAULTS_VERSION);
		List<String> configuredEnglish = settings.rules().get(Language.EN).suffixes();
		boolean addEnglish = !yaml.contains(ENGLISH_SUFFIXES, true);
		boolean importEnglish = legacySuffixes != null && (create || (addEnglish && previousVersion < 3));
		List<String> english = importEnglish ? englishSuffixes(legacySuffixes, "config.yml: suffixes") : configuredEnglish;
		boolean stockEnglish = english.equals(defaults.getStringList(ENGLISH_SUFFIXES))
				|| english.equals(PREVIOUS_SUFFIXES.get(Language.EN));
		boolean writeEnglish = addEnglish || !english.equals(configuredEnglish);
		if (writeEnglish) {
			yaml.set(ENGLISH_SUFFIXES, english);
			yaml.setComments(ENGLISH_SUFFIXES, defaults.getComments(ENGLISH_SUFFIXES));
		}
		boolean writeReplacements = upgradeReplacements(yaml, defaults, create, legacyReplaceLetters);
		if (create) {
			if (!stockEnglish) {
				yaml.createSection(ENDING_VARIANTS + ".en");
			}
			boolean changed = writeEnglish || writeReplacements || !stockEnglish;
			if (changed) {
				settings = read(yaml);
			}
			Files.writeString(file, changed ? yaml.saveToString() : bundled, StandardOpenOption.CREATE_NEW);
			return settings;
		}
		boolean addFallback = !yaml.contains(FALLBACK, true);
		boolean addEndings = !yaml.contains(ENDING_VARIANTS, true);
		boolean updateSuffixes = previousVersion < suffixVersion;
		if (addFallback) {
			upgradeFallback(yaml, defaults);
		}
		if (updateSuffixes) {
			if (previousVersion < 2) {
				replaceUnchanged(yaml, defaults, PREVIOUS_CJK_SUFFIXES);
			}
			if (previousVersion < 3 && stockEnglish) {
				replaceUnchanged(yaml, defaults, PREVIOUS_ENGLISH_VARIANTS);
			}
			yaml.set(SUFFIX_DEFAULTS_VERSION, suffixVersion);
			yaml.setComments(SUFFIX_DEFAULTS_VERSION, defaults.getComments(SUFFIX_DEFAULTS_VERSION));
		}
		if (addEndings) {
			upgradeEndings(yaml, defaults, stockEnglish);
		}
		if (addFallback || addEndings || updateSuffixes || writeEnglish || writeReplacements) {
			settings = read(yaml);
			AtomicFileUtil.writeUtf8(file, yaml.saveToString());
		}
		return settings;
	}

	private static boolean upgradeReplacements(YamlConfiguration yaml, YamlConfiguration defaults, boolean create,
			Object legacyReplaceLetters) {
		boolean changed = false;
		for (Language language : Language.values()) {
			String path = "rules." + language.id() + ".replacements";
			boolean missing = !yaml.contains(path, true);
			boolean useLegacy = language == Language.EN && (missing || create) && legacyReplaceLetters != null;
			if (useLegacy && !(legacyReplaceLetters instanceof Boolean)) {
				throw new IllegalArgumentException("config.yml: translation.replace-r-and-l must be true or false");
			}
			boolean disabled = useLegacy && Boolean.FALSE.equals(legacyReplaceLetters);
			if (missing || disabled) {
				yaml.set(path, disabled ? List.of() : defaults.getList(path));
				yaml.setComments(path, defaults.getComments(path));
				changed = true;
			}
		}
		return changed;
	}

	private static void replaceUnchanged(YamlConfiguration yaml, YamlConfiguration defaults, Map<String, ?> previousValues) {
		// Replace each old stock list once, including when other groups have been customized.
		previousValues.forEach((path, previous) -> {
			if (yaml.contains(path, true) && previous.equals(yaml.get(path))) {
				yaml.set(path, defaults.get(path));
			}
		});
	}

	private static void upgradeFallback(YamlConfiguration yaml, YamlConfiguration defaults) {
		// The new switch marks the upgrade. Only replace previous stock values.
		replaceUnchanged(yaml, defaults, PREVIOUS_DEFAULTS);
		for (String path : List.of(FALLBACK, "rules.ja.hint-characters", "rules.ja.hint-words")) {
			if (!yaml.contains(path, true)) {
				yaml.set(path, defaults.get(path));
				yaml.setComments(path, defaults.getComments(path));
				yaml.setInlineComments(path, defaults.getInlineComments(path));
			}
		}
	}

	private static void upgradeEndings(YamlConfiguration yaml, YamlConfiguration defaults, boolean stockEnglish) {
		yaml.createSection(ENDING_VARIANTS);
		yaml.setComments(ENDING_VARIANTS, defaults.getComments(ENDING_VARIANTS));
		for (Language language : Language.values()) {
			String endingsPath = ENDING_VARIANTS + "." + language.id();
			if (language == Language.EN) {
				if (!stockEnglish) {
					continue;
				}
			} else {
				String suffixPath = "rules." + language.id() + ".suffixes";
				List<String> suffixes = strings(yaml, suffixPath);
				List<String> stock = defaults.getStringList(suffixPath);
				if (!suffixes.equals(stock) && !suffixes.equals(PREVIOUS_SUFFIXES.get(language))) {
					continue;
				}
				if (yaml.contains(suffixPath, true)) {
					yaml.set(suffixPath, stock);
				}
			}
			yaml.createSection(endingsPath, defaults.getConfigurationSection(endingsPath).getValues(false));
		}
	}

	private static TransformationSettings read(YamlConfiguration yaml) {
		for (String path : List.of("punctuation", "rules", "rules.ja", "rules.zh-hant", "rules.zh-hans", "rules.en")) {
			if (!yaml.isConfigurationSection(path)) {
				throw invalid(path, "a configuration section");
			}
		}
		Set<Integer> marks = characters(yaml, "punctuation.marks");
		if (marks.stream().anyMatch(point -> !isPunctuation(point))) {
			throw invalid("punctuation.marks", "a string containing only punctuation");
		}
		boolean required = bool(yaml, "punctuation.required");
		if (required && marks.isEmpty()) {
			throw invalid("punctuation.marks", "nonempty when punctuation is required");
		}
		Punctuation punctuation = new Punctuation(marks, required,
				bool(yaml, "punctuation.insert-before"));
		Map<Language, Rule> rules = new EnumMap<>(Language.class);
		for (Language language : List.of(Language.JA, Language.ZH_HANT, Language.ZH_HANS)) {
			String path = "rules." + language.id();
			Set<Integer> hints = characters(yaml, path + ".hint-characters");
			if (hints.stream().anyMatch(point -> UnicodeScript.of(point) != UnicodeScript.HAN)) {
				throw invalid(path + ".hint-characters", "a string containing only Han characters");
			}
			List<String> words = strings(yaml, path + ".hint-words");
			if (words.stream().anyMatch(word -> word.codePoints().noneMatch(point -> UnicodeScript.of(point) == UnicodeScript.HAN))) {
				throw invalid(path + ".hint-words", "a list of clues containing Han characters");
			}
			rules.put(language, new Rule(strings(yaml, path + ".suffixes"), hints, words,
					replacements(yaml, path + ".replacements")));
		}
		List<String> english = englishSuffixes(yaml.get(ENGLISH_SUFFIXES), FILE + ": " + ENGLISH_SUFFIXES);
		rules.put(Language.EN, new Rule(english, Set.of(), List.of(), replacements(yaml, "rules.en.replacements")));
		List<String> order = strings(yaml, "priority");
		Map<String, Language> byId = new HashMap<>();
		for (Language language : Language.values()) {
			byId.put(language.id(), language);
		}
		if (order.size() != byId.size() || !new HashSet<>(order).equals(byId.keySet())) {
			throw invalid("priority", "a list containing ja, zh-hant, zh-hans and en once each");
		}
		return new TransformationSettings(order.stream().map(byId::get).toList(), bool(yaml, FALLBACK), punctuation, rules,
				readEndings(yaml, byId));
	}

	private static Map<Integer, List<Replacement>> replacements(YamlConfiguration yaml, String path) {
		if (!(yaml.get(path) instanceof List<?> entries)) {
			throw invalid(path, "a list of replacement rules");
		}
		Map<Integer, List<Replacement>> result = new HashMap<>();
		for (int index = 0; index < entries.size(); index++) {
			String entryPath = path + "[" + (index + 1) + "]";
			if (!(entries.get(index) instanceof Map<?, ?> rule)
					|| rule.keySet().stream().anyMatch(key -> !(key instanceof String name)
							|| !Set.of("from", "to", "match").contains(name))) {
				throw invalid(entryPath, "a rule with from, to and optional match fields");
			}
			if (!(rule.get("from") instanceof String from) || from.isBlank() || from.codePoints().anyMatch(Character::isISOControl)) {
				throw invalid(entryPath + ".from", "a nonblank single-line string");
			}
			if (!(rule.get("to") instanceof String to) || to.codePoints().anyMatch(Character::isISOControl)) {
				throw invalid(entryPath + ".to", "a single-line string");
			}
			Object value = rule.containsKey("match") ? rule.get("match") : "anywhere";
			if (!(value instanceof String mode)) {
				throw invalid(entryPath + ".match", "anywhere, token-start or whole-word");
			}
			Match match = switch (mode) {
				case "anywhere" -> Match.ANYWHERE;
				case "token-start" -> Match.TOKEN_START;
				case "whole-word" -> Match.WHOLE_WORD;
				default -> throw invalid(entryPath + ".match", "anywhere, token-start or whole-word");
			};
			result.computeIfAbsent(from.codePointAt(0), ignored -> new ArrayList<>()).add(new Replacement(from, to, match));
		}
		return result;
	}

	private static Map<Language, Map<Ending, List<String>>> readEndings(YamlConfiguration yaml, Map<String, Language> byId) {
		if (!(yaml.get(ENDING_VARIANTS) instanceof ConfigurationSection root)) {
			throw invalid(ENDING_VARIANTS, "a configuration section");
		}
		Map<Language, Map<Ending, List<String>>> result = new EnumMap<>(Language.class);
		for (String languageId : root.getKeys(false)) {
			String path = ENDING_VARIANTS + "." + languageId;
			Language language = byId.get(languageId);
			if (language == null || !(root.get(languageId) instanceof ConfigurationSection section)) {
				throw invalid(path, "a language section for ja, zh-hant, zh-hans or en");
			}
			Map<Ending, List<String>> variants = new EnumMap<>(Ending.class);
			for (String endingId : section.getKeys(false)) {
				Ending ending = switch (endingId) {
					case "question" -> Ending.QUESTION;
					case "exclamation" -> Ending.EXCLAMATION;
					case "mixed" -> Ending.MIXED;
					case "pause" -> Ending.PAUSE;
					default -> throw invalid(path + "." + endingId, "a question, exclamation, mixed or pause category");
				};
				variants.put(ending, strings(section.get(endingId), path + "." + endingId));
			}
			result.put(language, variants);
		}
		return result;
	}

	private static boolean isPunctuation(int point) {
		return switch (Character.getType(point)) {
			case Character.CONNECTOR_PUNCTUATION, Character.DASH_PUNCTUATION, Character.START_PUNCTUATION,
					Character.END_PUNCTUATION, Character.INITIAL_QUOTE_PUNCTUATION, Character.FINAL_QUOTE_PUNCTUATION,
					Character.OTHER_PUNCTUATION -> true;
			default -> false;
		};
	}

	private static Set<Integer> characters(YamlConfiguration yaml, String path) {
		if (!(yaml.get(path) instanceof String value)) {
			throw invalid(path, "a string");
		}
		return value.codePoints().boxed().collect(Collectors.toSet());
	}

	private static boolean bool(YamlConfiguration yaml, String path) {
		if (!(yaml.get(path) instanceof Boolean value)) {
			throw invalid(path, "true or false");
		}
		return value;
	}

	private static List<String> strings(YamlConfiguration yaml, String path) {
		return strings(yaml.get(path), path);
	}

	private static List<String> englishSuffixes(Object configured, String location) {
		// Legacy English lists allow an empty string as a choice that adds no suffix.
		if (!(configured instanceof List<?> entries) || !entries.stream().allMatch(String.class::isInstance)) {
			throw new IllegalArgumentException(location + " must be a list of strings");
		}
		return entries.stream().map(String.class::cast).toList();
	}

	private static List<String> strings(Object configured, String path) {
		if (!(configured instanceof List<?> entries)) {
			throw invalid(path, "a list of nonblank single-line strings");
		}
		List<String> values = new ArrayList<>();
		for (Object entry : entries) {
			if (!(entry instanceof String value) || value.isBlank() || value.codePoints().anyMatch(Character::isISOControl)) {
				throw invalid(path, "a list of nonblank single-line strings");
			}
			values.add(value);
		}
		return values;
	}

	private static YamlConfiguration parse(String content) throws InvalidConfigurationException {
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(content);
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException(FILE + ": " + exception.getMessage(), exception);
		}
		return yaml;
	}

	private static IllegalArgumentException invalid(String path, String expected) {
		return new IllegalArgumentException(FILE + ": " + path + " must be " + expected);
	}
}
