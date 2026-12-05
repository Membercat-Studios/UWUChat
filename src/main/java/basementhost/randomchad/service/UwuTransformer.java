package basementhost.randomchad.service;

import basementhost.randomchad.model.TransformationSettings;
import basementhost.randomchad.model.TransformationSettings.Ending;
import basementhost.randomchad.model.TransformationSettings.Language;
import basementhost.randomchad.model.TransformationSettings.Punctuation;
import basementhost.randomchad.model.TransformationSettings.Replacement;
import basementhost.randomchad.model.TransformationSettings.Rule;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.model.UwuSettings.TranslationOptions;
import basementhost.randomchad.util.ProtectedTextUtil;

import java.util.BitSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

// Creates edits in original UTF-16 offsets so component boundaries do not split words or links.
public final class UwuTransformer {
	public TextPlan plan(String text, BitSet interactiveText, UwuSettings settings, RandomGenerator random) {
		TranslationOptions options = settings.translation();
		TransformationSettings transformations = settings.transformations();
		boolean[] languageProtected = ProtectedTextUtil.protectedCharacters(text, true, true);
		Language language = ChatLanguageDetector.detect(text, languageProtected, transformations);
		if (language == null) {
			if (!transformations.fallbackToEnglish() || !hasUnprotectedText(text, languageProtected)) {
				return new TextPlan(Map.of(), Set.of(), "", -1);
			}
			language = Language.EN;
		}
		Map<Ending, List<String>> variants = transformations.endingVariants(language);
		Punctuation punctuation = transformations.punctuation();
		Rule rule = transformations.rules().get(language);
		boolean[] protectedCharacters = language != Language.EN || (options.protectUrls() && options.protectEmails())
				? languageProtected : ProtectedTextUtil.protectedCharacters(text, options.protectUrls(), options.protectEmails());
		Map<Integer, String> replacements = planReplacements(text, rule.replacements(), protectedCharacters, interactiveText);
		List<String> suffixes = rule.suffixes();
		if (language == Language.EN) {
			return englishPlan(text, options, protectedCharacters, suffixes, variants, punctuation, replacements, random);
		}
		if (!options.suffixEnabled() || suffixes.isEmpty()) {
			return new TextPlan(replacements, Set.of(), "", -1);
		}
		return suffixPlan(text, suffixes, variants, punctuation, protectedCharacters, replacements, random);
	}

	private static Map<Integer, String> planReplacements(String text, Map<Integer, List<Replacement>> rules,
			boolean[] protectedCharacters, BitSet interactiveText) {
		if (rules.isEmpty()) {
			return Map.of();
		}
		Map<Integer, String> edits = new HashMap<>();
		int start = 0;
		while (start < text.length()) {
			int point = text.codePointAt(start);
			List<Replacement> candidates = rules.get(point);
			Replacement replacement = candidates == null ? null : firstMatch(text, start, candidates, protectedCharacters, interactiveText);
			if (replacement == null) {
				start += Character.charCount(point);
				continue;
			}
			if (!replacement.from().equals(replacement.to())) {
				recordReplacement(edits, start, replacement.from(), replacement.to());
			}
			start += replacement.from().length();
		}
		return edits;
	}

	private static Replacement firstMatch(String text, int start, List<Replacement> candidates,
			boolean[] protectedCharacters, BitSet interactiveText) {
		for (Replacement replacement : candidates) {
			int end = start + replacement.from().length();
			if (!text.startsWith(replacement.from(), start) || !matchesPosition(text, start, end, replacement)) {
				continue;
			}
			int interactive = interactiveText.nextSetBit(start);
			if (interactive >= 0 && interactive < end) {
				continue;
			}
			int index = start;
			while (index < end && !protectedCharacters[index]) {
				index++;
			}
			if (index == end) {
				return replacement;
			}
		}
		return null;
	}

	private static boolean matchesPosition(String text, int start, int end, Replacement replacement) {
		return switch (replacement.match()) {
			case ANYWHERE -> true;
			case TOKEN_START -> start == 0 || isBoundary(text.codePointBefore(start));
			case WHOLE_WORD -> (start == 0 || !isWordCharacter(text.codePointBefore(start)))
					&& (end == text.length() || !isWordCharacter(text.codePointAt(end)));
		};
	}

