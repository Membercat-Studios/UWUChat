package basementhost.randomchad.listener;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.PlayerAccessSnapshot;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.RuntimeSnapshot;
import basementhost.randomchad.model.TranslationResult;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.service.UwuTransformer;
import basementhost.randomchad.util.ChatComponentUtil;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;

// obtain readForChat for chat transformation
public final class ChatListener implements Listener {
	private final UWUChatFork plugin;
	private final UwuTransformer transformer = new UwuTransformer();
	private final Map<AsyncChatEvent, PendingReward> pending = Collections.synchronizedMap(new IdentityHashMap<>());
	private final AtomicLong nextErrorLog = new AtomicLong();

	public ChatListener(UWUChatFork plugin) {
		this.plugin = plugin;
	}

	@EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
	public void onChat(AsyncChatEvent event) {
		RuntimeSnapshot runtime = plugin.getSettingsManager().snapshot();
		UwuSettings settings = runtime.settings();
		UUID playerId = event.getPlayer().getUniqueId();
		if (!plugin.getPlayerStateManager().ready(playerId)) {
			return;
		}
		PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(playerId);
		if (!settings.enabled() || !settings.translation().enabled()
				|| !preferences.isEnabled(settings.defaultPlayerEnabled())) {
			return;
		}
		// Keep a single expiration decision for the message across the permission lookup.
		long nowMillis = System.currentTimeMillis();
		ChanceSetting selectedChance = preferences.chanceAt(nowMillis);
		int upperBound = settings.maximumChance() * ChanceSetting.POINTS_PER_PERCENT;
		if (selectedChance != null) {
			upperBound = selectedChance.overwritten()
					? selectedChance.basisPoints() : Math.max(upperBound, selectedChance.basisPoints());
		}
		// Reuse one roll after permission lookup, including when a saved chance exceeds the tier defaults.
		int roll = ThreadLocalRandom.current().nextInt(ChanceSetting.FULL_CHANCE);
		if (roll >= upperBound) {
			return;
		}
		Component original = event.message();
		try {
			PlayerAccessSnapshot access = plugin.getPlayerAccessManager().readForChat(event.getPlayer(), settings, preferences, nowMillis);
			if (access == null || access.bypass() || roll >= access.chanceBasisPoints()) {
				return;
			}
			if (plugin.getSettingsManager().snapshot() != runtime
					|| plugin.getPlayerStateManager().preferences(playerId) != preferences) {
				return;
			}
			TranslationResult result = ChatComponentUtil.transform(
					original, settings, access.translationColor(), transformer, ThreadLocalRandom.current()
			);
			if (!result.changed()) {
				return;
			}
			event.message(result.message());
			if (settings.rewardsEnabled() && !settings.commands().isEmpty()) {
				pending.put(event, new PendingReward(playerId, access.sessionId(), runtime.revision(), result.message()));
			}
		} catch (RuntimeException exception) {
			pending.remove(event);
			event.message(original);
			long now = System.currentTimeMillis();
			long allowedAt = nextErrorLog.get();
			if (now >= allowedAt && nextErrorLog.compareAndSet(allowedAt, now + 30_000)) {
				plugin.getLogger().log(Level.WARNING, "Chat transformation failed; the original message was retained.", exception);
			}
		}
	}

	@EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = false)
	public void observeChat(AsyncChatEvent event) {
		PendingReward reward = pending.remove(event);
		if (reward == null || event.isCancelled() || !event.message().equals(reward.translated())) {
			return;
		}
		try {
			plugin.getServer().getScheduler().runTask(plugin, () -> plugin.getRewardManager().reward(
					reward.playerId(), reward.sessionId(), reward.revision()
			));
		} catch (IllegalPluginAccessException ignored) {
			// Hmm shutdown can begin between event observation and task submission.
		}
	}

	public void clear() {
		pending.clear();
	}

	private record PendingReward(UUID playerId, long sessionId, long revision, Component translated) {
	}
}
