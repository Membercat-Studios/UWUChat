package basementhost.randomchad.util;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

//Exclude these type of content via uwu transformation
public final class ProtectedTextUtil {
	private static final Pattern URL = Pattern.compile(
			"(?iu)(?:\\b(?:https?|ftp)://|\\bwww\\.)[^\\s\\p{Z}\\x00<>]+"
	);
	private static final Pattern DOMAIN = Pattern.compile(
			"(?iu)(?<![\\p{L}\\p{N}_@])(?:[\\p{L}\\p{N}](?:[\\p{L}\\p{N}-]*[\\p{L}\\p{N}])?\\.)+"
					+ "[a-z]{2,63}(?![\\p{L}\\p{N}_-])(?::[0-9]{1,5})?(?:[/?#][^\\s\\p{Z}\\x00<>]*)?"
	);
	private static final Pattern EMAIL = Pattern.compile(
			"(?iu)(?<![\\p{L}\\p{N}._%+\\-])[\\p{L}\\p{N}._%+\\-]+@"
					+ "(?:[\\p{L}\\p{N}\\-]+\\.)+[\\p{L}]{2,63}\\b"
	);

	private ProtectedTextUtil() {
	}

	public static boolean[] protectedCharacters(String text, boolean urls, boolean emails) {
		boolean[] protectedCharacters = new boolean[text.length()];
		if (urls) {
			mark(URL, text, protectedCharacters);
			mark(DOMAIN, text, protectedCharacters);
		}
		if (emails) {
			mark(EMAIL, text, protectedCharacters);
		}
		return protectedCharacters;
	}

	private static void mark(Pattern pattern, String text, boolean[] protectedCharacters) {
		Matcher matcher = pattern.matcher(text);
		while (matcher.find()) {
			for (int index = matcher.start(); index < matcher.end(); index++) {
				protectedCharacters[index] = true;
			}
		}
	}
}
