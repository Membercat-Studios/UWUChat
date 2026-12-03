package basementhost.randomchad.model;

import java.math.BigDecimal;
import java.util.regex.Pattern;

// One basis point is 0.01 percentage points. Integer storage keeps the range boundaries exact.
public record ChanceSetting(int basisPoints, boolean overwritten) {
	public static final int POINTS_PER_PERCENT = 100;
	public static final int FULL_CHANCE = 100 * POINTS_PER_PERCENT;
	private static final Pattern INPUT = Pattern.compile("(?:[01](?:\\.[0-9]{1,4})?|\\.[0-9]{1,4})");

	public ChanceSetting {
		if (basisPoints < 0 || basisPoints > FULL_CHANCE) {
			throw new IllegalArgumentException("Chance must be between 0 and 10000 basis points");
		}
	}

	public static ChanceSetting parse(String input, boolean overwritten) {
		if (!INPUT.matcher(input).matches()) {
			throw new IllegalArgumentException("Expected a decimal from 0 to 1 with up to four decimal places");
		}
		return new ChanceSetting(new BigDecimal(input).movePointRight(4).intValueExact(), overwritten);
	}

	public static String percentText(int basisPoints) {
		return BigDecimal.valueOf(basisPoints, 2).stripTrailingZeros().toPlainString();
	}
}
