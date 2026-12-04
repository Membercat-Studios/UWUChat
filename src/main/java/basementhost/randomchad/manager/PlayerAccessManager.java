package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.model.ChanceRange;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.ColorSelection;
import basementhost.randomchad.model.PlayerAccessSnapshot;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.TimedOverride;
import basementhost.randomchad.model.TranslationTier;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.IllegalPluginAccessException;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.Stream;

public final class PlayerAccessManager {
	public static final String COLOR_PERMISSION_PREFIX = "uwuchat.setcolor.";
	public static final String ALL_COLORS_PERMISSION = COLOR_PERMISSION_PREFIX + "*";
	public static final String OVERWRITE_COLOR_PERMISSION = COLOR_PERMISSION_PREFIX + "overwrite";
	private static final long CHAT_PERMISSION_TIMEOUT_MILLIS = 250;

	private final UWUChatFork plugin;
	// Session IDs are assigned and removed on the server thread.
	private final Map<UUID, Long> sessions = new HashMap<>();
	private long nextSessionId;

	public PlayerAccessManager(UWUChatFork plugin) {
		this.plugin = plugin;
	}

	public PlayerAccessSnapshot readForChat(Player sender, UwuSettings settings, PlayerPreferences preferences, long nowMillis) {
		if (plugin.getServer().isPrimaryThread()) {
			return readOnlineSender(sender, settings, preferences, nowMillis);
		}
		// Permission providers run on the server thread. The chat callback keeps ownership of the event.
		FutureTask<PlayerAccessSnapshot> request = new FutureTask<>(() -> readOnlineSender(sender, settings, preferences, nowMillis));
		BukkitTask task;
		try {
			task = plugin.getServer().getScheduler().runTask(plugin, request);
		} catch (IllegalPluginAccessException ignored) {
			return null;
		}
		try {
			return request.get(CHAT_PERMISSION_TIMEOUT_MILLIS, TimeUnit.MILLISECONDS);
		} catch (TimeoutException ignored) {
			return null;
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			return null;
		} catch (ExecutionException exception) {
			throw new IllegalStateException("Could not read the sender's chat permissions", exception.getCause());
		} finally {
			if (request.cancel(false)) {
				task.cancel();
			}
		}
	}

	private PlayerAccessSnapshot readOnlineSender(Player sender, UwuSettings settings, PlayerPreferences preferences, long nowMillis) {
		if (!plugin.isEnabled() || plugin.getServer().getPlayer(sender.getUniqueId()) != sender || !sender.isOnline()) {
			return null;
		}
		return readCurrent(sender, settings, preferences, nowMillis);
	}

	public PlayerAccessSnapshot readCurrent(Player player, UwuSettings settings, PlayerPreferences preferences, long nowMillis) {
		long sessionId = sessions.computeIfAbsent(player.getUniqueId(), ignored -> ++nextSessionId);
		TranslationTier tier = TranslationTier.NONE;
		if (player.hasPermission("uwu.translate.high")) {
			tier = TranslationTier.HIGH;
		} else if (player.hasPermission("uwu.translate.medium")) {
			tier = TranslationTier.MEDIUM;
		} else if (player.hasPermission("uwu.translate.low")) {
			tier = TranslationTier.LOW;
		}
		int chance = settings.chance(tier) * ChanceSetting.POINTS_PER_PERCENT;
		boolean bypass = player.hasPermission("uwu.bypass");
		ChanceSetting selectedChance = preferences.chanceAt(nowMillis);
		if (!bypass && selectedChance != null && (selectedChance.overwritten()
				|| adjustmentRanges(player).anyMatch(range -> range.contains(selectedChance.basisPoints())))) {
			chance = selectedChance.basisPoints();
		}
		String preset = activeColor(player, settings, preferences, nowMillis);
		return new PlayerAccessSnapshot(player.getName(), tier, bypass, sessionId, chance, settings.colorFor(preset));
	}

	public String activeColor(Player player, UwuSettings settings, PlayerPreferences preferences, long nowMillis) {
		TimedOverride<String> override = activeColorOverride(settings, preferences, nowMillis);
		if (override != null) {
			return override.value();
		}
		ColorSelection saved = preferences.color();
		if (saved != null && settings.hasColorPreset(saved.preset())
				&& (saved.overwritten() || canChooseColor(player, saved.preset()))) {
			return saved.preset();
		}
		return null;
	}

	public TimedOverride<String> activeColorOverride(UwuSettings settings, PlayerPreferences preferences, long nowMillis) {
		TimedOverride<String> override = preferences.timedColor();
		if (override != null && override.isActive(nowMillis)
				&& (ColorUtil.DEFAULT_PRESET.equals(override.value()) || settings.hasColorPreset(override.value()))) {
			return override;
		}
		return null;
	}

	public boolean canChooseColor(Player player, String preset) {
		if (ColorUtil.DEFAULT_PRESET.equals(preset)) {
			return true;
		}
		String permission = COLOR_PERMISSION_PREFIX + preset;
		if (player.isPermissionSet(permission)) {
			return player.hasPermission(permission);
		}
		return player.hasPermission(ALL_COLORS_PERMISSION);
	}

	public List<String> allColors(UwuSettings settings) {
		return Stream.concat(Stream.of(ColorUtil.DEFAULT_PRESET), settings.translationColors().keySet().stream().sorted()).toList();
	}

	public List<String> personalColors(Player player, UwuSettings settings) {
		return allColors(settings).stream().filter(preset -> canChooseColor(player, preset)).toList();
	}

	public boolean canOverwriteColor(CommandSender sender) {
		return canOverwrite(sender, OVERWRITE_COLOR_PERMISSION);
	}

	public boolean canOverwriteChance(CommandSender sender) {
		return canOverwrite(sender, "uwuchat.setchance.overwrite");
	}

	private static boolean canOverwrite(CommandSender sender, String permission) {
		if (!sender.hasPermission(permission)) {
			return false;
		}
		// A wildcard can unlock personal choices without granting administrative access.
		return sender.isOp() || sender.getEffectivePermissions().stream()
				.anyMatch(info -> info.getValue() && permission.equals(info.getPermission()));
	}

	// Read concrete grants for this player so separate intervals cannot grant the gap between them.
	public Stream<ChanceRange> adjustmentRanges(Player player) {
		if (player.hasPermission("uwuchat.setchance.0-100")) {
			return Stream.of(new ChanceRange(0, 100));
		}
		return player.getEffectivePermissions().stream()
				.filter(PermissionAttachmentInfo::getValue)
				.map(PermissionAttachmentInfo::getPermission)
				.filter(node -> node.startsWith("uwuchat.setchance."))
				.map(node -> {
					ChanceRange range = ChanceRange.fromPermission(node);
					return range != null && player.hasPermission(node) ? range : null;
				})
				.filter(Objects::nonNull);
	}

	public void remove(UUID playerId) {
		sessions.remove(playerId);
	}

	public void clear() {
		sessions.clear();
	}
}
