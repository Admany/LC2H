package org.admany.lc2h.worldgen.noise;

import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class DensityBounds {
    private DensityBounds() {
    }

    static final double INF = Double.POSITIVE_INFINITY;
    static final double OCTAVE_BOUND = 2.001D;

    private static final String DF = "net.minecraft.world.level.levelgen.DensityFunctions$";
    private static final Map<Class<?>, Field[]> COMPONENTS = new ConcurrentHashMap<>();

    static final class UnsupportedTree extends RuntimeException {
        UnsupportedTree(String reason) {
            super(reason, null, false, false);
        }
    }

    interface CellSource {
        void interpolatorHull(int index, Eval eval);

        boolean beardFree();
    }

    static final class Ctx implements DensityFunction.FunctionContext {
        int x;
        int y;
        int z;

        Ctx set(int x, int y, int z) {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        @Override
        public int blockX() {
            return x;
        }

        @Override
        public int blockY() {
            return y;
        }

        @Override
        public int blockZ() {
            return z;
        }

        @Override
        public Blender getBlender() {
            return Blender.empty();
        }
    }

    static final class Eval {
        double lo;
        double hi;
        boolean cellMode;
        int x;
        int y;
        int z;
        int yLo;
        int yHi;
        CellSource cell;
        final Ctx ctx = new Ctx();

        void unknown() {
            lo = -INF;
            hi = INF;
        }

        void exact(double v) {
            if (Double.isNaN(v)) {
                unknown();
            } else {
                lo = v;
                hi = v;
            }
        }
    }

    abstract static class Node {
        abstract void eval(Eval e);
    }

    static final class Compiler {
        final IdentityHashMap<Object, Integer> interpolators;
        final boolean blendIdentity;
        final IdentityHashMap<DensityFunction, Node> memo = new IdentityHashMap<>();

        Compiler(IdentityHashMap<Object, Integer> interpolators, boolean blendIdentity) {
            this.interpolators = interpolators;
            this.blendIdentity = blendIdentity;
        }

        Node compile(DensityFunction f) {
            Node cached = memo.get(f);
            if (cached != null) {
                return cached;
            }
            Node node = build(f);
            memo.put(f, node);
            return node;
        }

        Node compileInterpolatorFiller(Object interpolator) {
            return compile(((DensityFunctions.MarkerOrMarked) interpolator).wrapped());
        }

        private Node build(DensityFunction f) {
            if (f instanceof DensityFunctions.HolderHolder holder) {
                return compile(holder.function().value());
            }
            Integer index = interpolators.get(f);
            if (index != null) {
                return new Interp(index);
            }
            if (f instanceof BlendedNoise) {
                return new Fixed(-OCTAVE_BOUND, OCTAVE_BOUND);
            }
            String name = f.getClass().getName();
            if (f instanceof DensityFunctions.MarkerOrMarked marked) {
                switch (name) {
                    case "net.minecraft.world.level.levelgen.NoiseChunk$FlatCache":
                        return new Flat(f);
                    case "net.minecraft.world.level.levelgen.NoiseChunk$Cache2D":
                        return new Exact2D(marked.wrapped());
                    case "net.minecraft.world.level.levelgen.NoiseChunk$CacheOnce":
                    case "net.minecraft.world.level.levelgen.NoiseChunk$CacheAllInCell":
                        return compile(marked.wrapped());
                    default:
                        break;
                }
                if (name.equals(DF + "Marker")) {
                    String type = enumName(component(f, 0));
                    if (type.equals("FlatCache") || type.equals("CacheOnce") || type.equals("CacheAllInCell")) {
                        return compile(marked.wrapped());
                    }
                    if (type.equals("Cache2D")) {
                        return new Exact2D(marked.wrapped());
                    }
                }
                return Unknown.INSTANCE;
            }
            if (!name.startsWith(DF)) {
                if (name.equals("net.minecraft.world.level.levelgen.Beardifier")) {
                    return Beard.INSTANCE;
                }
                return Unknown.INSTANCE;
            }
            String simple = name.substring(DF.length());
            switch (simple) {
                case "Constant":
                    return new Fixed(f.minValue(), f.maxValue());
                case "YClampedGradient":
                    return new YGrad(f);
                case "BeardifierMarker":
                    return Beard.INSTANCE;
                case "Noise": {
                    double yScale = (Double) component(f, 2);
                    return yScale == 0.0D ? new Exact2D(f) : range(f);
                }
                case "ShiftedNoise":
                case "WeirdScaledSampler":
                    return range(f);
                case "Ap2":
                    return new Bin(enumName(component(f, 0)),
                        compile((DensityFunction) component(f, 1)),
                        compile((DensityFunction) component(f, 2)));
                case "MulOrAdd":
                    return new MulAdd("MUL".equals(enumName(component(f, 0))),
                        compile((DensityFunction) component(f, 1)),
                        (Double) component(f, 4));
                case "Mapped":
                    return new Mapped(enumName(component(f, 0)), compile((DensityFunction) component(f, 1)));
                case "Clamp":
                    return new Clamp(compile((DensityFunction) component(f, 0)),
                        (Double) component(f, 1), (Double) component(f, 2));
                case "RangeChoice":
                    return new Range(compile((DensityFunction) component(f, 0)),
                        (Double) component(f, 1), (Double) component(f, 2),
                        compile((DensityFunction) component(f, 3)),
                        compile((DensityFunction) component(f, 4)));
                case "BlendDensity":
                    if (!blendIdentity) {
                        throw new UnsupportedTree("blend");
                    }
                    return compile((DensityFunction) component(f, 0));
                default:
                    return Unknown.INSTANCE;
            }
        }
    }

    private static Node range(DensityFunction f) {
        double lo = f.minValue();
        double hi = f.maxValue();
        if (Double.isNaN(lo) || Double.isNaN(hi) || lo > hi) {
            return Unknown.INSTANCE;
        }
        return new Fixed(lo - 1.0E-9D * Math.abs(lo), hi + 1.0E-9D * Math.abs(hi));
    }

    private static String enumName(Object value) {
        return ((Enum<?>) value).name();
    }

    private static Object component(Object record, int index) {
        Field[] fields = COMPONENTS.computeIfAbsent(record.getClass(), type -> {
            RecordComponent[] components = type.getRecordComponents();
            if (components == null) {
                throw new UnsupportedTree("not a record: " + type.getName());
            }
            java.util.List<Field> instance = new java.util.ArrayList<>();
            for (Field field : type.getDeclaredFields()) {
                if (!Modifier.isStatic(field.getModifiers())) {
                    instance.add(field);
                }
            }
            if (instance.size() != components.length) {
                throw new UnsupportedTree("record shape " + type.getName());
            }
            Field[] result = instance.toArray(new Field[0]);
            for (int i = 0; i < result.length; i++) {
                if (!components[i].getType().equals(result[i].getType())) {
                    throw new UnsupportedTree("record order " + type.getName());
                }
                result[i].setAccessible(true);
            }
            return result;
        });
        try {
            return fields[index].get(record);
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new UnsupportedTree("component " + index + " of " + record.getClass().getName());
        }
    }

    static final class Unknown extends Node {
        static final Unknown INSTANCE = new Unknown();

        @Override
        void eval(Eval e) {
            e.unknown();
        }
    }

    static final class Fixed extends Node {
        final double lo;
        final double hi;

        Fixed(double lo, double hi) {
            this.lo = lo;
            this.hi = hi;
        }

        @Override
        void eval(Eval e) {
            e.lo = lo;
            e.hi = hi;
        }
    }

    static final class Beard extends Node {
        static final Beard INSTANCE = new Beard();

        @Override
        void eval(Eval e) {
            if (e.cellMode && e.cell.beardFree()) {
                e.lo = 0.0D;
                e.hi = 0.0D;
            } else {
                e.unknown();
            }
        }
    }

    static final class YGrad extends Node {
        final DensityFunction function;

        YGrad(DensityFunction function) {
            this.function = function;
        }

        @Override
        void eval(Eval e) {
            if (!e.cellMode) {
                e.exact(function.compute(e.ctx.set(e.x, e.y, e.z)));
                return;
            }
            double a = function.compute(e.ctx.set(0, e.yLo, 0));
            double b = function.compute(e.ctx.set(0, e.yHi, 0));
            if (Double.isNaN(a) || Double.isNaN(b)) {
                e.unknown();
                return;
            }
            e.lo = Math.min(a, b);
            e.hi = Math.max(a, b);
        }
    }

    static final class Flat extends Node {
        final DensityFunction function;

        Flat(DensityFunction function) {
            this.function = function;
        }

        @Override
        void eval(Eval e) {
            if (e.cellMode) {
                e.unknown();
                return;
            }
            e.exact(function.compute(e.ctx.set(e.x, e.y, e.z)));
        }
    }

    static final class Exact2D extends Node {
        final DensityFunction function;
        long lastKey = Long.MIN_VALUE;
        double lastValue;

        Exact2D(DensityFunction function) {
            this.function = function;
        }

        @Override
        void eval(Eval e) {
            if (e.cellMode) {
                e.unknown();
                return;
            }
            long key = ((long) e.x << 32) ^ (e.z & 0xFFFFFFFFL);
            if (key != lastKey) {
                lastValue = function.compute(e.ctx.set(e.x, e.y, e.z));
                lastKey = key;
            }
            e.exact(lastValue);
        }
    }

    static final class Interp extends Node {
        final int index;

        Interp(int index) {
            this.index = index;
        }

        @Override
        void eval(Eval e) {
            if (!e.cellMode) {
                e.unknown();
                return;
            }
            e.cell.interpolatorHull(index, e);
        }
    }

    static double mul(double a, double b) {
        return a == 0.0D || b == 0.0D ? 0.0D : a * b;
    }

    static final class Bin extends Node {
        final int op;
        final Node a;
        final Node b;

        Bin(String type, Node a, Node b) {
            switch (type) {
                case "ADD" -> op = 0;
                case "MUL" -> op = 1;
                case "MIN" -> op = 2;
                case "MAX" -> op = 3;
                default -> throw new UnsupportedTree("ap2 " + type);
            }
            this.a = a;
            this.b = b;
        }

        @Override
        void eval(Eval e) {
            a.eval(e);
            double l1 = e.lo;
            double h1 = e.hi;
            b.eval(e);
            double l2 = e.lo;
            double h2 = e.hi;
            switch (op) {
                case 0 -> {
                    e.lo = l1 + l2;
                    e.hi = h1 + h2;
                }
                case 1 -> {
                    double p1 = mul(l1, l2);
                    double p2 = mul(l1, h2);
                    double p3 = mul(h1, l2);
                    double p4 = mul(h1, h2);
                    e.lo = Math.min(Math.min(p1, p2), Math.min(p3, p4));
                    e.hi = Math.max(Math.max(p1, p2), Math.max(p3, p4));
                }
                case 2 -> {
                    e.lo = Math.min(l1, l2);
                    e.hi = Math.min(h1, h2);
                }
                default -> {
                    e.lo = Math.max(l1, l2);
                    e.hi = Math.max(h1, h2);
                }
            }
        }
    }

    static final class MulAdd extends Node {
        final boolean mul;
        final Node input;
        final double argument;

        MulAdd(boolean mul, Node input, double argument) {
            this.mul = mul;
            this.input = input;
            this.argument = argument;
        }

        @Override
        void eval(Eval e) {
            input.eval(e);
            if (mul) {
                double p1 = DensityBounds.mul(e.lo, argument);
                double p2 = DensityBounds.mul(e.hi, argument);
                e.lo = Math.min(p1, p2);
                e.hi = Math.max(p1, p2);
            } else {
                e.lo += argument;
                e.hi += argument;
            }
        }
    }

    static final class Mapped extends Node {
        final int type;
        final Node input;

        Mapped(String name, Node input) {
            switch (name) {
                case "ABS" -> type = 0;
                case "SQUARE" -> type = 1;
                case "CUBE" -> type = 2;
                case "HALF_NEGATIVE" -> type = 3;
                case "QUARTER_NEGATIVE" -> type = 4;
                case "SQUEEZE" -> type = 5;
                default -> throw new UnsupportedTree("mapped " + name);
            }
            this.input = input;
        }

        @Override
        void eval(Eval e) {
            input.eval(e);
            double lo = e.lo;
            double hi = e.hi;
            switch (type) {
                case 0, 1 -> {
                    double alo;
                    double ahi;
                    if (lo >= 0.0D) {
                        alo = lo;
                        ahi = hi;
                    } else if (hi <= 0.0D) {
                        alo = -hi;
                        ahi = -lo;
                    } else {
                        alo = 0.0D;
                        ahi = Math.max(-lo, hi);
                    }
                    if (type == 0) {
                        e.lo = alo;
                        e.hi = ahi;
                    } else {
                        e.lo = alo * alo;
                        e.hi = ahi * ahi;
                    }
                }
                case 2 -> {
                    e.lo = lo * lo * lo;
                    e.hi = hi * hi * hi;
                }
                case 3 -> {
                    e.lo = lo > 0.0D ? lo : lo * 0.5D;
                    e.hi = hi > 0.0D ? hi : hi * 0.5D;
                }
                case 4 -> {
                    e.lo = lo > 0.0D ? lo : lo * 0.25D;
                    e.hi = hi > 0.0D ? hi : hi * 0.25D;
                }
                default -> {
                    e.lo = squeeze(lo);
                    e.hi = squeeze(hi);
                }
            }
        }

        private static double squeeze(double d) {
            double c = Math.max(-1.0D, Math.min(1.0D, d));
            return c / 2.0D - c * c * c / 24.0D;
        }
    }

    static final class Clamp extends Node {
        final Node input;
        final double min;
        final double max;

        Clamp(Node input, double min, double max) {
            this.input = input;
            this.min = min;
            this.max = max;
        }

        @Override
        void eval(Eval e) {
            input.eval(e);
            e.lo = Math.max(min, Math.min(max, e.lo));
            e.hi = Math.max(min, Math.min(max, e.hi));
        }
    }

    static final class Range extends Node {
        final Node input;
        final double minInclusive;
        final double maxExclusive;
        final Node inRange;
        final Node outOfRange;

        Range(Node input, double minInclusive, double maxExclusive, Node inRange, Node outOfRange) {
            this.input = input;
            this.minInclusive = minInclusive;
            this.maxExclusive = maxExclusive;
            this.inRange = inRange;
            this.outOfRange = outOfRange;
        }

        @Override
        void eval(Eval e) {
            input.eval(e);
            double lo = e.lo;
            double hi = e.hi;
            if (lo >= minInclusive && hi < maxExclusive) {
                inRange.eval(e);
                return;
            }
            if (hi < minInclusive || lo >= maxExclusive) {
                outOfRange.eval(e);
                return;
            }
            inRange.eval(e);
            double l1 = e.lo;
            double h1 = e.hi;
            outOfRange.eval(e);
            e.lo = Math.min(l1, e.lo);
            e.hi = Math.max(h1, e.hi);
        }
    }
}
