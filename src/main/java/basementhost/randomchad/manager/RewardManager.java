package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.model.PlayerAccessSnapshot;
import basementhost.randomchad.model.RuntimeSnapshot;
import basementhost.randomchad.model.UwuSettings;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;

// Manager used on the server thread only, including cooldown reservations.
public final class RewardManager {
	private static final long PRUNE_INTERVAL_NANOS = TimeUnit.MINUTES.toNanos(1);

	private final UWUChatFork plugin;
	private final Map<UUID, Long> lastRewards = new HashMap<>();
	private long lastPrune = System.nanoTime();

	public RewardManager(UWUChatFork plugin) {
		this.plugin = plugin;
	}

	public void reward(UUID playerId, long sessionId, long revision) {
		RuntimeSnapshot runtime = plugin.getSettingsManager().snapshot();
		UwuSettings settings = runtime.settings();
		if (!plugin.isEnabled() || runtime.revision() != revision || !settings.enabled()
				|| !settings.translation().enabled() || !settings.rewardsEnabled() || settings.commands().isEmpty()
				|| !plugin.getPlayerStateManager().isEnabled(playerId, settings.defaultPlayerEnabled())) {
			return;
		}
		Player player = plugin.getServer().getPlayer(playerId);
		if (player == null || !player.isOnline()) {
			return;
		}
		long now = System.nanoTime();
		long cooldown = TimeUnit.SECONDS.toNanos(settings.rewardCooldownSeconds());
		pruneExpired(now, cooldown);
		Long lastReward = lastRewards.get(playerId);
		if (lastReward != null && now - lastReward < cooldown) {
			return;
		}
		PlayerAccessSnapshot access = plugin.getPlayerAccessManager().readCurrent(
				player, settings, plugin.getPlayerStateManager().preferences(playerId), System.currentTimeMillis()
		);
		if (access.sessionId() != sessionId || access.bypass() || access.chanceBasisPoints() <= 0) {
			return;
		}
		// Reserve before dispatch, since a configured command may trigger another chat event.
		lastRewards.put(playerId, now);
		for (String command : settings.commands()) {
			if (!plugin.isEnabled() || plugin.getSettingsManager().snapshot().revision() != revision) {
				break;
			}
			String parsed = command.replace("%player%", access.accountName());
			try {
				if (!plugin.getServer().dispatchCommand(plugin.getServer().getConsoleSender(), parsed)) {
					plugin.getLogger().warning("A configured UwU reward command was not recognized.");
				}
			} catch (RuntimeException exception) {
				plugin.getLogger().log(Level.WARNING, "A configured UwU reward command failed.", exception);
			}
		}
	}

	private void pruneExpired(long now, long cooldown) {
		if (now - lastPrune < PRUNE_INTERVAL_NANOS) {
			return;
		}
		lastPrune = now;
		long retention = Math.max(PRUNE_INTERVAL_NANOS, cooldown);
		lastRewards.entrySet().removeIf(entry -> now - entry.getValue() >= retention);
	}

	public void clear() {
		lastRewards.clear();
	}
}
