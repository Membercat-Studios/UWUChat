package basementhost.randomchad.model;

import net.kyori.adventure.text.format.TextColor;

import java.util.List;

// UWU
public record UwuSettings(
		boolean enabled,
		String language,
		int highChance,
		int mediumChance,
		int lowChance,
		TranslationOptions translation,
		TextColor color,
		List<String> suffixes,
		boolean defaultPlayerEnabled,
		boolean persistPlayers,
		boolean rewardsEnabled,
		int rewardCooldownSeconds,
		List<String> commands,
		boolean debug
) {
	public UwuSettings {
		suffixes = List.copyOf(suffixes);
		commands = List.copyOf(commands);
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
