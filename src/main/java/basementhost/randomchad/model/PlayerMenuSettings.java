package basementhost.randomchad.model;

import org.bukkit.Material;

import java.util.Map;

public record PlayerMenuSettings(boolean enabled, int increaseBasisPoints, int decreaseBasisPoints, Main main, Colors colors) {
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
			Map<Navigation, Item> buttons, Map<String, Material> presetIcons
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

	public record Item(int slot, Material icon) {
	}
}
