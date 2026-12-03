package basementhost.randomchad.util;

import basementhost.randomchad.model.TranslationColor;
import basementhost.randomchad.model.TranslationColor.Paint;
import basementhost.randomchad.model.TranslationColor.Rainbow;
import basementhost.randomchad.model.TranslationColor.Solid;
import basementhost.randomchad.model.TranslationResult;
import basementhost.randomchad.model.UwuSettings;
import basementhost.randomchad.service.UwuTransformer;
import basementhost.randomchad.service.UwuTransformer.TextPlan;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.random.RandomGenerator;

public final class ChatComponentUtil {
	private ChatComponentUtil() {
	}

	public static TranslationResult transform(
			Component original, UwuSettings settings, TranslationColor translationColor, UwuTransformer transformer,
			RandomGenerator random
	) {
		StringBuilder text = new StringBuilder();
		collectText(original, text);
		String messageText = text.toString();
		if (messageText.replace('\0', ' ').isBlank()) {
			return new TranslationResult(original, false);
		}
		TextPlan plan = transformer.plan(messageText, settings.translation());
		String suffix = "";
		if (settings.translation().suffixEnabled() && !settings.suffixes().isEmpty()) {
			suffix = settings.suffixes().get(random.nextInt(settings.suffixes().size()));
		}
		if (suffix.isEmpty() && plan.insertions().isEmpty() && messageText.equals(plan.letters())) {
			return new TranslationResult(original, false);
		}
		Paint paint = translationColor.pick(random);
		TextColor solidColor = paint instanceof Solid solid ? solid.color() : null;
		RainbowText rainbow = paint == Rainbow.INSTANCE ? new RainbowText() : null;
		Component result = rebuild(original, plan, new Cursor(), solidColor, rainbow);
		if (!suffix.isEmpty()) {
			// A separate sibling prevents the suffix from inheriting a click or hover action.
			TextColor suffixColor = solidColor == null ? original.color() : solidColor;
			Component coloredSuffix = rainbow == null
					? Component.text(" " + suffix, suffixColor)
					: Component.empty().children(rainbow.parts(" " + suffix));
			result = Component.empty().append(result).append(coloredSuffix);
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

	private static Component rebuild(Component original, TextPlan plan, Cursor cursor, TextColor color, RainbowText rainbow) {
		Component result = original;
		List<Component> prefix = List.of();
		if (original instanceof TextComponent literal) {
			int start = cursor.offset;
			cursor.offset += literal.content().length();
			String content = plan.renderRange(start, cursor.offset);
			if (rainbow != null && !content.isEmpty()) {
				prefix = rainbow.parts(content);
				result = literal.content("");
			} else if (!content.equals(literal.content())) {
				result = literal.content(content);
			}
			if (color != null) {
				result = result.color(color);
			}
		} else {
			cursor.offset++;
		}
		List<Component> children = original.children();
		if (children.isEmpty()) {
			return prefix.isEmpty() ? result : result.children(prefix);
		}
		List<Component> updated = new ArrayList<>(prefix.size() + children.size());
		updated.addAll(prefix);
		boolean changed = !prefix.isEmpty();
		for (Component child : children) {
			Component replacement = rebuild(child, plan, cursor, color, rainbow);
			updated.add(replacement);
			changed |= replacement != child;
		}
		return changed ? result.children(updated) : result;
	}

	private static final class Cursor {
		private int offset;
	}

	private static final class RainbowText {
		private static final List<TextColor> COLORS = List.of(NamedTextColor.RED, NamedTextColor.GOLD,
				NamedTextColor.YELLOW, NamedTextColor.GREEN, NamedTextColor.AQUA, NamedTextColor.BLUE,
				NamedTextColor.LIGHT_PURPLE);

		private final BreakIterator characters = BreakIterator.getCharacterInstance(Locale.ROOT);
		private int nextColor;

		private List<Component> parts(String text) {
			characters.setText(text);
			List<Component> parts = new ArrayList<>();
			int start = characters.first();
			for (int end = characters.next(); end != BreakIterator.DONE; end = characters.next()) {
				String character = text.substring(start, end);
				int codePoint = character.codePointAt(0);
				if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
					parts.add(Component.text(character));
				} else {
					parts.add(Component.text(character, COLORS.get(nextColor)));
					nextColor = (nextColor + 1) % COLORS.size();
				}
				start = end;
			}
			return parts;
		}
	}
}
