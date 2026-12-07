package basementhost.randomchad.command;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.manager.ConfigSyncManager;
import basementhost.randomchad.manager.PlayerDialogueManager;
import basementhost.randomchad.manager.PlayerMenuManager;
import basementhost.randomchad.manager.PlayerStateManager;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.PlayerAccessSnapshot;
import basementhost.randomchad.model.PlayerMenuSettings;
import basementhost.randomchad.model.PlayerMenuSettings.MenuType;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.RuntimeSnapshot;
import basementhost.randomchad.model.TimedOverride;
import basementhost.randomchad.model.TranslationColor.Gradient;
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
import java.util.Objects;

// major command file
public final class UWUChatCommand implements CommandExecutor, TabCompleter {
	private static final List<String> DURATION_EXAMPLES = List.of("30m", "18h", "7d");

	private final UWUChatFork plugin;
	private final SetChanceCommand setChance;
	private final TranslationColorCommand color;
	private final PlayerMenuManager menus;
	private final PlayerDialogueManager dialogues;

	public UWUChatCommand(UWUChatFork plugin, PlayerMenuManager menus, PlayerDialogueManager dialogues) {
		this.plugin = plugin;
		this.menus = menus;
		this.dialogues = dialogues;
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
			if (sender instanceof Player player) {
				MenuType defaultMenu = menuSettings().availableDefault();
				if (defaultMenu != null) {
					openMenu(player, defaultMenu);
				} else {
					help(sender, label);
				}
			} else {
				information(sender, label);
			}
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("menu")) {
			menu(sender, label, args);
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("config")) {
			configSync(sender, args);
		} else if (name.equals("uwuchat") && args.length == 1 && args[0].equalsIgnoreCase("help")) {
			help(sender, label);
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("toggle")) {
			toggle(sender, Arrays.copyOfRange(args, 1, args.length), label + " toggle");
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("setchance")) {
			setChance.execute(sender, args);
		} else if (name.equals("uwuchat") && args[0].equalsIgnoreCase("setcolor")) {
			color.execute(sender, args);
		} else if (name.equals("uwuchat") && args.length == 1 && args[0].equalsIgnoreCase("status")) {
			status(sender);
		} else if (name.equals("uwuchat") && args.length == 1 && args[0].equalsIgnoreCase("sync")) {
			sync(sender);
		} else if (name.equals("uwuchat") && args.length == 1 && args[0].equalsIgnoreCase("reload")) {
			reload(sender);
		} else {
			sender.sendMessage(language().getMessage("command.usage"));
		}
		return true;
	}

	private void menu(CommandSender sender, String label, String[] args) {
		if (!(sender instanceof Player player)) {
			sender.sendMessage(language().getMessage("command.player-only"));
			return;
		}
		PlayerMenuSettings settings = menuSettings();
		MenuType requested = args.length == 2 ? MenuType.parse(args[1]) : null;
		if (args.length > 2 || (args.length == 2 && requested == null)) {
			player.sendMessage(language().getMessage("command.menu-usage", Map.of("label", label)));
			return;
		}
		if (requested == null) {
			requested = settings.availableDefault();
		}
		if (requested == null || !settings.enabled()) {
			player.sendMessage(language().getMessage("menu.disabled"));
		} else if (!settings.allows(requested)) {
			player.sendMessage(language().getMessage("menu.type-disabled", Map.of("type", requested.id())));
		} else {
			openMenu(player, requested);
		}
	}

	private void openMenu(Player player, MenuType type) {
		if (!plugin.getPlayerStateManager().ready(player.getUniqueId())) {
			player.sendMessage(language().getMessage("command.storage-loading"));
			return;
		}
		if (type == MenuType.CHEST) {
			dialogues.invalidate(player.getUniqueId());
			menus.open(player);
		} else {
			dialogues.open(player);
		}
	}

	private PlayerMenuSettings menuSettings() {
		return plugin.getSettingsManager().snapshot().settings().menu();
	}

	private static List<String> menuTypes(PlayerMenuSettings settings) {
		return Arrays.stream(MenuType.values()).filter(settings::allows).map(MenuType::id).toList();
	}

	private void information(CommandSender sender, String label) {
		LanguageManager language = language();
		sender.sendMessage(language.getMessage("command.info.header", Map.of("name", plugin.getPluginMeta().getName())));
		sender.sendMessage(language.getMessage("command.info.version", Map.of("version", plugin.getPluginMeta().getVersion())));
		sender.sendMessage(language.getMessage("command.info.author", Map.of("author", String.join(", ", plugin.getPluginMeta().getAuthors()))));
		sender.sendMessage(language.getMessage("command.info.language", Map.of("language", language.getCurrentLanguageName())));
		sender.sendMessage(language.getMessage("command.info.status"));
		help(sender, label);
	}

	private void help(CommandSender sender, String label) {
		LanguageManager language = language();
		Map<String, String> command = Map.of("label", label);
		UwuSettings settings = plugin.getSettingsManager().snapshot().settings();
		sender.sendMessage(language.getMessage("command.help.title"));
		if (settings.menu().availableDefault() != null) {
			sender.sendMessage(language.getMessage("command.help.menu", command));
			sender.sendMessage(language.getMessage("command.help.menu-types",
					Map.of("label", label, "types", String.join(" / ", menuTypes(settings.menu())))));
		}
		sender.sendMessage(language.getMessage("command.help.status", command));
		if (sender instanceof Player && sender.hasPermission("uwu.toggle")) {
			sender.sendMessage(language.getMessage("command.help.sync", command));
		}
		sender.sendMessage(language.getMessage("command.help.toggle", command));
		sender.sendMessage(language.getMessage("command.help.chance", command));
		sender.sendMessage(language.getMessage("command.help.color", command));
		if (settings.translationColors().get("sunset") instanceof Gradient) {
			sender.sendMessage(language.getMessage("command.help.gradient", command));
		}
		sender.sendMessage(language.getMessage("command.help.color-default", command));
		if (plugin.getPlayerAccessManager().canOverwriteColor(sender)) {
			sender.sendMessage(language.getMessage("command.help.timed-color", command));
		}
		if (plugin.getPlayerAccessManager().canOverwriteChance(sender)) {
			sender.sendMessage(language.getMessage("command.help.timed-chance", command));
		}
		if (sender.hasPermission("uwu.admin")) {
			sender.sendMessage(language.getMessage("command.help.reload", command));
			if (plugin.getConfigSync() != null) {
				sender.sendMessage(language.getMessage("config-sync.usage"));
			}
		}
	}

	private void status(CommandSender sender) {
		Player player = participatingPlayer(sender);
		if (player == null) {
			return;
		}
		if (!plugin.getPlayerStateManager().ready(player.getUniqueId())) {
			player.sendMessage(language().getMessage("command.storage-loading"));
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

	private void sync(CommandSender sender) {
		Player player = participatingPlayer(sender);
		if (player == null) {
			return;
		}
		PlayerStateManager players = plugin.getPlayerStateManager();
		player.sendMessage(language().getMessage("command.sync.details", Map.of(
				"mode", players.mode().name().toLowerCase(Locale.ROOT), "uuid", player.getUniqueId().toString())));
		var mariaDb = plugin.getSettingsManager().snapshot().settings().mariaDb();
		if (mariaDb == null) {
			player.sendMessage(language().getMessage("command.sync.local"));
			return;
		}
		player.sendMessage(language().getMessage("command.sync.group", Map.of("group", mariaDb.group())));
		players.sync(player);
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
		boolean defaultEnabled = plugin.getSettingsManager().snapshot().settings().defaultPlayerEnabled();
		Boolean fixed = args.length == 0 ? null : args[0].equalsIgnoreCase("on");
		plugin.getPlayerStateManager().update(player.getUniqueId(),
				current -> current.withEnabled(fixed == null ? !current.isEnabled(defaultEnabled) : fixed), sender,
				updated -> {
					String enabled = state(updated.isEnabled(defaultEnabled));
					sender.sendMessage(language().getMessage("command.toggle-updated", Map.of("state", enabled)));
				});
	}

	private void configSync(CommandSender sender, String[] args) {
		if (!sender.hasPermission("uwu.admin")) {
			sender.sendMessage(language().getMessage("command.no-permission"));
			return;
		}
		ConfigSyncManager sync = plugin.getConfigSync();
		if (sync == null) {
			sender.sendMessage(language().getMessage("config-sync.disabled"));
			return;
		}
		if (args.length == 2 && args[1].equalsIgnoreCase("status")) {
			sync.status(sender);
		} else if (args.length == 2 && args[1].equalsIgnoreCase("publish")) {
			try {
				RuntimeSnapshot candidate = plugin.getSettingsManager().prepare(language());
				if (candidate.localDraft() == null || !Objects.equals(candidate.settings().mariaDb(),
						plugin.getSettingsManager().snapshot().settings().mariaDb())) {
					throw new IllegalArgumentException("MariaDB connection or config-sync settings require a restart.");
				}
				sync.publish(sender, candidate.localDraft());
			} catch (IOException | InvalidConfigurationException | IllegalArgumentException exception) {
				sender.sendMessage(language().getMessage("command.reload-failed", Map.of("error", String.valueOf(exception.getMessage()))));
			}
		} else if (args.length == 3 && args[1].equalsIgnoreCase("rollback")) {
			try {
				long version = Long.parseLong(args[2]);
				if (version <= 0) {
					throw new NumberFormatException();
				}
				sync.rollback(sender, version);
			} catch (NumberFormatException exception) {
				sender.sendMessage(language().getMessage("config-sync.usage"));
			}
		} else {
			sender.sendMessage(language().getMessage("config-sync.usage"));
		}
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
			choices.add("help");
			if (sender instanceof Player && menuSettings().availableDefault() != null) {
				choices.add("menu");
			}
			if (canToggle) {
				choices.addAll(List.of("status", "sync", "toggle"));
			}
			if ("setcolor".startsWith(args[0].toLowerCase(Locale.ROOT))
					&& (sender instanceof Player || plugin.getPlayerAccessManager().canOverwriteColor(sender))) {
				choices.add("setcolor");
			}
			if (sender.hasPermission("uwu.admin")) {
				choices.add("reload");
				if (plugin.getConfigSync() != null) {
					choices.add("config");
				}
			}
			if ("setchance".startsWith(args[0].toLowerCase(Locale.ROOT))
					&& (plugin.getPlayerAccessManager().canOverwriteChance(sender)
					|| (sender instanceof Player player && plugin.getPlayerAccessManager().adjustmentRanges(player).findAny().isPresent()))) {
				choices.add("setchance");
			}
		} else if (name.equals("uwuchat") && args.length == 2 && args[0].equalsIgnoreCase("config")
				&& sender.hasPermission("uwu.admin") && plugin.getConfigSync() != null) {
			choices.addAll(List.of("status", "publish", "rollback"));
		} else if (name.equals("uwuchat") && args.length == 2 && args[0].equalsIgnoreCase("menu") && sender instanceof Player) {
			choices.addAll(menuTypes(menuSettings()));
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
				&& plugin.getPlayerAccessManager().canOverwriteChance(sender)) {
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