	private static boolean isWordCharacter(int point) {
		return Character.isLetterOrDigit(point) || switch (Character.getType(point)) {
			case Character.NON_SPACING_MARK, Character.COMBINING_SPACING_MARK, Character.ENCLOSING_MARK,
					Character.CONNECTOR_PUNCTUATION -> true;
			default -> false;
		};
	}

	private static void recordReplacement(Map<Integer, String> edits, int start, String from, String to) {
		// Map replacement characters to the original styles. Extra text takes the last source character's style.
		int source = 0;
		int target = 0;
		while (source < from.length()) {
			int sourceEnd = source + Character.charCount(from.codePointAt(source));
			int targetEnd = to.length();
			if (sourceEnd < from.length() && target < to.length()) {
				targetEnd = target + Character.charCount(to.codePointAt(target));
			}
			edits.put(start + source, to.substring(target, targetEnd));
			if (sourceEnd - source == 2) {
				edits.put(start + source + 1, "");
			}
			source = sourceEnd;
			target = targetEnd;
		}
	}

	private static boolean hasUnprotectedText(String text, boolean[] protectedCharacters) {
		for (int offset = 0; offset < text.length();) {
			int point = text.codePointAt(offset);
			if (!protectedCharacters[offset] && Character.isLetterOrDigit(point)) {
				return true;
			}
			offset += Character.charCount(point);
		}
		return false;
	}

	private TextPlan englishPlan(String text, TranslationOptions options, boolean[] protectedCharacters,
			List<String> suffixes, Map<Ending, List<String>> variants, Punctuation punctuation,
			Map<Integer, String> replacements, RandomGenerator random) {
		SentenceEnd messageEnd = sentenceEnd(text, punctuation, protectedCharacters);
		boolean suffixEnabled = options.suffixEnabled() && !suffixes.isEmpty();
		List<String> endingVariants = suffixEnabled ? variants.get(messageEnd.ending()) : null;
		Set<Integer> insertions = new HashSet<>();
		boolean insertedAtEnd = false;
		int start = 0;
		while (start < text.length()) {
			if (isBoundary(text.charAt(start))) {
				start++;
				continue;
			}
			int end = start + 1;
			while (end < text.length() && !isBoundary(text.charAt(end))) {
				end++;
			}
			boolean atEnd = end == messageEnd.offset();
			if (options.insertBeforePunctuation() && (!atEnd || endingVariants == null)) {
				int beforeMarks = end;
				while (beforeMarks > start && !protectedCharacters[beforeMarks - 1]
						&& isEnglishEndingMark(text.charAt(beforeMarks - 1))) {
					beforeMarks--;
				}
				if (beforeMarks < end) {
					insertions.add(beforeMarks);
					insertedAtEnd = atEnd;
				}
			}
			start = end;
		}
		// A final punctuation edit and a randomly chosen suffix are mutually exclusive.
		List<String> choices = endingVariants == null ? suffixes : endingVariants;
		String suffix = suffixEnabled && !insertedAtEnd && !choices.isEmpty()
				? choices.get(random.nextInt(choices.size())) : "";
		return new TextPlan(replacements, insertions, suffix.isEmpty() ? "" : " " + suffix, -1);
	}

	private static boolean isEnglishEndingMark(char character) {
		return character == '.' || character == '?' || character == '!';
	}

	private TextPlan suffixPlan(String text, List<String> suffixes, Map<Ending, List<String>> variants,
			Punctuation punctuation, boolean[] protectedCharacters, Map<Integer, String> replacements, RandomGenerator random) {
		SentenceEnd end = sentenceEnd(text, punctuation, protectedCharacters);
		if (punctuation.required() && end.beforeMarks() == end.offset()) {
			return new TextPlan(replacements, Set.of(), "", -1);
		}
		List<String> choices = variants.getOrDefault(end.ending(), suffixes);
		if (choices.isEmpty() || hasSuffix(text, end, suffixes, punctuation.marks())
				|| variants.values().stream().anyMatch(group -> hasSuffix(text, end, group, punctuation.marks()))) {
			return new TextPlan(replacements, Set.of(), "", -1);
		}
		String suffix = choices.get(random.nextInt(choices.size()));
		int offset = punctuation.insertBefore() ? end.beforeMarks() : end.offset();
		boolean append = offset == text.length() || text.charAt(offset) == '\0';
		TextPlan plan = new TextPlan(replacements, Set.of(), suffix, append ? -1 : offset);
		if ((offset > 0 && protectedCharacters[offset - 1]) || (offset < text.length() && protectedCharacters[offset])) {
			// Keep the new text outside a trailing link or email.
			return plan.withDetachedSuffix();
		}
		return plan;
	}

