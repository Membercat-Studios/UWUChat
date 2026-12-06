package basementhost.randomchad.manager;

import basementhost.randomchad.lang.LanguageManager;
import basementhost.randomchad.model.ChanceSetting;
import basementhost.randomchad.model.PlayerMenuSettings;
import basementhost.randomchad.model.PlayerMenuSettings.Button;
import basementhost.randomchad.model.PlayerMenuSettings.ColorView;
import basementhost.randomchad.model.PlayerMenuSettings.Colors;
import basementhost.randomchad.model.PlayerMenuSettings.Item;
import basementhost.randomchad.model.PlayerMenuSettings.Main;
import basementhost.randomchad.model.PlayerMenuSettings.MenuType;
import basementhost.randomchad.model.PlayerMenuSettings.Navigation;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class GuiSettingsLoader {
	private GuiSettingsLoader() {
	}

	static PlayerMenuSettings load(Path directory, String bundledGui, ConfigurationSection config,
			LanguageManager languages, ColorSettingsLoader.Settings colorSettings) throws IOException, InvalidConfigurationException {
		Path guiFile = directory.resolve("gui.yml");
		boolean createGui = Files.notExists(guiFile);
		YamlConfiguration defaults = parse(bundledGui, "Bundled gui.yml");
		YamlConfiguration gui = parse(createGui ? bundledGui : Files.readString(guiFile), "gui.yml");
		boolean migrated = createGui && migrateLegacyMenu(config, gui);
		PlayerMenuSettings settings = read(gui, defaults, languages, colorSettings);
		if (createGui) {
			Files.writeString(guiFile, migrated ? gui.saveToString() : bundledGui, StandardOpenOption.CREATE_NEW);
		}
		return settings;
	}

	private static boolean migrateLegacyMenu(ConfigurationSection config, YamlConfiguration initial) {
		if (!config.contains("menu")) {
			return false;
		}
		ConfigurationSection legacy = config.getConfigurationSection("menu");
		if (legacy == null) {
			throw new IllegalArgumentException("config.yml: menu must be a configuration section to migrate it to gui.yml.");
		}
		copy(legacy, "enabled", initial, "enabled");
		copy(legacy, "rows", initial, "main.rows");
		copy(legacy, "chance-step", initial, "chance.increase-percent");
		copy(legacy, "chance-step", initial, "chance.decrease-percent");
		ConfigurationSection buttons = legacy.getConfigurationSection("buttons");
		if (buttons != null) {
			for (String key : buttons.getKeys(true)) {
				if (!buttons.isConfigurationSection(key)) {
					copy(buttons, key, initial, "main.buttons." + key);
				}
			}
		} else {
			copy(legacy, "buttons", initial, "main.buttons");
		}
		return true;
	}

	private static void copy(ConfigurationSection source, String key, YamlConfiguration target, String path) {
		if (source.contains(key)) {
			target.set(path, source.get(key));
		}
	}

	private static YamlConfiguration parse(String text, String name) throws InvalidConfigurationException {
		YamlConfiguration yaml = new YamlConfiguration();
		try {
			yaml.loadFromString(text);
		} catch (InvalidConfigurationException exception) {
			throw new InvalidConfigurationException(name + ": " + exception.getMessage(), exception);
		}
		return yaml;
	}

	private static PlayerMenuSettings read(YamlConfiguration yaml, YamlConfiguration defaults, LanguageManager languages,
			ColorSettingsLoader.Settings colorSettings) {
		Values values = new Values(yaml, defaults);
		for (String path : List.of("chest", "dialogue", "chance", "main", "colors")) {
			values.requireSection(path);
		}
		int mainRows = values.integer("main.rows", 1, 6);
		int colorRows = values.integer("colors.rows", 2, 6);
		Main main = new Main(mainRows, values.title("main.title", languages, Map.of()),
				values.buttons("main.buttons", Button.class, "slot", mainRows * 9, 0));
		Colors colors = new Colors(colorRows,
				values.title("colors.title", languages, Map.of("view", "Colors", "page", "1", "pages", "1")),
				values.initialColorView(), colorSettings.fallbackIcon(), values.bool("colors.highlight-active"),
				values.buttons("colors.buttons", Navigation.class, "column", 9, (colorRows - 1) * 9), colorSettings.icons(),
				colorSettings.dialogueDisplay());
		MenuType defaultMenu = MenuType.parse(values.string("default-menu").trim());
		if (defaultMenu == null) {
			throw invalid("default-menu", "chest or dialogue");
		}
		return new PlayerMenuSettings(values.bool("enabled"), defaultMenu, values.bool("chest.enabled"),
				values.bool("dialogue.enabled"), values.step("chance.increase-percent"),
				values.step("chance.decrease-percent"), main, colors);
	}

	private static IllegalArgumentException invalid(String path, String expected) {
		return new IllegalArgumentException("gui.yml: " + path + " must be " + expected);
	}

	private record Values(YamlConfiguration yaml, YamlConfiguration defaults) {
		private Object value(String path) {
			return yaml.contains(path) ? yaml.get(path) : defaults.get(path);
		}

		private void requireSection(String path) {
			if (!(value(path) instanceof ConfigurationSection)) {
				throw invalid(path, "a configuration section");
			}
		}

		private boolean bool(String path) {
			if (!(value(path) instanceof Boolean result)) {
				throw invalid(path, "true or false");
			}
			return result;
		}

		private int integer(String path, int min, int max) {
			Object raw = value(path);
			if ((raw instanceof Integer || raw instanceof Long) && ((Number) raw).longValue() >= min
					&& ((Number) raw).longValue() <= max) {
				return ((Number) raw).intValue();
			}
			throw invalid(path, "a whole number from " + min + " to " + max);
		}

		private int step(String path) {
			Object raw = value(path);
			if (raw instanceof Number number) {
				try {
					int basisPoints = new BigDecimal(number.toString()).movePointRight(2).intValueExact();
					if (basisPoints >= 1 && basisPoints <= ChanceSetting.FULL_CHANCE) {
						return basisPoints;
					}
				} catch (ArithmeticException | NumberFormatException ignored) {
					// Fractional basis points and non-finite numbers are invalid.
				}
			}
			throw invalid(path, "a number from 0.01 to 100 with up to two decimal places");
		}

		private String string(String path) {
			if (!(value(path) instanceof String result)) {
				throw invalid(path, "a string");
			}
			return result;
		}

		private String title(String path, LanguageManager languages, Map<String, String> placeholders) {
			String title = string(path);
			try {
				languages.renderTemplate(title, placeholders);
			} catch (RuntimeException exception) {
				throw new IllegalArgumentException("gui.yml: invalid MiniMessage at " + path, exception);
			}
			return title;
		}

		private Material icon(String path) {
			return ColorSettingsLoader.readIcon("gui.yml", path, string(path));
		}

		private ColorView initialColorView() {
			String path = "colors.initial-view";
			return switch (string(path).trim().toLowerCase(Locale.ROOT)) {
				case "available" -> ColorView.AVAILABLE;
				case "all" -> ColorView.ALL;
				default -> throw invalid(path, "available or all");
			};
		}

		private <T extends Enum<T>> Map<T, Item> buttons(String path, Class<T> type, String position, int size, int offset) {
			requireSection(path);
			Map<T, Item> buttons = new EnumMap<>(type);
			Set<Integer> used = new HashSet<>();
			for (T button : type.getEnumConstants()) {
				String buttonPath = path + "." + button.name().toLowerCase(Locale.ROOT).replace('_', '-');
				requireSection(buttonPath);
				String positionPath = buttonPath + "." + position;
				int slot = offset + integer(positionPath, 0, size - 1);
				if (button.equals(Navigation.FILTER) && !yaml.contains(positionPath)) {
					// An existing layout may already use the new button's default column.
					while (used.contains(slot)) {
						slot = offset + (slot - offset + 1) % size;
					}
				}
				if (!used.add(slot)) {
					throw invalid(positionPath, "a " + position + " not used by another button");
				}
				buttons.put(button, new Item(slot, icon(buttonPath + ".icon")));
			}
			return buttons;
		}
	}
}
