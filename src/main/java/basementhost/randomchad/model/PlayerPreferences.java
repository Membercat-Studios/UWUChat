package basementhost.randomchad.model;

public record PlayerPreferences(
		Boolean enabled,
		ChanceSetting chance,
		ColorSelection color,
		TimedOverride<ChanceSetting> timedChance,
		TimedOverride<String> timedColor
) {
	public static final PlayerPreferences EMPTY = new PlayerPreferences(null, null, null, null, null);

	public boolean isEnabled(boolean defaultEnabled) {
		return enabled == null ? defaultEnabled : enabled;
	}

	public TimedOverride<ChanceSetting> activeChanceOverride(long nowMillis) {
		return timedChance != null && timedChance.isActive(nowMillis) ? timedChance : null;
	}

	public ChanceSetting chanceAt(long nowMillis) {
		TimedOverride<ChanceSetting> active = activeChanceOverride(nowMillis);
		return active == null ? chance : active.value();
	}

	public PlayerPreferences withoutExpiredOverrides(long nowMillis) {
		TimedOverride<ChanceSetting> activeChance = activeChanceOverride(nowMillis);
		TimedOverride<String> activeColor = timedColor != null && timedColor.isActive(nowMillis) ? timedColor : null;
		return activeChance == timedChance && activeColor == timedColor
				? this : new PlayerPreferences(enabled, chance, color, activeChance, activeColor);
	}

	public PlayerPreferences withEnabled(boolean value) {
		return new PlayerPreferences(value, chance, color, timedChance, timedColor);
	}

	public PlayerPreferences withChance(ChanceSetting value) {
		return new PlayerPreferences(enabled, value, color, timedChance, timedColor);
	}

	public PlayerPreferences withColor(ColorSelection value) {
		return new PlayerPreferences(enabled, chance, value, timedChance, timedColor);
	}

	public PlayerPreferences withTimedChance(TimedOverride<ChanceSetting> value) {
		return new PlayerPreferences(enabled, chance, color, value, timedColor);
	}

	public PlayerPreferences withTimedColor(TimedOverride<String> value) {
		return new PlayerPreferences(enabled, chance, color, timedChance, value);
	}
}