	private static SentenceEnd sentenceEnd(String text, Punctuation punctuation, boolean[] protectedCharacters) {
		int end = text.length();
		while (end > 0 && isBoundary(text.codePointBefore(end))) {
			end -= Character.charCount(text.codePointBefore(end));
		}
		int beforeMarks = end;
		boolean question = false;
		boolean exclamation = false;
		boolean ellipsis = false;
		int periods = 0;
		while (beforeMarks > 0) {
			int point = text.codePointBefore(beforeMarks);
			int index = beforeMarks - Character.charCount(point);
			if (protectedCharacters[index] || !punctuation.marks().contains(point)) {
				break;
			}
			switch (point) {
				case '?', '？' -> question = true;
				case '!', '！' -> exclamation = true;
				case '…' -> ellipsis = true;
				case '.', '。', '．' -> periods++;
				default -> { }
			}
			beforeMarks = index;
		}
		Ending ending = Ending.GENERAL;
		if (question && exclamation) {
			ending = Ending.MIXED;
		} else if (question) {
			ending = Ending.QUESTION;
		} else if (exclamation) {
			ending = Ending.EXCLAMATION;
		} else if (ellipsis || periods >= 2) {
			ending = Ending.PAUSE;
		}
		return new SentenceEnd(end, beforeMarks, ending);
	}

	private static boolean hasSuffix(String text, SentenceEnd end, List<String> suffixes, Set<Integer> marks) {
		for (String suffix : suffixes) {
			if (endsWithAt(text, end.beforeMarks(), suffix) || endsWithAt(text, end.offset(), suffix)) {
				return true;
			}
			if (end.beforeMarks() == end.offset()) {
				continue;
			}
			// A suffix ending in "!" can share the trailing punctuation run with the original question mark.
			int stemEnd = suffix.length();
			while (stemEnd > 0 && marks.contains(suffix.codePointBefore(stemEnd))) {
				stemEnd -= Character.charCount(suffix.codePointBefore(stemEnd));
			}
			int suffixEnd = end.beforeMarks() + suffix.length() - stemEnd;
			if (stemEnd < suffix.length() && suffixEnd <= end.offset() && endsWithAt(text, suffixEnd, suffix)) {
				return true;
			}
		}
		return false;
	}

	private static boolean endsWithAt(String text, int end, String suffix) {
		return text.startsWith(suffix, end - suffix.length());
	}

	private static boolean isBoundary(int character) {
		return character == '\0' || Character.isWhitespace(character) || Character.isSpaceChar(character);
	}

	private record SentenceEnd(int offset, int beforeMarks, Ending ending) {
	}

	public record TextPlan(Map<Integer, String> replacements, Set<Integer> insertions, String suffix, int suffixOffset) {
		public TextPlan {
			replacements = Map.copyOf(replacements);
			insertions = Set.copyOf(insertions);
		}

		public boolean changed() {
			return !suffix.isEmpty() || !insertions.isEmpty() || !replacements.isEmpty();
		}

		public String appendedSuffix() {
			return suffixOffset < 0 ? suffix : "";
		}

		public TextPlan withDetachedSuffix() {
			String separated = suffix.isEmpty() || isBoundary(suffix.codePointAt(0)) ? suffix : " " + suffix;
			return new TextPlan(replacements, insertions, separated, -1);
		}

		public String renderRange(String original, int start) {
			StringBuilder result = new StringBuilder(original.length());
			for (int index = start; index < start + original.length(); index++) {
				if (index == suffixOffset) {
					result.append(suffix);
				}
				if (insertions.contains(index)) {
					result.append(" uwu");
				}
				String replacement = replacements.get(index);
				if (replacement == null) {
					result.append(original.charAt(index - start));
				} else {
					result.append(replacement);
				}
			}
			return result.toString();
		}
	}
}
