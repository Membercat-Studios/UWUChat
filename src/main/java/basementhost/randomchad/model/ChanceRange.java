package basementhost.randomchad.model;

import java.util.List;
import java.util.OptionalInt;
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

	public static OptionalInt stepWithin(List<ChanceRange> ranges, int current, int delta) {
		int direction = Integer.signum(delta);
		int step = Math.abs(delta);
		int withinRange = 0;
		int nextBoundary = ChanceSetting.FULL_CHANCE + 1;
		for (ChanceRange range : ranges) {
			int minimum = range.minimumPercent * ChanceSetting.POINTS_PER_PERCENT;
			int maximum = range.maximumPercent * ChanceSetting.POINTS_PER_PERCENT;
			int near = ((direction > 0 ? minimum : maximum) - current) * direction;
			int far = ((direction > 0 ? maximum : minimum) - current) * direction;
			if (near > 0) {
				nextBoundary = Math.min(nextBoundary, near);
			} else if (far > 0) {
				withinRange = Math.max(withinRange, Math.min(step, far));
			}
		}
		// Reach the edge of this range before stepping into a separate permitted range.
		int change = withinRange > 0 ? withinRange : nextBoundary;
		return change <= ChanceSetting.FULL_CHANCE ? OptionalInt.of(current + direction * change) : OptionalInt.empty();
	}
}
