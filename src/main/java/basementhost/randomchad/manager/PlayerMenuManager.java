package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.ChanceRange;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.PlayerAccessSnapshot;
import basementhost.randomchad.model.PlayerMenuHolder;
import basementhost.randomchad.model.PlayerMenuSettings;
import basementhost.randomchad.model.PlayerMenuSettings.Button;
import basementhost.randomchad.model.PlayerMenuSettings.ColorView;
import basementhost.randomchad.model.PlayerMenuSettings.Colors;
import basementhost.randomchad.model.PlayerMenuSettings.Item;
import basementhost.randomchad.model.PlayerMenuSettings.Main;
import basementhost.randomchad.model.PlayerMenuSettings.MenuType;
import basementhost.randomchad.model.PlayerMenuSettings.Navigation;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.StorageMode;
import basementhost.randomchad.model.TimedOverride;
import basementhost.randomchad.model.TranslationColor;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.util.ColorUtil;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Consumer;

public final class PlayerMenuManager {
	private final UWUChatFork plugin;
	private final PluginCommand command;
	private final LanguageManager language;
	private final PlayerAccessManager access;

	public PlayerMenuManager(UWUChatFork plugin, PluginCommand command) {
		this.plugin = plugin;
		this.command = command;
		language = plugin.getLanguageManager();
		access = plugin.getPlayerAccessManager();
	}

	public void open(Player player) {
		UwuSettings settings = plugin.getSettingsManager().snapshot().settings();
		PlayerMenuSettings layout = settings.menu();
		if (!layout.allows(MenuType.CHEST)) {
			player.sendMessage(language.getMessage("menu.disabled"));
			return;
		}

		PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(player.getUniqueId());
		long now = System.currentTimeMillis();
		PlayerAccessSnapshot current = access.readCurrent(player, settings, preferences, now);
		boolean enabled = preferences.isEnabled(settings.defaultPlayerEnabled());
		int effectiveChance = enabled && settings.translation().enabled() && !current.bypass()
				? current.chanceBasisPoints() : 0;
		int regularChance = preferences.chance() == null
				? settings.chance(current.tier()) * ChanceSetting.POINTS_PER_PERCENT : preferences.chance().basisPoints();
		List<ChanceRange> ranges = access.adjustmentRanges(player).toList();
		Main main = layout.main();
		PlayerMenuHolder menu = new PlayerMenuHolder(plugin.getServer(), player.getUniqueId(), main.rows() * 9,
				title(main.title(), "menu.title", Map.of()));

		boolean canToggle = player.hasPermission("uwu.toggle");
		putMain(menu, main, Button.TOGGLE,
				language.getMessage(enabled ? "menu.toggle-on" : "menu.toggle-off"),
				List.of(language.getMessage(canToggle ? "menu.toggle-action" : "menu.locked")),
				canToggle ? target -> update(target, "toggle") : null);
		putMain(menu, main, Button.CHANCE, language.getMessage("menu.chance"),
				chanceDetails(effectiveChance, regularChance, preferences.activeChanceOverride(now)), null);
		putChanceStep(menu, main, Button.LOWER_CHANCE, "menu.chance-lower",
				ChanceRange.stepWithin(ranges, regularChance, -layout.decreaseBasisPoints()), ranges.isEmpty());
		putChanceStep(menu, main, Button.RAISE_CHANCE, "menu.chance-raise",
				ChanceRange.stepWithin(ranges, regularChance, layout.increaseBasisPoints()), ranges.isEmpty());
		putMain(menu, main, Button.COLORS, language.getMessage("menu.colors"),
				colorDetails(player, settings, preferences, now), target -> openColors(target, layout.colors().initialView(), 0));
		putMain(menu, main, Button.HELP, language.getMessage("menu.help"), List.of(), target -> {
			target.closeInventory();
			command.execute(target, "uwuchat", new String[]{"help"});
		});
		putMain(menu, main, Button.CLOSE, language.getMessage("menu.close"), List.of(), Player::closeInventory);
		player.openInventory(menu.getInventory());
	}

