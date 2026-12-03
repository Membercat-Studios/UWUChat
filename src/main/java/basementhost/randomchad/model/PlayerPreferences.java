package basementhost.randomchad.model;

public record PlayerPreferences(Boolean enabled, ChanceSetting chance, ColorSelection color) {
	public static final PlayerPreferences EMPTY = new PlayerPreferences(null, null, null);

	public PlayerPreferences withEnabled(boolean value) {
		return new PlayerPreferences(value, chance, color);
	}

	public PlayerPreferences withChance(ChanceSetting value) {
		return new PlayerPreferences(enabled, value, color);
	}

	public PlayerPreferences withColor(ColorSelection value) {
		return new PlayerPreferences(enabled, chance, value);
	}
}
