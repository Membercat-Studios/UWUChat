package basementhost.randomchad.model;

import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Material;

import java.util.Locale;
import java.util.Map;

public record PlayerMenuSettings(boolean enabled, MenuType defaultMenu, boolean chestEnabled, boolean dialogueEnabled,
		int increaseBasisPoints, int decreaseBasisPoints, Main main, Colors colors) {
	public boolean allows(MenuType type) {
		return enabled && switch (type) {
			case CHEST -> chestEnabled;
			case DIALOGUE -> dialogueEnabled;
		};
	}

	public MenuType availableDefault() {
		if (allows(defaultMenu)) {
			return defaultMenu;
		}
		MenuType other = defaultMenu == MenuType.CHEST ? MenuType.DIALOGUE : MenuType.CHEST;
		return allows(other) ? other : null;
	}

	public enum MenuType {
		CHEST, DIALOGUE;

		public String id() {
			return name().toLowerCase(Locale.ROOT);
		}

		public static MenuType parse(String value) {
			return switch (value.toLowerCase(Locale.ROOT)) {
				case "chest" -> CHEST;
				case "dialogue" -> DIALOGUE;
				default -> null;
			};
		}
	}

	public enum Button {
		TOGGLE, LOWER_CHANCE, CHANCE, RAISE_CHANCE, COLORS, HELP, CLOSE
	}

	public enum Navigation {
		PREVIOUS, BACK, NEXT, FILTER
	}

	public enum ColorView {
		AVAILABLE, ALL
	}

	public record Main(int rows, String title, Map<Button, Item> buttons) {
		public Main {
			buttons = Map.copyOf(buttons);
		}
	}

	public record Colors(
			int rows, String title, ColorView initialView, Material fallbackIcon, boolean highlightActive,
			Map<Navigation, Item> buttons, Map<String, Material> presetIcons, DialogueDisplay dialogueDisplay
	) {
		public Colors {
			buttons = Map.copyOf(buttons);
			presetIcons = Map.copyOf(presetIcons);
		}

		public int entriesPerPage() {
			return (rows - 1) * 9;
		}

		public Material iconFor(String preset) {
			return presetIcons.getOrDefault(preset, fallbackIcon);
		}
	}

	public record DialogueDisplay(DialogueLabel button, Map<String, DialogueLabel> presets) {
		public DialogueDisplay {
			presets = Map.copyOf(presets);
		}

		public DialogueLabel labelFor(String preset) {
			return presets.getOrDefault(preset, DialogueLabel.DEFAULT);
		}
	}

	public record DialogueLabel(String text, TextColor color) {
		public static final DialogueLabel DEFAULT = new DialogueLabel("", null);
	}

	public record Item(int slot, Material icon) {
	}
}
