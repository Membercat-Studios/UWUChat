package basementhost.randomchad.util;

import basementhost.randomchad.model.TranslationResult;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.service.UwuTransformer;
import basementhost.randomchad.service.UwuTransformer.TextPlan;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.TextColor;

import java.util.ArrayList;
import java.util.List;
import java.util.random.RandomGenerator;

public final class ChatComponentUtil {
	private ChatComponentUtil() {
	}

	public static TranslationResult transform(
			Component original, UwuSettings settings, UwuTransformer transformer, RandomGenerator random
	) {
		StringBuilder text = new StringBuilder();
		collectText(original, text);
		if (text.toString().replace('\0', ' ').isBlank()) {
			return new TranslationResult(original, false);
		}
		TextPlan plan = transformer.plan(text.toString(), settings.translation());
		Component result = rebuild(original, plan, new Cursor(), settings.color());
		if (settings.translation().suffixEnabled() && !settings.suffixes().isEmpty()) {
			String suffix = settings.suffixes().get(random.nextInt(settings.suffixes().size()));
			if (!suffix.isEmpty()) {
				TextColor color = settings.color() == null ? original.color() : settings.color();
				// A separate sibling prevents the suffix from inheriting a click or hover action.
				result = Component.empty().append(result).append(Component.text(" " + suffix, color));
			}
		}
		return new TranslationResult(result, !result.equals(original));
	}

	private static void collectText(Component component, StringBuilder text) {
		if (component instanceof TextComponent literal) {
			text.append(literal.content());
		} else {
			// Opaque content is left intact and separates the text runs on either side.
			text.append('\0');
		}
		for (Component child : component.children()) {
			collectText(child, text);
		}
	}

	private static Component rebuild(Component original, TextPlan plan, Cursor cursor, TextColor color) {
		Component result = original;
		if (original instanceof TextComponent literal) {
			int start = cursor.offset;
			cursor.offset += literal.content().length();
			String content = plan.renderRange(start, cursor.offset);
			if (!content.equals(literal.content())) {
				result = literal.content(content);
			}
			if (color != null) {
				result = result.color(color);
			}
		} else {
			cursor.offset++;
		}
		List<Component> children = original.children();
		if (!children.isEmpty()) {
			List<Component> updated = new ArrayList<>(children.size());
			boolean changed = false;
			for (Component child : children) {
				Component replacement = rebuild(child, plan, cursor, color);
				updated.add(replacement);
				changed |= replacement != child;
			}
			if (changed) {
				result = result.children(updated);
			}
		}
		return result;
	}

	private static final class Cursor {
		private int offset;
	}
}
