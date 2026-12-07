package basementhost.randomchad.manager;

import basementhost.randomchad.UWUChatFork;
import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.PlayerAccessSnapshot;
import basementhost.randomchad.model.PlayerMenuHolder;
import basementhost.randomchad.model.PlayerMenuSettings.ColorView;
import basementhost.randomchad.model.PlayerMenuSettings.DialogueLabel;
import basementhost.randomchad.model.PlayerMenuSettings.MenuType;
import basementhost.randomchad.model.PlayerPreferences;
import basementhost.randomchad.model.RuntimeSnapshot;
import basementhost.randomchad.model.StorageMode;
import basementhost.randomchad.model.TimedOverride;
import basementhost.randomchad.model.TranslationColor;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.util.ColorUtil;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.dialog.DialogResponseView;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.DialogBase.DialogAfterAction;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.IllegalPluginAccessException;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class PlayerDialogueManager {
	private static final int COLORS_PER_PAGE = 8;
	private static final String CHANCE_TEXT_INPUT = "chance";
	private static final String CHANCE_SLIDER_INPUT = "chance_slider";
	private static final Pattern CHANCE_PERCENT = Pattern.compile("([0-9]{1,3}(?:\\.[0-9]{1,2})?|\\.[0-9]{1,2})[%％]?");
	private static final ClickCallback.Options CALLBACK = ClickCallback.Options.builder()
			.uses(1).lifetime(Duration.ofMinutes(10)).build();

	private final UWUChatFork plugin;
	private final PluginCommand command;
	private final LanguageManager language;
	private final PlayerAccessManager access;
	private final Map<UUID, Session> sessions = new HashMap<>();

	public PlayerDialogueManager(UWUChatFork plugin, PluginCommand command) {
		this.plugin = plugin;
		this.command = command;
		language = plugin.getLanguageManager();
		access = plugin.getPlayerAccessManager();
	}

	public void open(Player player) {
		RuntimeSnapshot snapshot = plugin.getSettingsManager().snapshot();
		UwuSettings settings = snapshot.settings();
		if (!settings.menu().allows(MenuType.DIALOGUE)) {
			player.sendMessage(language.getMessage("menu.disabled"));
			return;
		}
		Session session = new Session(player.getUniqueId(), snapshot.revision());
		PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(session.owner());
		boolean enabled = preferences.isEnabled(settings.defaultPlayerEnabled());
		String ranges = chanceRanges(player);
		List<DialogInput> inputs = List.of();
		List<ActionButton> buttons = new ArrayList<>();
		if (!ranges.isEmpty()) {
			PlayerAccessSnapshot current = access.readCurrent(player, settings, preferences, System.currentTimeMillis());
			int initialChance = regularChance(settings, preferences, current);
			inputs = List.of(
					DialogInput.text(CHANCE_TEXT_INPUT, language.getMessage("menu.dialogue.chance-input"))
							.initial(ChanceSetting.percentText(initialChance)).maxLength(7).build(),
					DialogInput.numberRange(CHANCE_SLIDER_INPUT, language.getMessage("menu.dialogue.chance-slider"), 0F, 100F)
							.initial(initialChance / (float) ChanceSetting.POINTS_PER_PERCENT)
							.step(0.01F).labelFormat("%s: %s%%").build());
			Component tooltip = language.getMessage("menu.dialogue.chance-ranges", Map.of("ranges", ranges))
					.append(Component.newline()).append(language.getMessage("menu.dialogue.chance-method"));
			buttons.add(button(session, language.getMessage("menu.dialogue.save-chance"), tooltip,
					(target, response) -> saveChance(target, response, initialChance)));
		}
		if (player.hasPermission("uwu.toggle")) {
			buttons.add(button(session, enabled ? "menu.dialogue.turn-off" : "menu.dialogue.turn-on", target -> {
				execute(target, "toggle", enabled ? "off" : "on");
				if (settings.storageMode() != StorageMode.MARIADB) {
					open(target);
				}
			}));
		}
		Component colorButton = renderLabel(settings.menu().colors().dialogueDisplay().button(), language.getMessage("menu.colors"));
		buttons.add(button(session, colorButton, null,
				(target, input) -> openColors(target, settings.menu().colors().initialView(), 0)));
		buttons.add(button(session, "menu.dialogue.details", this::openDetails));
		buttons.add(button(session, "menu.help", target -> execute(target, "help")));
		ActionButton close = button(session, "menu.close", target -> {
			// The callback consumes the session and the client closes the dialogue.
		});
		show(player, session, language.getMessage("menu.dialogue.title"), List.of(), inputs, buttons, close);
	}

	private void openDetails(Player player) {
		RuntimeSnapshot snapshot = plugin.getSettingsManager().snapshot();
		UwuSettings settings = snapshot.settings();
		Session session = new Session(player.getUniqueId(), snapshot.revision());
		PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(session.owner());
		long now = System.currentTimeMillis();
		PlayerAccessSnapshot current = access.readCurrent(player, settings, preferences, now);
		boolean enabled = preferences.isEnabled(settings.defaultPlayerEnabled());
		int effectiveChance = enabled && settings.translation().enabled() && !current.bypass()
				? current.chanceBasisPoints() : 0;
		List<DialogBody> body = new ArrayList<>();
		body.add(line(enabled ? "menu.toggle-on" : "menu.toggle-off", Map.of()));
		body.add(line("command.status.effective-chance", chanceText(effectiveChance)));
		body.add(line("menu.regular-chance", chanceText(regularChance(settings, preferences, current))));
		TimedOverride<ChanceSetting> timedChance = preferences.activeChanceOverride(now);
		if (timedChance != null) {
			body.add(line("command.setchance.timed-status", Map.of("chance", ChanceSetting.percentText(timedChance.value().basisPoints()),
					"expires", timedChance.expirationText())));
		}
		body.add(colorLine("command.setcolor.current", settings, activeColor(player, settings, preferences, now)));
		body.add(colorLine("menu.saved-color", settings, savedColor(preferences)));
		TimedOverride<String> timedColor = access.activeColorOverride(settings, preferences, now);
		if (timedColor != null) {
			body.add(line("command.setcolor.timed-status", Map.of("expires", timedColor.expirationText())));
		}
		String ranges = chanceRanges(player);
		body.add(ranges.isEmpty() ? line("menu.dialogue.chance-locked", Map.of())
				: line("menu.dialogue.chance-ranges", Map.of("ranges", ranges)));
		show(player, session, language.getMessage("menu.dialogue.details"), body, List.of(), List.of(),
				button(session, "menu.back", this::open));
	}

	private String chanceRanges(Player player) {
		return access.adjustmentRanges(player).distinct()
				.map(range -> range.minimumPercent() + "-" + range.maximumPercent() + "%")
				.sorted().collect(Collectors.joining(", "));
	}

	private void saveChance(Player player, DialogResponseView response, int initialChance) {
		String text = response == null ? null : response.getText(CHANCE_TEXT_INPUT);
		Float slider = response == null ? null : response.getFloat(CHANCE_SLIDER_INPUT);
		Matcher input = text == null ? null : CHANCE_PERCENT.matcher(text);
		if (input == null || !input.matches()
				|| slider == null || !Float.isFinite(slider) || slider < 0F || slider > 100F) {
			player.sendMessage(language.getMessage("menu.dialogue.invalid-chance"));
			return;
		}
		BigDecimal percent = new BigDecimal(input.group(1));
		if (percent.compareTo(BigDecimal.valueOf(100)) > 0) {
			player.sendMessage(language.getMessage("menu.dialogue.invalid-chance"));
			return;
		}
		int typedChance = percent.movePointRight(2).intValueExact();
		// An edited text value takes priority. An untouched field leaves the choice to the slider.
		int chosen = typedChance != initialChance ? typedChance : Math.round(slider * ChanceSetting.POINTS_PER_PERCENT);
		if (chosen != initialChance) {
			execute(player, "setchance", BigDecimal.valueOf(chosen, 4).stripTrailingZeros().toPlainString());
		}
	}

	private void openColors(Player player, ColorView view, int requestedPage) {
		RuntimeSnapshot snapshot = plugin.getSettingsManager().snapshot();
		UwuSettings settings = snapshot.settings();
		Session session = new Session(player.getUniqueId(), snapshot.revision());
		PlayerPreferences preferences = plugin.getPlayerStateManager().preferences(session.owner());
		String active = activeColor(player, settings, preferences, System.currentTimeMillis());
		String saved = savedColor(preferences);
		boolean all = view == ColorView.ALL;
		List<String> colors = all ? access.allColors(settings) : access.personalColors(player, settings);
		int lastPage = (colors.size() - 1) / COLORS_PER_PAGE;
		int page = Math.clamp(requestedPage, 0, lastPage);
		int first = page * COLORS_PER_PAGE;
		List<DialogBody> body = new ArrayList<>();
		body.add(colorLine("command.setcolor.current", settings, active));
		body.add(colorLine("menu.saved-color", settings, saved));
		List<ActionButton> buttons = new ArrayList<>();
		for (String preset : colors.subList(first, Math.min(first + COLORS_PER_PAGE, colors.size()))) {
			if (!access.canChooseColor(player, preset)) {
				body.add(colorLine("menu.dialogue.color-locked", settings, preset));
				continue;
			}
			Component title = language.getMessage("menu.color-option", Map.of("color", preset));
			if (settings.colorFor(preset) instanceof TranslationColor.Solid solid && solid.color() != null) {
				title = title.colorIfAbsent(solid.color());
			}
			title = renderLabel(settings.menu().colors().dialogueDisplay().labelFor(preset), title);
			Component tooltip = language.getMessage(preset.equals(active) ? "menu.color-active"
					: preset.equals(saved) ? "menu.color-saved" : "menu.color-select");
			buttons.add(button(session, title, tooltip, (target, input) -> {
				execute(target, "setcolor", preset);
				if (settings.storageMode() != StorageMode.MARIADB) {
					openColors(target, view, page);
				}
			}));
		}
		if (page > 0) {
			buttons.add(button(session, "menu.previous", target -> openColors(target, view, page - 1)));
		}
		if (page < lastPage) {
			buttons.add(button(session, "menu.next", target -> openColors(target, view, page + 1)));
		}
		buttons.add(button(session, all ? "menu.colors-show-available" : "menu.colors-show-all",
				target -> openColors(target, all ? ColorView.AVAILABLE : ColorView.ALL, 0)));
		String viewName = language.plain(all ? "menu.colors-view-all" : "menu.colors-view-available");
		Component title = language.getMessage("menu.dialogue.colors-title",
				Map.of("view", viewName, "page", Integer.toString(page + 1), "pages", Integer.toString(lastPage + 1)));
		show(player, session, title, body, List.of(), buttons, button(session, "menu.back", this::open));
	}

	private void show(Player player, Session session, Component title, List<DialogBody> body,
			List<DialogInput> inputs, List<ActionButton> buttons, ActionButton exit) {
		Dialog dialog = Dialog.create(builder -> builder.empty()
				.base(DialogBase.builder(title).afterAction(DialogAfterAction.CLOSE).body(body).inputs(inputs)
						.canCloseWithEscape(true).build())
				.type(buttons.isEmpty() ? DialogType.notice(exit) : DialogType.multiAction(buttons, exit, 2)));
		if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof PlayerMenuHolder) {
			player.closeInventory();
		}
		sessions.put(session.owner(), session);
		player.showDialog(dialog);
	}

	private ActionButton button(Session session, String key, Consumer<Player> action) {
		return button(session, language.getMessage(key), null, (player, input) -> action.accept(player));
	}

	private ActionButton button(Session session, Component title, Component tooltip, BiConsumer<Player, DialogResponseView> action) {
		ActionButton.Builder button = ActionButton.builder(title).width(145);
		if (tooltip != null) {
			button.tooltip(tooltip);
		}
		return button.action(DialogAction.customClick((response, audience) -> {
			if (!(audience instanceof Player player) || !session.owner().equals(player.getUniqueId()) || !plugin.isEnabled()) {
				return;
			}
			Runnable update = () -> {
				if (!plugin.isEnabled() || !player.isOnline()) {
					return;
				}
				RuntimeSnapshot current = plugin.getSettingsManager().snapshot();
				if (sessions.get(session.owner()) != session || current.revision() != session.revision()
						|| !current.settings().menu().allows(MenuType.DIALOGUE)) {
					player.sendMessage(language.getMessage("menu.dialogue.expired"));
					return;
				}
				// One action consumes the whole page, including its sibling buttons.
				sessions.remove(session.owner());
				action.accept(player, response);
			};
			if (plugin.getServer().isPrimaryThread()) {
				update.run();
			} else {
				try {
					plugin.getServer().getScheduler().runTask(plugin, update);
				} catch (IllegalPluginAccessException ignored) {
					// The plugin may have been disabled before the callback reached the server thread.
				}
			}
		}, CALLBACK)).build();
	}

	public void invalidate(UUID playerId) {
		sessions.remove(playerId);
	}

	public void invalidateAll() {
		sessions.clear();
	}

	private DialogBody line(String key, Map<String, String> placeholders) {
		return DialogBody.plainMessage(language.getMessage(key, placeholders));
	}

	private DialogBody colorLine(String key, UwuSettings settings, String preset) {
		DialogueLabel label = settings.menu().colors().dialogueDisplay().labelFor(preset);
		return DialogBody.plainMessage(language.getMessage(key, "color", renderLabel(label, Component.text(preset))));
	}

	private static Component renderLabel(DialogueLabel label, Component fallback) {
		Component text = label.text().isBlank() ? fallback : Component.text(label.text()).style(fallback.style());
		return label.color() == null ? text : withColor(text, label.color());
	}

	private static Component withColor(Component text, TextColor color) {
		return text.color(color).children(text.children().stream().map(child -> withColor(child, color)).toList());
	}

	private void execute(Player player, String... args) {
		command.execute(player, "uwuchat", args);
	}

	private String activeColor(Player player, UwuSettings settings, PlayerPreferences preferences, long now) {
		String active = access.activeColor(player, settings, preferences, now);
		return active == null ? ColorUtil.DEFAULT_PRESET : active;
	}

	private static String savedColor(PlayerPreferences preferences) {
		return preferences.color() == null ? ColorUtil.DEFAULT_PRESET : preferences.color().preset();
	}

	private static int regularChance(UwuSettings settings, PlayerPreferences preferences, PlayerAccessSnapshot current) {
		return preferences.chance() == null ? settings.chance(current.tier()) * ChanceSetting.POINTS_PER_PERCENT
				: preferences.chance().basisPoints();
	}

	private static Map<String, String> chanceText(int basisPoints) {
		return Map.of("chance", ChanceSetting.percentText(basisPoints));
	}

	private record Session(UUID owner, long revision) {
	}
}
