package basementhost.randomchad.command;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.PlayerAccessSnapshot;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.TimedOverride;
import basementhost.randomchad.model.UwuSettings;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// major command file
public final class UWUChatCommand implements CommandExecutor, TabCompleter {
	private static final List<String> DURATION_EXAMPLES = List.of("30m", "18h", "7d");

	private final UWUChatFork plugin;
	private final SetChanceCommand setChance;
	private final TranslationColorCommand color;

	public UWUChatCommand(UWUChatFork plugin) {
		this.plugin = plugin;
		setChance = new SetChanceCommand(plugin);
		color = new TranslationColorCommand(plugin);
	}

	@Override
	public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
		String name = command.getName().toLowerCase(Locale.ROOT);
		if (name.equals("uwuchattoggle")) {
			toggle(sender, args, label);
		} else if (name.equals("uwuchatreload") && args.length == 0) {
			reload(sender);
		} else if (name.equals("uwuchat") && args.length == 0) {
			information(sender, label);
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("toggle")) {
			toggle(sender, Arrays.copyOfRange(args, 1, args.length), label + " toggle");
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("setchance")) {
			setChance.execute(sender, args);
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("setcolor")) {
			color.execute(sender, args);
		} else if (name.equals("uwuchat") && args.length == 1 && args[0].equalsIgnoreCase("status")) {
			status(sender);
		} else if (name.equals("uwuchat") && args.length == 1 && args[0].equalsIgnoreCase("reload")) {
			reload(sender);
		} else {
			sender.sendMessage(language().getMessage("command.usage"));
		}
		return true;
	}

	private void information(CommandSender sender, String label) {
		LanguageManager language = language();
		sender.sendMessage(language.getMessage("command.info.header", Map.of("name", plugin.getPluginMeta().getName())));
		sender.sendMessage(language.getMessage("command.info.version", Map.of("version", plugin.getPluginMeta().getVersion())));
		sender.sendMessage(language.getMessage("command.info.author", Map.of("author", String.join(", ", plugin.getPluginMeta().getAuthors()))));
		sender.sendMessage(language.getMessage("command.info.language", Map.of("language", language.getCurrentLanguageName())));
		sender.sendMessage(language.getMessage("command.info.status"));
		sender.sendMessage(language.getMessage("command.info.help", Map.of("label", label)));
		if (sender instanceof Player) {
			sender.sendMessage(language.getMessage("command.setcolor.usage"));
		}
		if (plugin.getPlayerAccessManager().canOverwriteColor(sender)) {
			sender.sendMessage(language.getMessage("command.setcolor.admin-usage"));
		}
		if (sender.hasPermission(SetChanceCommand.OVERWRITE_PERMISSION)) {
			sender.sendMessage(language.getMessage("command.setchance.admin-usage"));
		}
	}

	private void status(CommandSender sender) {
		Player player = participatingPlayer(sender);
		if (player == null) {
			return;
		}
		UwuSettings settings = plugin.getSettingsManager().snapshot().settings();
		PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(player.getUniqueId());
		long nowMillis = System.currentTimeMillis();
		ChanceSetting savedChance = preferences.chance();
		PlayerAccessSnapshot access = plugin.getPlayerAccessManager().readCurrent(player, settings, preferences, nowMillis);
		boolean personalEnabled = preferences.isEnabled(settings.defaultPlayerEnabled());
		int effectiveChance = personalEnabled && settings.translation().enabled() && !access.bypass()
				? access.chanceBasisPoints() : 0;
		LanguageManager language = language();
		sender.sendMessage(language.getMessage("command.status.header"));
		sender.sendMessage(language.getMessage("command.status.personal", Map.of("state", state(personalEnabled))));
		sender.sendMessage(language.getMessage("command.status.tier", Map.of("tier",
				language.plain("state.tier." + access.tier().name().toLowerCase(Locale.ROOT)))));
		sender.sendMessage(language.getMessage("command.status.effective-chance",
				Map.of("chance", ChanceSetting.percentText(effectiveChance))));
		if (savedChance != null) {
			sender.sendMessage(language.getMessage("command.status.saved-chance",
					Map.of("chance", ChanceSetting.percentText(savedChance.basisPoints()))));
		}
		TimedOverride<ChanceSetting> override = preferences.activeChanceOverride(nowMillis);
		if (override != null) {
			sender.sendMessage(language.getMessage("command.setchance.timed-status",
					Map.of("chance", ChanceSetting.percentText(override.value().basisPoints()),
							"expires", override.expirationText())));
		}
		sender.sendMessage(language.getMessage("command.status.bypass", Map.of("state", state(access.bypass()))));
		sender.sendMessage(language.getMessage("command.status.global", Map.of("state", state(settings.translation().enabled()))));
	}

	private void toggle(CommandSender sender, String[] args, String label) {
		Player player = participatingPlayer(sender);
		if (player == null) {
			return;
		}
		if (args.length > 1 || (args.length == 1 && !args[0].equalsIgnoreCase("on") && !args[0].equalsIgnoreCase("off"))) {
			sender.sendMessage(language().getMessage("command.toggle-usage", Map.of("label", label)));
			return;
		}
		boolean previous = plugin.getPlayerStateManager().isEnabled(player.getUniqueId(),
				plugin.getSettingsManager().snapshot().settings().defaultPlayerEnabled());
		boolean enabled = args.length == 0 ? !previous : args[0].equalsIgnoreCase("on");
		plugin.getPlayerStateManager().setEnabled(player.getUniqueId(), enabled);
		sender.sendMessage(language().getMessage("command.toggle-updated", Map.of("state", state(enabled))));
	}

	private Player participatingPlayer(CommandSender sender) {
		if (!sender.hasPermission("uwu.toggle")) {
			sender.sendMessage(language().getMessage("command.no-permission"));
			return null;
		}
		if (!(sender instanceof Player player)) {
			sender.sendMessage(language().getMessage("command.player-only"));
			return null;
		}
		return player;
	}

	private void reload(CommandSender sender) {
		if (!sender.hasPermission("uwu.admin")) {
			sender.sendMessage(language().getMessage("command.no-permission"));
			return;
		}
		try {
			boolean enabled = plugin.reloadPluginSettings();
			sender.sendMessage(language().getMessage(enabled ? "command.reload-success" : "plugin.disabled-by-config"));
		} catch (IOException | InvalidConfigurationException | IllegalArgumentException exception) {
			plugin.getLogger().warning("Reload rejected; keeping the previous settings: " + exception.getMessage());
			sender.sendMessage(language().getMessage("command.reload-failed", Map.of("error", String.valueOf(exception.getMessage()))));
		}
	}

	private String state(boolean enabled) {
		return language().plain(enabled ? "state.on" : "state.off");
	}

	private LanguageManager language() {
		return plugin.getLanguageManager();
	}

	@Override
	public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
		String name = command.getName().toLowerCase(Locale.ROOT);
		boolean canToggle = sender instanceof Player && sender.hasPermission("uwu.toggle");
		List<String> choices = new ArrayList<>();
		if (name.equals("uwuchat") && args.length == 1) {
			if (canToggle) {
				choices.addAll(List.of("status", "toggle"));
			}
			if ("setcolor".startsWith(args[0].toLowerCase(Locale.ROOT))
					&& (sender instanceof Player || plugin.getPlayerAccessManager().canOverwriteColor(sender))) {
				choices.add("setcolor");
			}
			if (sender.hasPermission("uwu.admin")) {
				choices.add("reload");
			}
			if ("setchance".startsWith(args[0].toLowerCase(Locale.ROOT))
					&& (sender.hasPermission(SetChanceCommand.OVERWRITE_PERMISSION)
					|| (sender instanceof Player player && plugin.getPlayerAccessManager().adjustmentRanges(player).findAny().isPresent()))) {
				choices.add("setchance");
			}
		} else if (name.equals("uwuchat") && args.length >= 2 && args.length <= 4 && args[0].equalsIgnoreCase("setcolor")) {
			boolean canOverwrite = plugin.getPlayerAccessManager().canOverwriteColor(sender);
			if (args.length == 2) {
				if (sender instanceof Player) {
					choices.addAll(color.options(sender, plugin.getSettingsManager().snapshot().settings(), false));
				}
				if (canOverwrite) {
					for (Player player : plugin.getServer().getOnlinePlayers()) {
						choices.add(player.getName());
					}
				}
			} else if (canOverwrite && args.length == 3) {
				choices.addAll(color.options(sender, plugin.getSettingsManager().snapshot().settings(), true));
			} else if (canOverwrite) {
				choices.addAll(DURATION_EXAMPLES);
			}
		} else if (name.equals("uwuchat") && args.length >= 2 && args[0].equalsIgnoreCase("setchance")
				&& sender.hasPermission(SetChanceCommand.OVERWRITE_PERMISSION)) {
			if (args.length == 2) {
				for (Player player : plugin.getServer().getOnlinePlayers()) {
					choices.add(player.getName());
				}
			} else if (args.length == 4) {
				choices.addAll(DURATION_EXAMPLES);
			}
		} else if (canToggle && ((name.equals("uwuchat") && args.length == 2 && args[0].equalsIgnoreCase("toggle"))
				|| (name.equals("uwuchattoggle") && args.length == 1))) {
			choices.addAll(List.of("on", "off"));
		}
		String typed = args.length == 0 ? "" : args[args.length - 1].toLowerCase(Locale.ROOT);
		return choices.stream().distinct().filter(choice -> choice.toLowerCase(Locale.ROOT).startsWith(typed)).toList();
	}
}
