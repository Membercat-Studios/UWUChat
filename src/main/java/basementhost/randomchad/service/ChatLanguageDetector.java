package basementhost.randomchad.service;

import basementhost.randomchad.model.TransformationSettings;
import basementhost.randomchad.model.TransformationSettings.Language;
import basementhost.randomchad.model.TransformationSettings.Rule;

import java.lang.Character.UnicodeScript;
import java.util.EnumSet;
import java.util.List;

final class ChatLanguageDetector {
	private static final List<Language> CJK = List.of(Language.JA, Language.ZH_HANT, Language.ZH_HANS);

	private ChatLanguageDetector() {
	}

	static Language detect(String text, boolean[] protectedCharacters, TransformationSettings settings) {
		EnumSet<Language> matches = EnumSet.noneOf(Language.class);
		boolean han = false;
		boolean latin = false;
		boolean otherScript = false;
		for (int offset = 0; offset < text.length();) {
			int index = offset;
			int point = text.codePointAt(index);
			offset += Character.charCount(point);
			if (protectedCharacters[index] || !Character.isLetter(point)) {
				continue;
			}
			switch (UnicodeScript.of(point)) {
				case HIRAGANA, KATAKANA -> matches.add(Language.JA);
				case BOPOMOFO -> matches.add(Language.ZH_HANT);
				case HAN -> {
					han = true;
					for (Language language : CJK) {
						if (settings.rules().get(language).hintCharacters().contains(point)) {
							matches.add(language);
						}
					}
				}
				case LATIN -> latin = true;
				case COMMON, INHERITED, UNKNOWN -> {
				}
				default -> otherScript = true;
			}
		}
		if (han) {
			for (Language language : CJK) {
				Rule rule = settings.rules().get(language);
				if (!matches.contains(language) && hasHintWord(text, protectedCharacters, rule.hintWords())) {
					matches.add(language);
				}
			}
		}
		// A lone Latin word should not resolve an otherwise ambiguous Han or unsupported script message.
		if (latin && ((!han && !otherScript) || !matches.isEmpty())) {
			matches.add(Language.EN);
		}
		for (Language language : settings.priority()) {
			if (matches.contains(language)) {
				return language;
			}
		}
		return null;
	}

	private static boolean hasHintWord(String text, boolean[] protectedCharacters, List<String> words) {
		for (String word : words) {
			for (int start = text.indexOf(word); start >= 0; start = text.indexOf(word, start + 1)) {
				int end = start + word.length();
				int index = start;
				while (index < end && !protectedCharacters[index]) {
					index++;
				}
				if (index == end) {
					return true;
				}
			}
		}
		return false;
	}
}
