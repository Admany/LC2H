package org.admany.lc2h.worldgen.surface;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkStatus;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.ProtoChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.level.levelgen.Heightmap;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

public final class SurfaceColumnPass {
    private static final byte AIR = 0;
    private static final byte FLUID = 1;
    private static final byte SOLID = 2;
    private static final byte DEFAULT = 3;

    private static final MethodHandle TRY_APPLY = resolveTryApply();

    private SurfaceColumnPass() {
    }

    private static MethodHandle resolveTryApply() {
        try {
            Class<?> type = Class.forName("net.minecraft.world.level.levelgen.SurfaceRules$SurfaceRule", false,
                SurfaceColumnPass.class.getClassLoader());
            Method method = null;
            for (Method candidate : type.getMethods()) {
                if (java.lang.reflect.Modifier.isAbstract(candidate.getModifiers()) && candidate.getParameterCount() == 3) {
                    method = candidate;
                    break;
                }
            }
            if (method == null) {
                throw new NoSuchMethodException("SurfaceRule.tryApply");
            }
            method.setAccessible(true);
            return MethodHandles.lookup().unreflect(method).asType(
                MethodType.methodType(BlockState.class, Object.class, int.class, int.class, int.class));
        } catch (ReflectiveOperationException failure) {
            throw new ExceptionInInitializerError(failure);
        }
    }

    public static BlockState tryApply(Object rule, int x, int y, int z) {
        try {
            return (BlockState) TRY_APPLY.invokeExact(rule, x, y, z);
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Throwable failure) {
            throw new IllegalStateException(failure);
        }
    }

    static void run(SurfaceDeepSkip.State state, ChunkAccess chunk, BlockState defaultBlock, int wx, int wz, int lx, int lz) {
        Lc2hSurfaceContext context = state.context;
        Object rule = state.rule;
        int minBuild = chunk.getMinBuildHeight();
        int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, lx, lz) + 1;
        int count = top - minBuild + 1;
        if (count <= 0) {
            return;
        }
        byte[] kinds = state.kinds;
        if (kinds.length < count + 1) {
            kinds = new byte[count + 64];
            state.kinds = kinds;
        }
        boolean dry = state.verify;
        if (dry) {
            state.verifyPending(chunk);
            state.prepare(count);
        }
        fill(chunk, kinds, minBuild, top, lx, lz, defaultBlock, dry ? state.original : null);

