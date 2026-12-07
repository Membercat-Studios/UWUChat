package basementhost.randomchad.model;

import java.util.List;
import java.util.Map;

// UWU
public record UwuSettings(
		boolean enabled,
		String language,
		int highChance,
		int mediumChance,
		int lowChance,
		TranslationOptions translation,
		TranslationColor.Paint color,
		Map<String, TranslationColor> translationColors,
		boolean defaultPlayerEnabled,
		boolean persistPlayers,
		StorageMode storageMode,
		boolean migrateYaml,
		MariaDbSettings mariaDb,
		boolean rewardsEnabled,
		int rewardCooldownSeconds,
		List<String> commands,
		boolean debug,
		PlayerMenuSettings menu,
		TransformationSettings transformations
) {
	public UwuSettings {
		translationColors = Map.copyOf(translationColors);
		commands = List.copyOf(commands);
	}

	public boolean hasColorPreset(String preset) {
		return preset != null && translationColors.containsKey(preset);
	}

	public UwuSettings withShared(int high, int medium, int low, TranslationOptions options, TranslationColor.Paint defaultColor,
			Map<String, TranslationColor> colors, boolean defaultEnabled, TransformationSettings rules) {
		return new UwuSettings(enabled, language, high, medium, low, options, defaultColor, colors, defaultEnabled, persistPlayers,
				storageMode, migrateYaml, mariaDb, rewardsEnabled, rewardCooldownSeconds, commands, debug, menu, rules);
	}

	public TranslationColor colorFor(String preset) {
		return preset == null ? color : translationColors.getOrDefault(preset, color);
	}

	public int chance(TranslationTier tier) {
		return switch (tier) {
			case HIGH -> highChance;
			case MEDIUM -> mediumChance;
			case LOW -> lowChance;
			case NONE -> 0;
		};
	}

	public int maximumChance() {
		return Math.max(highChance, Math.max(mediumChance, lowChance));
	}

	public record TranslationOptions(
			boolean enabled,
			boolean insertBeforePunctuation,
			boolean suffixEnabled,
			boolean protectUrls,
			boolean protectEmails
	) {
	}
}
