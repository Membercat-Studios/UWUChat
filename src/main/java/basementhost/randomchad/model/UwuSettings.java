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
		List<String> suffixes,
		boolean defaultPlayerEnabled,
		boolean persistPlayers,
		StorageMode storageMode,
		boolean migrateYaml,
		boolean rewardsEnabled,
		int rewardCooldownSeconds,
		List<String> commands,
		boolean debug,
		PlayerMenuSettings menu
) {
	public UwuSettings {
		translationColors = Map.copyOf(translationColors);
		suffixes = List.copyOf(suffixes);
		commands = List.copyOf(commands);
	}

	public boolean hasColorPreset(String preset) {
		return preset != null && translationColors.containsKey(preset);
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
			boolean replaceLetters,
			boolean insertBeforePunctuation,
			boolean suffixEnabled,
			boolean protectUrls,
			boolean protectEmails
	) {
	}
}