        state.lx = lx;
        state.lz = lz;
        state.directLimit = Integer.MIN_VALUE;
        if (!dry && chunk instanceof ProtoChunk && !chunk.getStatus().isOrAfter(ChunkStatus.INITIALIZE_LIGHT)) {
            state.directLimit = Math.min(top, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR_WG, lx, lz) + 1) - 2;
        }

        SurfaceDeepSkip.Table table = state.table;
        boolean[] never = table == null ? null : table.never;
        BlockState[] constant = table == null ? null : table.constant;
        int tableMin = state.minY;
        int tableLength = never == null ? 0 : never.length;
        BlockPos.MutableBlockPos pos = state.pos;

        int stoneDepthAbove = 0;
        int waterHeight = Integer.MIN_VALUE;
        int below = Integer.MAX_VALUE;
        int minSurface = 0;
        boolean haveMinSurface = false;
        long skipped = 0;
        long constants = 0;
        long evaluated = 0;
        long notDefault = 0;

        for (int y = top; y >= minBuild; y--) {
            byte kind = kinds[y - minBuild];
            if (kind == AIR) {
                stoneDepthAbove = 0;
                waterHeight = Integer.MIN_VALUE;
                continue;
            }
            if (kind == FLUID) {
                if (waterHeight == Integer.MIN_VALUE) {
                    waterHeight = y + 1;
                }
                continue;
            }
            if (below >= y) {
                below = DimensionType.WAY_BELOW_MIN_Y;
                for (int probe = y - 1; probe >= minBuild - 1; probe--) {
                    byte probeKind = probe < minBuild ? AIR : kinds[probe - minBuild];
                    if (probeKind < SOLID) {
                        below = probe + 1;
                        break;
                    }
                }
            }
            stoneDepthAbove++;
            if (kind != DEFAULT) {
                notDefault++;
                continue;
            }
            if (never != null) {
                int index = y - tableMin;
                if (index >= 0 && index < tableLength && (never[index] || constant[index] != null)) {
                    if (!haveMinSurface) {
                        minSurface = context.lc2h$minSurfaceLevel();
                        haveMinSurface = true;
                    }
                    if (y < minSurface) {
                        if (never[index]) {
                            skipped++;
                        } else {
                            constants++;
                            put(state, chunk, pos, wx, y, wz, constant[index], minBuild);
                        }
                        continue;
                    }
                }
            }
            context.lc2h$updateY(stoneDepthAbove, y - below + 1, waterHeight, wx, y, wz);
            evaluated++;
            BlockState result = tryApply(rule, wx, y, wz);
            if (result != null) {
                put(state, chunk, pos, wx, y, wz, result, minBuild);
            }
        }
        if (dry) {
            state.pend(minBuild, top, wx, wz);
        }
        state.skipped += skipped;
        state.constant += constants;
        state.evaluated += evaluated;
        state.notDefault += notDefault;
    }

    private static void put(SurfaceDeepSkip.State state, ChunkAccess chunk, BlockPos.MutableBlockPos pos, int wx, int y, int wz, BlockState block, int minBuild) {
        if (state.verify) {
            state.expected[y - minBuild] = block;
        } else if (y <= state.directLimit && block.getFluidState().isEmpty()) {
            chunk.getSection(chunk.getSectionIndex(y)).setBlockState(state.lx, y & 15, state.lz, block);
            if (SurfaceDeepSkip.CHECK_WRITES && chunk.getBlockState(pos.set(wx, y, wz)) != block) {
                SurfaceDeepSkip.writeMismatch(wx, y, wz, block);
            }
        } else {
            set(chunk, pos, wx, y, wz, block);
        }
    }

    private static void fill(ChunkAccess chunk, byte[] kinds, int minBuild, int top, int lx, int lz, BlockState defaultBlock, BlockState[] original) {
        int maxBuild = chunk.getMaxBuildHeight();
        int y = top;
        while (y >= minBuild) {
            if (y >= maxBuild) {
                kinds[y - minBuild] = AIR;
                if (original != null) {
                    original[y - minBuild] = net.minecraft.world.level.block.Blocks.VOID_AIR.defaultBlockState();
                }
                y--;
                continue;
            }
            int sectionIndex = chunk.getSectionIndex(y);
            LevelChunkSection section = chunk.getSection(sectionIndex);
            int sectionBase = chunk.getMinSection() * 16 + sectionIndex * 16;
            int low = Math.max(sectionBase, minBuild);
            if (section.hasOnlyAir()) {
                for (; y >= low; y--) {
                    kinds[y - minBuild] = AIR;
                    if (original != null) {
                        original[y - minBuild] = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                    }
                }
                continue;
            }
            BlockState previous = null;
            byte previousKind = AIR;
            for (; y >= low; y--) {
                BlockState block = section.getBlockState(lx, y & 15, lz);
                if (original != null) {
                    original[y - minBuild] = block;
                }
                byte kind;
                if (block == previous) {
                    kind = previousKind;
                } else {
                    if (block.isAir()) {
                        kind = AIR;
                    } else if (!block.getFluidState().isEmpty()) {
                        kind = FLUID;
                    } else {
                        kind = block == defaultBlock ? DEFAULT : SOLID;
                    }
                    previous = block;
                    previousKind = kind;
                }
                kinds[y - minBuild] = kind;
            }
        }
    }

    private static void set(ChunkAccess chunk, BlockPos.MutableBlockPos pos, int wx, int y, int wz, BlockState block) {
        LevelHeightAccessor access = chunk.getHeightAccessorForGeneration();
        if (y >= access.getMinBuildHeight() && y < access.getMaxBuildHeight()) {
            pos.set(wx, y, wz);
            chunk.setBlockState(pos, block, false);
            if (!block.getFluidState().isEmpty()) {
                chunk.markPosForPostprocessing(pos);
            }
        }
    }
}
