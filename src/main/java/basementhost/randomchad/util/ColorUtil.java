package basementhost.randomchad.util;

import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.util.Locale;

public final class ColorUtil {
	private static final int[] LEGACY_COLORS = {
			0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
			0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF
	};

	private ColorUtil() {
	}

	public static TextColor parse(String configured) {
		String value = configured.trim().toLowerCase(Locale.ROOT);
		if (value.equals("inherit")) {
			return null;
		}
		if (value.length() == 2 && value.charAt(0) == '&') {
			int index = "0123456789abcdef".indexOf(value.charAt(1));
			if (index >= 0) {
				return TextColor.color(LEGACY_COLORS[index]);
			}
		}
		TextColor color = value.matches("#[0-9a-f]{6}")
				? TextColor.fromHexString(value) : NamedTextColor.NAMES.value(value);
		if (color == null) {
			throw new IllegalArgumentException("translation-color must be inherit, a named color, &0-&f, or #RRGGBB");
		}
		return color;
	}
}
