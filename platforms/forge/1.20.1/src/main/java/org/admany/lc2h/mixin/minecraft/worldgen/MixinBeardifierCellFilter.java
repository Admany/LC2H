package org.admany.lc2h.mixin.minecraft.worldgen;

import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import net.minecraft.world.level.levelgen.Beardifier;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.TerrainAdjustment;
import net.minecraft.world.level.levelgen.structure.pools.JigsawJunction;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

@Mixin(Beardifier.class)
public abstract class MixinBeardifierCellFilter implements org.admany.lc2h.worldgen.noise.BeardCellProbe {
    @Unique
    private static final boolean LC2H_ENABLED =
        !"false".equalsIgnoreCase(System.getProperty("lc2h.beardifierFilter", "true"));
    @Unique
    private static final Double LC2H_ZERO = 0.0D;
    @Unique
    private static final int LC2H_VERIFY_LIMIT = Integer.getInteger("lc2h.beardifierFilter.verify", 0);
    @Unique
    private static final AtomicLong LC2H_VERIFIED = new AtomicLong();
    @Unique
    private static final AtomicLong LC2H_VERIFY_BAD = new AtomicLong();

    @Shadow @Final protected ObjectListIterator<Beardifier.Rigid> pieceIterator;
    @Shadow @Final protected ObjectListIterator<JigsawJunction> junctionIterator;

    @Shadow
    protected static double getBuryContribution(int dx, int dy, int dz) {
        throw new AssertionError();
    }

    @Shadow
    protected static double getBeardContribution(int dx, int dy, int dz, int yToGround) {
        throw new AssertionError();
    }

    @Unique
    private Beardifier.Rigid[] lc2h$pieces;
    @Unique
    private JigsawJunction[] lc2h$junctions;
    @Unique
    private long lc2h$cellKey = Long.MIN_VALUE;
    @Unique
    private int[] lc2h$keptPieces;
    @Unique
    private int lc2h$keptPieceCount;
    @Unique
    private int[] lc2h$keptJunctions;
    @Unique
    private int lc2h$keptJunctionCount;
    @Unique
    private boolean lc2h$inVanilla;
    @Unique
    private boolean lc2h$unsupported;

    @Inject(method = "compute", at = @At("HEAD"), cancellable = true)
    private void lc2h$filteredCompute(DensityFunction.FunctionContext context, CallbackInfoReturnable<Double> cir) {
        if (!LC2H_ENABLED || this.lc2h$inVanilla) {
            return;
        }
        if (this.lc2h$pieces == null) {
            lc2h$snapshot();
        }
        if (this.lc2h$unsupported) {
            return;
        }
        if (this.lc2h$pieces.length == 0 && this.lc2h$junctions.length == 0) {
            cir.setReturnValue(LC2H_ZERO);
            return;
        }
        int x = context.blockX();
        int y = context.blockY();
        int z = context.blockZ();
        long key = ((long) (x >> 2) << 32) ^ ((z >> 2) & 0xFFFFFFFFL);
        if (key != this.lc2h$cellKey) {
            lc2h$filter(x & ~3, z & ~3);
            this.lc2h$cellKey = key;
        }
        double result = lc2h$sum(x, y, z);
        if (LC2H_VERIFY_LIMIT > 0 && LC2H_VERIFIED.get() < LC2H_VERIFY_LIMIT) {
            this.lc2h$inVanilla = true;
            double vanilla;
            try {
                vanilla = ((Beardifier) (Object) this).compute(context);
            } finally {
                this.lc2h$inVanilla = false;
            }
            long checked = LC2H_VERIFIED.incrementAndGet();
            if (Double.doubleToRawLongBits(vanilla) != Double.doubleToRawLongBits(result)) {
                LC2H_VERIFY_BAD.incrementAndGet();
            }
            if (checked == LC2H_VERIFY_LIMIT) {
                org.admany.lc2h.LC2H.LOGGER.warn("[LC2H] beardifier filter verify: checked={} bad={}",
                    checked, LC2H_VERIFY_BAD.get());
            }
        }
        cir.setReturnValue(result);
    }
    @Override
    public boolean lc2h$cellBeardFree(int cellMinX, int cellMinZ) {
        if (this.lc2h$pieces == null) {
            lc2h$snapshot();
        }
        if (this.lc2h$pieces.length == 0 && this.lc2h$junctions.length == 0) {
            return true;
        }
        if (!LC2H_ENABLED || this.lc2h$unsupported) {
            return false;
        }
        long key = ((long) (cellMinX >> 2) << 32) ^ ((cellMinZ >> 2) & 0xFFFFFFFFL);
        if (key != this.lc2h$cellKey) {
            lc2h$filter(cellMinX & ~3, cellMinZ & ~3);
            this.lc2h$cellKey = key;
        }
        return this.lc2h$keptPieceCount == 0 && this.lc2h$keptJunctionCount == 0;
    }

