package basementhost.randomchad.model;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record ChanceRange(int minimumPercent, int maximumPercent) {
	private static final Pattern NODE = Pattern.compile("uwuchat\\.setchance\\.([0-9]{1,3})-([0-9]{1,3})");

	public static ChanceRange fromPermission(String permission) {
		Matcher match = NODE.matcher(permission);
		if (!match.matches()) {
			return null;
		}
		int minimum = Integer.parseInt(match.group(1));
		int maximum = Integer.parseInt(match.group(2));
		return minimum <= maximum && maximum <= 100 ? new ChanceRange(minimum, maximum) : null;
	}

	public boolean contains(int basisPoints) {
		return basisPoints >= minimumPercent * ChanceSetting.POINTS_PER_PERCENT
				&& basisPoints <= maximumPercent * ChanceSetting.POINTS_PER_PERCENT;
	}
}
