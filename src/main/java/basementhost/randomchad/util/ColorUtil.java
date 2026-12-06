package basementhost.randomchad.util;

import basementhost.randomchad.model.TranslationColor.Gradient;
import basementhost.randomchad.model.TranslationColor.Paint;
import basementhost.randomchad.model.TranslationColor.Rainbow;
import basementhost.randomchad.model.TranslationColor.Solid;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class ColorUtil {
	public static final String DEFAULT_PRESET = "default";
	public static final String RAINBOW_PRESET = "rainbow";
	private static final Pattern PRESET_ID = Pattern.compile("[a-z][a-z0-9_-]{0,31}");
	private static final int[] LEGACY_COLORS = {
			0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
			0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
	};

	private ColorUtil() {
	}

	public static boolean isPresetId(String id) {
		return !DEFAULT_PRESET.equals(id) && PRESET_ID.matcher(id).matches();
	}

	public static TextColor parseTextColor(String configured, String path) {
		TextColor color = parseSolid(normalize(configured));
		if (color == null) {
			throw invalid(path, "a named color, &0-&f, or #RRGGBB");
		}
		return color;
	}

	public static Paint parse(Object configured, String path) {
		if (configured instanceof List<?> stops) {
			if (stops.size() < Gradient.MIN_STOPS || stops.size() > Gradient.MAX_STOPS) {
				throw invalid(path, "a gradient with two to eight color stops");
			}
			List<TextColor> colors = new ArrayList<>();
			for (int index = 0; index < stops.size(); index++) {
				Object stop = stops.get(index);
				TextColor color = stop instanceof String name ? parseSolid(normalize(name)) : null;
				if (color == null) {
					throw invalid(path + "[" + index + "]", "a named color, &0-&f, or #RRGGBB");
				}
				colors.add(color);
			}
			return new Gradient(colors);
		}
		if (!(configured instanceof String text)) {
			throw invalid(path, "a color string or a list of gradient stops");
		}
		String value = normalize(text);
		if (value.equals("inherit")) {
			return new Solid(null);
		}
		if (value.equals(RAINBOW_PRESET)) {
			return Rainbow.INSTANCE;
		}
		TextColor color = parseSolid(value);
		if (color == null) {
			throw invalid(path, "inherit, rainbow, a named color, &0-&f, #RRGGBB, or a list of gradient stops");
		}
		return new Solid(color);
	}

	private static String normalize(String configured) {
		return configured.trim().toLowerCase(Locale.ROOT);
	}

	private static TextColor parseSolid(String value) {
		if (value.length() == 2 && value.charAt(0) == '&') {
			int index = "0123456789abcdef".indexOf(value.charAt(1));
			if (index >= 0) {
				return TextColor.color(LEGACY_COLORS[index]);
			}
		}
		return value.matches("#[0-9a-f]{6}")
				? TextColor.fromHexString(value) : NamedTextColor.NAMES.value(value);
	}

	private static IllegalArgumentException invalid(String path, String expected) {
		return new IllegalArgumentException("colors.yml: " + path + " must be " + expected);
	}
}
