package basementhost.randomchad.command;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.ChanceRange;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.TimedOverride;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

// exclusive setchance logic
final class SetChanceCommand {
	private final UWUChatFork plugin;

	SetChanceCommand(UWUChatFork plugin) {
		this.plugin = plugin;
	}

	void execute(CommandSender sender, String[] args) {
		LanguageManager language = plugin.getLanguageManager();
		if (args.length < 2 || args.length > 4) {
			sender.sendMessage(language.getMessage("command.setchance.usage"));
			return;
		}
		if (args.length >= 3) {
			overwrite(sender, args);
			return;
		}
		if (!(sender instanceof Player player)) {
			sender.sendMessage(language.getMessage("command.player-only"));
			return;
		}
		List<ChanceRange> ranges = plugin.getPlayerAccessManager().adjustmentRanges(player).distinct().toList();
		if (ranges.isEmpty()) {
			sender.sendMessage(language.getMessage("command.no-permission"));
			return;
		}
		ChanceSetting requested = parse(sender, args[1], false);
		if (requested == null) {
			return;
		}
		if (ranges.stream().noneMatch(range -> range.contains(requested.basisPoints()))) {
			String allowed = ranges.stream()
					.map(range -> range.minimumPercent() + "-" + range.maximumPercent() + "%")
					.sorted()
					.collect(Collectors.joining(", "));
			sender.sendMessage(language.getMessage("command.setchance.outside-range", Map.of("ranges", allowed)));
			return;
		}
		plugin.getPlayerStateManager().update(player.getUniqueId(), current -> current.withChance(requested), sender,
				updated -> sender.sendMessage(language.getMessage("command.setchance.saved",
						Map.of("chance", ChanceSetting.percentText(requested.basisPoints())))));
	}

	private void overwrite(CommandSender sender, String[] args) {
		LanguageManager language = plugin.getLanguageManager();
		if (!plugin.getPlayerAccessManager().canOverwriteChance(sender)) {
			sender.sendMessage(language.getMessage("command.no-permission"));
			return;
		}
		ChanceSetting requested = parse(sender, args[2], true);
		if (requested == null) {
			return;
		}
		String name = args[1];
		OfflinePlayer target = plugin.getServer().getPlayerExact(name);
		if (target == null) {
			target = plugin.getServer().getOfflinePlayerIfCached(name);
		}
		if (target == null) {
			sender.sendMessage(language.getMessage("command.setchance.player-not-found", Map.of("player", name)));
			return;
		}
		String targetName = target.getName() == null ? name : target.getName();
		String chance = ChanceSetting.percentText(requested.basisPoints());
		Player online = target.getPlayer();
		if (args.length == 4) {
			long expiresAt = OverrideDuration.parse(sender, language, args[3]);
			if (expiresAt == 0) {
				return;
			}
			Map<String, String> placeholders = Map.of("player", targetName, "chance", chance, "duration", args[3]);
			plugin.getPlayerStateManager().update(target.getUniqueId(), current -> current.withTimedChance(new TimedOverride<>(requested, expiresAt)),
					sender, updated -> notify(sender, online, "command.setchance.timed-success", "command.setchance.timed-overwritten", placeholders));
			return;
		}
		Map<String, String> placeholders = Map.of("player", targetName, "chance", chance);
		plugin.getPlayerStateManager().update(target.getUniqueId(), current -> current.withChance(requested), sender,
				updated -> notify(sender, online, "command.setchance.overwrite-success", "command.setchance.overwritten", placeholders));
	}

	private void notify(CommandSender sender, Player online, String sent, String received, Map<String, String> placeholders) {
		LanguageManager language = plugin.getLanguageManager();
		sender.sendMessage(language.getMessage(sent, placeholders));
		if (online != null && online != sender && online.isOnline()) {
			online.sendMessage(language.getMessage(received, placeholders));
		}
	}

	private ChanceSetting parse(CommandSender sender, String input, boolean overwritten) {
		try {
			return ChanceSetting.parse(input, overwritten);
		} catch (IllegalArgumentException exception) {
			sender.sendMessage(plugin.getLanguageManager().getMessage("command.setchance.invalid"));
			return null;
		}
	}
}
