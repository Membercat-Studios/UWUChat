package basementhost.randomchad.util;

import basementhost.randomchad.model.TranslationColor.Paint;
import basementhost.randomchad.model.TranslationColor.Rainbow;
import basementhost.randomchad.model.TranslationColor.Solid;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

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

	public static Paint parse(String configured, String path) {
		String value = configured.trim().toLowerCase(Locale.ROOT);
		if (value.equals("inherit")) {
			return new Solid(null);
		}
		if (value.equals(RAINBOW_PRESET)) {
			return Rainbow.INSTANCE;
		}
		if (value.length() == 2 && value.charAt(0) == '&') {
			int index = "0123456789abcdef".indexOf(value.charAt(1));
			if (index >= 0) {
				return new Solid(TextColor.color(LEGACY_COLORS[index]));
			}
		}
		TextColor color = value.matches("#[0-9a-f]{6}")
				? TextColor.fromHexString(value) : NamedTextColor.NAMES.value(value);
		if (color == null) {
			throw new IllegalArgumentException("config.yml: " + path
					+ " must be inherit, rainbow, a named color, &0-&f, or #RRGGBB");
		}
		return new Solid(color);
	}
}
