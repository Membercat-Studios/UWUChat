package basementhost.randomchad.service;

import basementhost.randomchad.model.UwuSettings.TranslationOptions;
import basementhost.randomchad.util.ProtectedTextUtil;

import java.util.HashSet;
import java.util.Set;

// Creates edits in original UTF-16 offsets so component boundaries do not split words or links.
public final class UwuTransformer {
	public TextPlan plan(String text, TranslationOptions options) {
		boolean[] protectedCharacters = ProtectedTextUtil.protectedCharacters(
				text, options.protectUrls(), options.protectEmails()
		);
		char[] letters = text.toCharArray();
		Set<Integer> insertions = new HashSet<>();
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
			if (options.replaceLetters()) {
				for (int index = start; index < end; index++) {
					char character = letters[index];
					if (!protectedCharacters[index] && (character == 'r' || character == 'l'
							|| character == 'R' || character == 'L')) {
						letters[index] = index == start && Character.isUpperCase(character) ? 'W' : 'w';
					}
				}
			}
			char last = text.charAt(end - 1);
			if (options.insertBeforePunctuation() && !protectedCharacters[end - 1]
					&& (last == '.' || last == '?' || last == '!')) {
				insertions.add(end - 1);
			}
			start = end;
		}
		return new TextPlan(new String(letters), insertions);
	}

	private boolean isBoundary(char character) {
		return character == '\0' || Character.isWhitespace(character) || Character.isSpaceChar(character);
	}

	public record TextPlan(String letters, Set<Integer> insertions) {
		public TextPlan {
			insertions = Set.copyOf(insertions);
		}

		public String renderRange(int start, int end) {
			StringBuilder result = new StringBuilder(end - start);
			for (int index = start; index < end; index++) {
				if (insertions.contains(index)) {
					result.append(" uwu");
				}
				result.append(letters.charAt(index));
			}
			return result.toString();
		}
	}
}
