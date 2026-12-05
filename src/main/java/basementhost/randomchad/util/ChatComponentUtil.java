package basementhost.randomchad.util;

import basementhost.randomchad.model.TranslationColor;
import basementhost.randomchad.model.TranslationColor.Gradient;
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
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.function.IntFunction;
import java.util.random.RandomGenerator;

public final class ChatComponentUtil {
	private static final List<TextColor> RAINBOW_COLORS = List.of(NamedTextColor.RED, NamedTextColor.GOLD,
			NamedTextColor.YELLOW, NamedTextColor.GREEN, NamedTextColor.AQUA, NamedTextColor.BLUE,
			NamedTextColor.LIGHT_PURPLE);

	private ChatComponentUtil() {
	}

	public static TranslationResult transform(
			Component original, UwuSettings settings, TranslationColor translationColor, UwuTransformer transformer,
			RandomGenerator random
	) {
		StringBuilder text = new StringBuilder();
		BitSet interactiveText = new BitSet();
		collectText(original, text, interactiveText, false);
		String messageText = text.toString();
		if (messageText.replace('\0', ' ').isBlank()) {
			return new TranslationResult(original, false);
		}
		TextPlan plan = transformer.plan(messageText, interactiveText, settings, random);
		if (!plan.changed()) {
			return new TranslationResult(original, false);
		}
		if (plan.suffixOffset() >= 0 && interactiveText.get(plan.suffixOffset())) {
			plan = plan.withDetachedSuffix();
		}
		String suffix = plan.appendedSuffix();
		Paint paint = translationColor.pick(random);
		TextColor solidColor = paint instanceof Solid solid ? solid.color() : null;
		CharacterPaint characters = characterPaint(paint, original, plan, suffix);
		Component result = rebuild(original, plan, new Cursor(), solidColor, characters);
		if (!suffix.isEmpty()) {
			// A separate sibling prevents the suffix from inheriting a click or hover action.
			TextColor suffixColor = solidColor == null ? original.color() : solidColor;
			Component coloredSuffix = characters == null
					? Component.text(suffix, suffixColor)
					: Component.empty().children(characters.parts(suffix));
			result = Component.empty().append(result).append(coloredSuffix);
		}
		return new TranslationResult(result, !result.equals(original));
	}

	private static void collectText(Component component, StringBuilder text, BitSet interactiveText, boolean inherited) {
		boolean interactive = inherited || component.clickEvent() != null || component.hoverEvent() != null;
		int start = text.length();
		if (component instanceof TextComponent literal) {
			text.append(literal.content());
		} else {
			// Opaque content is left intact and separates the text runs on either side.
			text.append('\0');
		}
		if (interactive) {
			interactiveText.set(start, text.length());
		}
		for (Component child : component.children()) {
			collectText(child, text, interactiveText, interactive);
		}
	}

	private static CharacterPaint characterPaint(Paint paint, Component original, TextPlan plan, String suffix) {
		if (paint == Rainbow.INSTANCE) {
			return new CharacterPaint(index -> RAINBOW_COLORS.get(index % RAINBOW_COLORS.size()));
		}
		if (paint instanceof Gradient gradient) {
			BreakIterator characters = BreakIterator.getCharacterInstance(Locale.ROOT);
			int length = countVisible(original, plan, new Cursor(), characters) + countVisible(suffix, characters);
			return new CharacterPaint(index -> gradient.colorAt(index, length));
		}
		return null;
	}

	private static int countVisible(Component original, TextPlan plan, Cursor cursor, BreakIterator characters) {
		int count = 0;
		if (original instanceof TextComponent text) {
			int start = cursor.offset;
			cursor.offset += text.content().length();
			count = countVisible(plan.renderRange(text.content(), start), characters);
		} else {
			cursor.offset++;
		}
		for (Component child : original.children()) {
			count += countVisible(child, plan, cursor, characters);
		}
		return count;
	}

	private static int countVisible(String text, BreakIterator characters) {
		characters.setText(text);
		int count = 0;
		int start = characters.first();
		for (int end = characters.next(); end != BreakIterator.DONE; end = characters.next()) {
			if (isVisible(text.codePointAt(start))) {
				count++;
			}
			start = end;
		}
		return count;
	}

	private static boolean isVisible(int codePoint) {
		return !Character.isWhitespace(codePoint) && !Character.isSpaceChar(codePoint);
	}

	private static Component rebuild(Component original, TextPlan plan, Cursor cursor, TextColor color, CharacterPaint characters) {
		Component result = original;
		List<Component> prefix = List.of();
		if (original instanceof TextComponent literal) {
			int start = cursor.offset;
			cursor.offset += literal.content().length();
			String content = plan.renderRange(literal.content(), start);
			if (characters != null && !content.isEmpty()) {
				prefix = characters.parts(content);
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
			Component replacement = rebuild(child, plan, cursor, color, characters);
			updated.add(replacement);
			changed |= replacement != child;
		}
		return changed ? result.children(updated) : result;
	}

	private static final class Cursor {
		private int offset;
	}

	private static final class CharacterPaint {
		private final BreakIterator characters = BreakIterator.getCharacterInstance(Locale.ROOT);
		private final IntFunction<TextColor> color;
		private int nextColor;

		private CharacterPaint(IntFunction<TextColor> color) {
			this.color = color;
		}

		private List<Component> parts(String text) {
			characters.setText(text);
			List<Component> parts = new ArrayList<>();
			int start = characters.first();
			for (int end = characters.next(); end != BreakIterator.DONE; end = characters.next()) {
				String character = text.substring(start, end);
				parts.add(isVisible(character.codePointAt(0))
						? Component.text(character, color.apply(nextColor++)) : Component.text(character));
				start = end;
			}
			return parts;
		}
	}
}
