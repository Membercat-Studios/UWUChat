package basementhost.randomchad.model;

import net.kyori.adventure.text.format.TextColor;

import java.util.List;
import java.util.random.RandomGenerator;

public sealed interface TranslationColor permits TranslationColor.Paint, TranslationColor.Group {
	Paint pick(RandomGenerator random);

	sealed interface Paint extends TranslationColor permits Solid, Rainbow, Gradient {
		@Override
		default Paint pick(RandomGenerator random) {
			return this;
		}
	}

	record Solid(TextColor color) implements Paint {
	}

	enum Rainbow implements Paint {
		INSTANCE
	}

	record Gradient(List<TextColor> stops) implements Paint {
		public static final int MIN_STOPS = 2;
		public static final int MAX_STOPS = 8;

		public Gradient {
			stops = List.copyOf(stops);
			if (stops.size() < MIN_STOPS || stops.size() > MAX_STOPS) {
				throw new IllegalArgumentException("A gradient requires two to eight color stops.");
			}
		}

		public TextColor colorAt(int index, int length) {
			double position = (double) index * (stops.size() - 1) / Math.max(1, length - 1);
			int segment = Math.min((int) position, stops.size() - 2);
			return TextColor.lerp((float) (position - segment), stops.get(segment), stops.get(segment + 1));
		}
	}

	record WeightedPaint(Paint paint, int weight) {
	}

	final class Group implements TranslationColor {
		private final List<WeightedPaint> entries;
		private final long totalWeight;

		public Group(List<WeightedPaint> entries) {
			this.entries = List.copyOf(entries);
			totalWeight = this.entries.stream().mapToLong(WeightedPaint::weight).sum();
		}

		@Override
		public Paint pick(RandomGenerator random) {
			long roll = random.nextLong(totalWeight);
			for (WeightedPaint entry : entries) {
				roll -= entry.weight();
				if (roll < 0) {
					return entry.paint();
				}
			}
			throw new IllegalStateException("Color group weights did not cover the draw");
		}
	}
}
