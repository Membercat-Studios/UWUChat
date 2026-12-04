package basementhost.randomchad.command;

import basementhost.randomchad.lang.LanguageManager;
import org.bukkit.command.CommandSender;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class OverrideDuration {
	private static final Pattern INPUT = Pattern.compile("([1-9][0-9]*)([smhd])");

	private OverrideDuration() {
	}

	static long parse(CommandSender sender, LanguageManager language, String input) {
		try {
			return expiresAt(input, System.currentTimeMillis());
		} catch (IllegalArgumentException | ArithmeticException exception) {
			sender.sendMessage(language.getMessage("command.invalid-override-duration"));
			return 0;
		}
	}

	static long expiresAt(String input, long nowMillis) {
		Matcher match = INPUT.matcher(input.toLowerCase(Locale.ROOT));
		if (!match.matches()) {
			throw new IllegalArgumentException("Expected a positive whole number followed by s, m, h, or d.");
		}
		long unitMillis = switch (match.group(2)) {
			case "s" -> 1_000L;
			case "m" -> 60_000L;
			case "h" -> 3_600_000L;
			case "d" -> 86_400_000L;
			default -> throw new IllegalArgumentException("Unknown time unit.");
		};
		return Math.addExact(nowMillis, Math.multiplyExact(Long.parseLong(match.group(1)), unitMillis));
	}
}
