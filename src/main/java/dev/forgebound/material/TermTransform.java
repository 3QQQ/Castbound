package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import java.util.List;

public sealed interface TermTransform permits TermTransform.Linear, TermTransform.Power, TermTransform.Piecewise {
    Codec<TermTransform> CODEC = Codec.STRING.partialDispatch("type",
            transform -> DataResult.success(transform.type()), type -> switch (type) {
                case "linear" -> DataResult.success(MapCodec.unit(Linear.INSTANCE));
                case "power" -> DataResult.success(Power.CODEC);
                case "piecewise" -> DataResult.success(Piecewise.CODEC);
                default -> DataResult.error(() -> "Unknown term transform " + type);
            });

    String type();

    Mapping map(double ratio);

    record Mapping(double value, String description) {}

    enum Linear implements TermTransform {
        INSTANCE;

        @Override
        public String type() {
            return "linear";
        }

        @Override
        public Mapping map(double ratio) {
            return new Mapping(ratio, type());
        }
    }

    record Power(double exponent) implements TermTransform {
        private static final MapCodec<Power> CODEC = Codec.DOUBLE.fieldOf("exponent")
                .xmap(Power::new, Power::exponent);

        public Power {
            if (!(exponent > 0 && exponent <= 8)) {
                throw new IllegalArgumentException("Power exponent must be greater than 0 and at most 8");
            }
        }

        @Override
        public String type() {
            return "power";
        }

        @Override
        public Mapping map(double ratio) {
            double magnitude = StrictMath.pow(Math.abs(ratio), exponent);
            return new Mapping(Math.copySign(magnitude, ratio), "power " + exponent);
        }
    }

    record Point(double input, double output) {
        private static final Codec<Point> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.DOUBLE.fieldOf("input").forGetter(Point::input),
                Codec.DOUBLE.fieldOf("output").forGetter(Point::output)
        ).apply(instance, Point::new));
    }

    record Piecewise(List<Point> points) implements TermTransform {
        private static final int MIN_POINTS = 2;
        private static final int MAX_POINTS = 32;
        private static final MapCodec<Piecewise> CODEC = Point.CODEC.listOf(MIN_POINTS, MAX_POINTS)
                .fieldOf("points").xmap(Piecewise::new, Piecewise::points);

        public Piecewise {
            points = List.copyOf(points);
            if (points.size() < MIN_POINTS || points.size() > MAX_POINTS) {
                throw new IllegalArgumentException("Piecewise transform requires 2 to 32 points");
            }
            Point previous = null;
            for (Point point : points) {
                if (!Double.isFinite(point.input()) || !Double.isFinite(point.output())) {
                    throw new IllegalArgumentException("Piecewise transform points must be finite");
                }
                if (previous != null) {
                    double span = point.input() - previous.input();
                    if (!(span > 0 && Double.isFinite(span))) {
                        throw new IllegalArgumentException("Piecewise input points must increase with finite gaps");
                    }
                }
                previous = point;
            }
        }

        @Override
        public String type() {
            return "piecewise";
        }

        @Override
        public Mapping map(double ratio) {
            Point first = points.getFirst();
            Point last = points.getLast();
            if (ratio <= first.input()) {
                return new Mapping(first.output(), "piecewise lower endpoint " + first.input());
            }
            if (ratio >= last.input()) {
                return new Mapping(last.output(), "piecewise upper endpoint " + last.input());
            }
            for (int index = 1; index < points.size(); index++) {
                Point end = points.get(index);
                if (ratio <= end.input()) {
                    Point start = points.get(index - 1);
                    double progress = (ratio - start.input()) / (end.input() - start.input());
                    double value = Math.fma(progress, end.output(), (1 - progress) * start.output());
                    return new Mapping(value, "piecewise " + start.input() + ".." + end.input());
                }
            }
            throw new IllegalArgumentException("Invalid piecewise input " + ratio);
        }
    }
}
