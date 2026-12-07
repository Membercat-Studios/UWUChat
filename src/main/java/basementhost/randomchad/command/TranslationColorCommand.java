package basementhost.randomchad.command;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.ColorSelection;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.TimedOverride;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.util.ColorUtil;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Locale;
import java.util.Map;

final class TranslationColorCommand {
	private final UWUChatFork plugin;

	TranslationColorCommand(UWUChatFork plugin) {
		this.plugin = plugin;
	}

	void execute(CommandSender sender, String[] args) {
		if (args.length == 3 || args.length == 4) {
			overwrite(sender, args);
			return;
		}
		LanguageManager language = plugin.getLanguageManager();
		if (!(sender instanceof Player player)) {
			sender.sendMessage(language.getMessage(plugin.getPlayerAccessManager().canOverwriteColor(sender)
					? "command.setcolor.admin-usage" : "command.player-only"));
			return;
		}
		UwuSettings settings = plugin.getSettingsManager().snapshot().settings();
		if (args.length == 1) {
			if (!plugin.getPlayerStateManager().ready(player.getUniqueId())) {
				player.sendMessage(language.getMessage("command.storage-loading"));
				return;
			}
			PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(player.getUniqueId());
			long nowMillis = System.currentTimeMillis();
			String active = plugin.getPlayerAccessManager().activeColor(player, settings, preferences, nowMillis);
			player.sendMessage(language.getMessage("command.setcolor.current",
					Map.of("color", active == null ? ColorUtil.DEFAULT_PRESET : active)));
			TimedOverride<String> override = plugin.getPlayerAccessManager().activeColorOverride(settings, preferences, nowMillis);
			if (override != null) {
				player.sendMessage(language.getMessage("command.setcolor.timed-status",
						Map.of("expires", override.expirationText())));
			}
			showOptions(player, language, settings);
			return;
		}
		if (args.length != 2) {
			player.sendMessage(language.getMessage("command.setcolor.usage"));
			return;
		}
		String preset = args[1].toLowerCase(Locale.ROOT);
		if (preset.equals(ColorUtil.DEFAULT_PRESET)) {
			plugin.getPlayerStateManager().update(player.getUniqueId(), current -> current.withColor(null), sender,
					updated -> player.sendMessage(language.getMessage("command.setcolor.reset")));
		} else if (!settings.hasColorPreset(preset)) {
			player.sendMessage(language.getMessage("command.setcolor.unknown", Map.of("color", preset)));
			showOptions(player, language, settings);
		} else if (!plugin.getPlayerAccessManager().canChooseColor(player, preset)) {
			player.sendMessage(language.getMessage("command.setcolor.locked", Map.of("color", preset)));
		} else {
			plugin.getPlayerStateManager().update(player.getUniqueId(), current -> current.withColor(new ColorSelection(preset, false)),
					sender, updated -> player.sendMessage(language.getMessage("command.setcolor.saved", Map.of("color", preset))));
		}
	}

	private void overwrite(CommandSender sender, String[] args) {
		LanguageManager language = plugin.getLanguageManager();
		if (!plugin.getPlayerAccessManager().canOverwriteColor(sender)) {
			sender.sendMessage(language.getMessage("command.no-permission"));
			return;
		}
		UwuSettings settings = plugin.getSettingsManager().snapshot().settings();
		String preset = args[2].toLowerCase(Locale.ROOT);
		boolean reset = preset.equals(ColorUtil.DEFAULT_PRESET);
		if (!reset && !settings.hasColorPreset(preset)) {
			sender.sendMessage(language.getMessage("command.setcolor.unknown", Map.of("color", preset)));
			return;
		}
		String name = args[1];
		OfflinePlayer target = plugin.getServer().getPlayerExact(name);
		if (target == null) {
			target = plugin.getServer().getOfflinePlayerIfCached(name);
		}
		if (target == null) {
			sender.sendMessage(language.getMessage("command.setcolor.player-not-found", Map.of("player", name)));
			return;
		}
		String targetName = target.getName() == null ? name : target.getName();
		Player online = target.getPlayer();
		if (args.length == 4) {
			long expiresAt = OverrideDuration.parse(sender, language, args[3]);
			if (expiresAt == 0) {
				return;
			}
			Map<String, String> placeholders = Map.of("player", targetName, "color", preset, "duration", args[3]);
			plugin.getPlayerStateManager().update(target.getUniqueId(), current -> current.withTimedColor(new TimedOverride<>(preset, expiresAt)),
					sender, updated -> notify(sender, online, "command.setcolor.timed-success", "command.setcolor.timed-overwritten", placeholders));
			return;
		}
		Map<String, String> placeholders = Map.of("player", targetName, "color", preset);
		plugin.getPlayerStateManager().update(target.getUniqueId(), current -> current.withColor(reset ? null : new ColorSelection(preset, true)),
				sender, updated -> notify(sender, online, "command.setcolor.overwrite-success", "command.setcolor.overwritten", placeholders));
	}

	private void notify(CommandSender sender, Player online, String sent, String received, Map<String, String> placeholders) {
		LanguageManager language = plugin.getLanguageManager();
		sender.sendMessage(language.getMessage(sent, placeholders));
		if (online != null && online != sender && online.isOnline()) {
			online.sendMessage(language.getMessage(received, placeholders));
		}
	}

	List<String> options(CommandSender sender, UwuSettings settings, boolean overwrite) {
		if (overwrite) {
			return plugin.getPlayerAccessManager().allColors(settings);
		}
		return sender instanceof Player player
				? plugin.getPlayerAccessManager().personalColors(player, settings) : List.of(ColorUtil.DEFAULT_PRESET);
	}

	private void showOptions(Player player, LanguageManager language, UwuSettings settings) {
		player.sendMessage(language.getMessage("command.setcolor.options",
				Map.of("colors", String.join(", ", options(player, settings, false)))));
	}
}
