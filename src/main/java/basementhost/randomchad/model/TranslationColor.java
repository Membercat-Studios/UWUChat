package basementhost.randomchad.model;

import net.kyori.adventure.text.format.TextColor;

import java.util.List;
import java.util.random.RandomGenerator;

public sealed interface TranslationColor permits TranslationColor.Paint, TranslationColor.Group {
	Paint pick(RandomGenerator random);

	sealed interface Paint extends TranslationColor permits Solid, Rainbow {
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
