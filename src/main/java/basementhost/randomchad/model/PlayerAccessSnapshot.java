package basementhost.randomchad.model;

public record PlayerAccessSnapshot(
		String accountName, TranslationTier tier, boolean bypass, long sessionId, int chanceBasisPoints,
		TranslationColor translationColor
) {
}