	private List<Component> chanceDetails(int effectiveChance, int regularChance, TimedOverride<ChanceSetting> timed) {
		List<Component> lore = new ArrayList<>();
		lore.add(language.getMessage("command.status.effective-chance", chanceText(effectiveChance)));
		lore.add(language.getMessage("menu.regular-chance", chanceText(regularChance)));
		if (timed != null) {
			lore.add(language.getMessage("command.setchance.timed-status",
					Map.of("chance", ChanceSetting.percentText(timed.value().basisPoints()), "expires", timed.expirationText())));
		}
		return lore;
	}

	private List<Component> colorDetails(Player player, UwuSettings settings, PlayerPreferences preferences, long now) {
		List<Component> lore = new ArrayList<>();
		String active = access.activeColor(player, settings, preferences, now);
		lore.add(language.getMessage("command.setcolor.current",
				Map.of("color", active == null ? ColorUtil.DEFAULT_PRESET : active)));
		TimedOverride<String> timed = access.activeColorOverride(settings, preferences, now);
		if (timed != null) {
			lore.add(language.getMessage("menu.saved-color",
					Map.of("color", preferences.color() == null ? ColorUtil.DEFAULT_PRESET : preferences.color().preset())));
			lore.add(language.getMessage("command.setcolor.timed-status", Map.of("expires", timed.expirationText())));
		}
		lore.add(language.getMessage("menu.colors-open"));
		return lore;
	}

	private void putChanceStep(PlayerMenuHolder menu, Main layout, Button button, String name,
			OptionalInt step, boolean locked) {
		Component title = language.getMessage(name);
		if (step.isEmpty()) {
			putMain(menu, layout, button, title, List.of(language.getMessage(locked ? "menu.locked" : "menu.chance-limit")), null);
			return;
		}
		int basisPoints = step.getAsInt();
		String input = BigDecimal.valueOf(basisPoints, 4).stripTrailingZeros().toPlainString();
		putMain(menu, layout, button, title, List.of(language.getMessage("menu.chance-target", chanceText(basisPoints))),
				player -> update(player, "setchance", input));
	}

	private void openColors(Player player, ColorView view, int requestedPage) {
		UwuSettings settings = plugin.getSettingsManager().snapshot().settings();
		if (!settings.menu().allows(MenuType.CHEST)) {
			return;
		}
		Colors colors = settings.menu().colors();
		PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(player.getUniqueId());
		long now = System.currentTimeMillis();
		String active = access.activeColor(player, settings, preferences, now);
		String activePreset = active == null ? ColorUtil.DEFAULT_PRESET : active;
		String savedPreset = preferences.color() == null ? ColorUtil.DEFAULT_PRESET : preferences.color().preset();
		boolean all = view == ColorView.ALL;
		String viewName = language.plain(all ? "menu.colors-view-all" : "menu.colors-view-available");
		List<String> choices = all ? access.allColors(settings) : access.personalColors(player, settings);
		int entriesPerPage = colors.entriesPerPage();
		int lastPage = (choices.size() - 1) / entriesPerPage;
		int page = Math.clamp(requestedPage, 0, lastPage);
		PlayerMenuHolder menu = new PlayerMenuHolder(plugin.getServer(), player.getUniqueId(), colors.rows() * 9,
				title(colors.title(), "menu.colors-title",
						Map.of("view", viewName, "page", Integer.toString(page + 1), "pages", Integer.toString(lastPage + 1))));
		int first = page * entriesPerPage;
		int count = Math.min(entriesPerPage, choices.size() - first);
		for (int slot = 0; slot < count; slot++) {
			String preset = choices.get(first + slot);
			boolean selectable = !all || access.canChooseColor(player, preset);
			List<Component> lore = new ArrayList<>();
			if (preset.equals(activePreset)) {
				lore.add(language.getMessage("menu.color-active"));
			}
			if (preset.equals(savedPreset)) {
				lore.add(language.getMessage("menu.color-saved"));
			}
			lore.add(language.getMessage(selectable ? "menu.color-select" : "menu.color-locked"));
			Component title = language.getMessage("menu.color-option", Map.of("color", preset));
			if (settings.colorFor(preset) instanceof TranslationColor.Solid solid && solid.color() != null) {
				title = title.colorIfAbsent(solid.color());
			}
			boolean glint = colors.highlightActive() && preset.equals(activePreset);
			menu.setItem(slot, item(colors.iconFor(preset), title, lore, glint), selectable ? target -> {
				command.execute(target, "uwuchat", new String[]{"setcolor", preset});
				if (plugin.getPlayerStateManager().mode() == StorageMode.MARIADB) {
					target.closeInventory();
				} else {
					openColors(target, view, page);
				}
			} : null);
		}
		if (page > 0) {
			putNavigation(menu, colors.buttons().get(Navigation.PREVIOUS), "menu.previous", target -> openColors(target, view, page - 1));
		}
		putNavigation(menu, colors.buttons().get(Navigation.BACK), "menu.back", this::open);
		if (page < lastPage) {
			putNavigation(menu, colors.buttons().get(Navigation.NEXT), "menu.next", target -> openColors(target, view, page + 1));
		}
		Item filter = colors.buttons().get(Navigation.FILTER);
		Component filterTitle = language.getMessage(all ? "menu.colors-show-available" : "menu.colors-show-all");
		Component filterLore = language.getMessage("menu.colors-current-view", Map.of("view", viewName));
		ColorView nextView = all ? ColorView.AVAILABLE : ColorView.ALL;
		menu.setItem(filter.slot(), item(filter.icon(), filterTitle, List.of(filterLore), false),
				target -> openColors(target, nextView, 0));
		player.openInventory(menu.getInventory());
	}

