package basementhost.randomchad.model;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public record TransformationSettings(
		List<Language> priority,
		boolean fallbackToEnglish,
		Punctuation punctuation,
		Map<Language, Rule> rules,
		Map<Language, Map<Ending, List<String>>> endingVariants
) {
	public TransformationSettings {
		priority = List.copyOf(priority);
		rules = Map.copyOf(rules);
		Map<Language, Map<Ending, List<String>>> immutable = new EnumMap<>(Language.class);
		endingVariants.forEach((language, variants) -> {
			Map<Ending, List<String>> endings = new EnumMap<>(Ending.class);
			variants.forEach((ending, suffixes) -> endings.put(ending, List.copyOf(suffixes)));
			immutable.put(language, Map.copyOf(endings));
		});
		endingVariants = Map.copyOf(immutable);
	}

	public Map<Ending, List<String>> endingVariants(Language language) {
		return endingVariants.getOrDefault(language, Map.of());
	}

	public enum Ending {
		GENERAL, QUESTION, EXCLAMATION, MIXED, PAUSE
	}

	public enum Language {
		JA, ZH_HANT, ZH_HANS, EN;

		public String id() {
			return name().toLowerCase(Locale.ROOT).replace('_', '-');
		}
	}

	public record Punctuation(Set<Integer> marks, boolean required, boolean insertBefore) {
		public Punctuation {
			marks = Set.copyOf(marks);
		}
	}

	public record Rule(List<String> suffixes, Set<Integer> hintCharacters, List<String> hintWords,
			Map<Integer, List<Replacement>> replacements) {
		public Rule {
			suffixes = List.copyOf(suffixes);
			hintCharacters = Set.copyOf(hintCharacters);
			hintWords = List.copyOf(hintWords);
			Map<Integer, List<Replacement>> immutable = new HashMap<>();
			replacements.forEach((first, entries) -> immutable.put(first, List.copyOf(entries)));
			replacements = Map.copyOf(immutable);
		}
	}

	public record Replacement(String from, String to, Match match) {
	}

	public enum Match {
		ANYWHERE, TOKEN_START, WHOLE_WORD
	}
}