    @Unique
    private void lc2h$snapshot() {
        List<Beardifier.Rigid> pieces = new ArrayList<>();
        while (this.pieceIterator.hasNext()) {
            pieces.add(this.pieceIterator.next());
        }
        this.pieceIterator.back(Integer.MAX_VALUE);
        List<JigsawJunction> junctions = new ArrayList<>();
        while (this.junctionIterator.hasNext()) {
            junctions.add(this.junctionIterator.next());
        }
        this.junctionIterator.back(Integer.MAX_VALUE);
        this.lc2h$pieces = pieces.toArray(new Beardifier.Rigid[0]);
        this.lc2h$junctions = junctions.toArray(new JigsawJunction[0]);
        this.lc2h$keptPieces = new int[this.lc2h$pieces.length];
        this.lc2h$keptJunctions = new int[this.lc2h$junctions.length];
        for (Beardifier.Rigid rigid : this.lc2h$pieces) {
            TerrainAdjustment adjustment = rigid.terrainAdjustment();
            if (adjustment != TerrainAdjustment.NONE && adjustment != TerrainAdjustment.BURY
                && adjustment != TerrainAdjustment.BEARD_THIN && adjustment != TerrainAdjustment.BEARD_BOX) {
                this.lc2h$unsupported = true;
            }
        }
    }

    @Unique
    private void lc2h$filter(int x0, int z0) {
        int x1 = x0 + 3;
        int z1 = z0 + 3;
        int kept = 0;
        Beardifier.Rigid[] pieces = this.lc2h$pieces;
        for (int index = 0; index < pieces.length; index++) {
            Beardifier.Rigid rigid = pieces[index];
            TerrainAdjustment adjustment = rigid.terrainAdjustment();
            if (adjustment == TerrainAdjustment.NONE) {
                continue;
            }
            BoundingBox box = rigid.box();
            int dx = Math.max(0, Math.max(box.minX() - x1, x0 - box.maxX()));
            int dz = Math.max(0, Math.max(box.minZ() - z1, z0 - box.maxZ()));
            int reach = adjustment == TerrainAdjustment.BURY ? 6 : 12;
            if (dx < reach && dz < reach) {
                this.lc2h$keptPieces[kept++] = index;
            }
        }
        this.lc2h$keptPieceCount = kept;
        kept = 0;
        JigsawJunction[] junctions = this.lc2h$junctions;
        for (int index = 0; index < junctions.length; index++) {
            JigsawJunction junction = junctions[index];
            int sx = junction.getSourceX();
            int sz = junction.getSourceZ();
            if (x1 - sx >= -12 && x0 - sx < 12 && z1 - sz >= -12 && z0 - sz < 12) {
                this.lc2h$keptJunctions[kept++] = index;
            }
        }
        this.lc2h$keptJunctionCount = kept;
    }

    @Unique
    private double lc2h$sum(int i, int j, int k) {
        double d0 = 0.0D;
        Beardifier.Rigid[] pieces = this.lc2h$pieces;
        int[] keptPieces = this.lc2h$keptPieces;
        for (int n = 0; n < this.lc2h$keptPieceCount; n++) {
            Beardifier.Rigid rigid = pieces[keptPieces[n]];
            BoundingBox box = rigid.box();
            int l = rigid.groundLevelDelta();
            int i1 = Math.max(0, Math.max(box.minX() - i, i - box.maxX()));
            int j1 = Math.max(0, Math.max(box.minZ() - k, k - box.maxZ()));
            int k1 = box.minY() + l;
            int l1 = j - k1;
            TerrainAdjustment adjustment = rigid.terrainAdjustment();
            if (adjustment == TerrainAdjustment.BURY) {
                d0 += getBuryContribution(i1, l1, j1);
            } else if (adjustment == TerrainAdjustment.BEARD_THIN) {
                d0 += getBeardContribution(i1, l1, j1, l1) * 0.8D;
            } else if (adjustment == TerrainAdjustment.BEARD_BOX) {
                int i3 = Math.max(0, Math.max(k1 - j, j - box.maxY()));
                d0 += getBeardContribution(i1, i3, j1, l1) * 0.8D;
            }
        }
        JigsawJunction[] junctions = this.lc2h$junctions;
        int[] keptJunctions = this.lc2h$keptJunctions;
        for (int n = 0; n < this.lc2h$keptJunctionCount; n++) {
            JigsawJunction junction = junctions[keptJunctions[n]];
            int j2 = i - junction.getSourceX();
            int k2 = j - junction.getSourceGroundY();
            int l2 = k - junction.getSourceZ();
            d0 += getBeardContribution(j2, k2, l2, k2) * 0.4D;
        }
        return d0;
    }
}
