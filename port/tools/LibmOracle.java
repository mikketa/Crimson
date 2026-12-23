// The Java side of parity/libm.blood: Math.sin, Math.cos, Math.log and Math.pow as this JVM computes them.
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.XoroshiroRandomSource;

class LibmOracle {
    static double small(RandomSource r, int bits) {
        int place = 1023 - r.nextInt(bits);
        return Double.longBitsToDouble((long) place << 52) * (r.nextDouble() * 2.0 - 1.0);
    }

    static double angle(RandomSource r, int kind) {
        return switch (kind) {
            case 0 -> r.nextDouble() * 14.0 - 7.0;
            case 1 -> r.nextFloat() * (float) Math.PI;
            case 2 -> r.nextDouble() * 180000.0 - 90000.0;
            default -> small(r, 1000);
        };
    }

    static double base(RandomSource r, int kind) {
        return switch (kind) {
            case 0 -> r.nextDouble() + 0.000000001;
            case 1 -> 0.93 + r.nextDouble() * 0.14;
            case 2 -> Double.longBitsToDouble((long) (r.nextInt(2045) + 1) << 52) * (r.nextDouble() + 1.0);
            default -> (double) (r.nextFloat() * 100.0F) + 0.5;
        };
    }

    static double exponent(RandomSource r, int kind) {
        return switch (kind) {
            case 0 -> r.nextBoolean() ? 1.3333333333333333 : 0.6666666666666666;
            case 1 -> small(r, 80) * 1000000000000.0;
            case 2 -> r.nextDouble() * 6.0 - 3.0;
            default -> r.nextInt(401) * 0.5 - 100.0;
        };
    }

    static long mix(long hash, double value) { return hash * 31 + Double.doubleToRawLongBits(value); }

    static void dump() {
        RandomSource r = new XoroshiroRandomSource(20260303);
        for (int i = 0; i < 1024; i++) {
            long sine = 0, cosine = 0, logarithm = 0, power = 0;
            for (int n = 0; n < 256; n++) {
                double a = angle(r, i % 4);
                sine = mix(sine, Math.sin(a));
                cosine = mix(cosine, Math.cos(a));
                double x = base(r, i % 4);
                logarithm = mix(logarithm, Math.log(x));
                power = mix(power, Math.pow(x, exponent(r, i % 4)));
            }
            Oracle.line("math_sin", sine);
            Oracle.line("math_cos", cosine);
            Oracle.line("math_log", logarithm);
            Oracle.line("math_pow", power);
        }
        for (long place = 0; place < 4096; place++) {
            long hash = 0;
            for (int n = 0; n < 64; n++) {
                double x = Double.longBitsToDouble(0x3FE0000000000000L | place << 40 | r.nextLong() & 0xFFFFFFFFFFL);
                hash = mix(hash, Math.log(x));
                hash = mix(hash, Math.pow(x, 1.3333333333333333));
            }
            hash = mix(hash, Math.sin(Double.longBitsToDouble(place >> 1 << place % 40)));
            Oracle.line("math_place", hash);
        }
    }
}