	public void click(Player player, PlayerMenuHolder menu, int slot) {
		Consumer<Player> action = menu.actionAt(slot);
		if (action == null || !menu.isOwner(player)) {
			return;
		}
		// Open or close a view after the current inventory click has been processed.
		plugin.getServer().getScheduler().runTask(plugin, () -> {
			if (plugin.getSettingsManager().snapshot().settings().menu().allows(MenuType.CHEST) && player.isOnline()
					&& player.getOpenInventory().getTopInventory().getHolder(false) == menu) {
				action.accept(player);
			}
		});
	}

	public void closeOpenMenus() {
		for (Player player : plugin.getServer().getOnlinePlayers()) {
			if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof PlayerMenuHolder) {
				player.closeInventory();
			}
		}
	}

	private void update(Player player, String... args) {
		command.execute(player, "uwuchat", args);
		if (plugin.getPlayerStateManager().mode() == StorageMode.MARIADB) {
			player.closeInventory();
		} else {
			open(player);
		}
	}

	private static Map<String, String> chanceText(int basisPoints) {
		return Map.of("chance", ChanceSetting.percentText(basisPoints));
	}

	private static void putMain(PlayerMenuHolder menu, Main layout, Button button, Component title,
			List<Component> lore, Consumer<Player> action) {
		Item appearance = layout.buttons().get(button);
		menu.setItem(appearance.slot(), item(appearance.icon(), title, lore, false), action);
	}

	private void putNavigation(PlayerMenuHolder menu, Item appearance, String name, Consumer<Player> action) {
		menu.setItem(appearance.slot(), item(appearance.icon(), language.getMessage(name), List.of(), false), action);
	}

	private Component title(String configured, String fallback, Map<String, String> placeholders) {
		return configured.isBlank() ? language.getMessage(fallback, placeholders) : language.renderTemplate(configured, placeholders);
	}

	private static ItemStack item(Material material, Component title, List<Component> lore, boolean active) {
		ItemStack stack = new ItemStack(material);
		stack.editMeta(meta -> {
			meta.customName(title.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
			meta.lore(lore.stream().map(line -> line.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE)).toList());
			if (active) {
				meta.setEnchantmentGlintOverride(true);
			}
		});
		return stack;
	}
}
