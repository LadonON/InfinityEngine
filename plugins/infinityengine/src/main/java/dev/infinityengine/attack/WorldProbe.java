package dev.infinityengine.attack;

import org.bukkit.Fluid;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.AnaloguePowerable;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.Powerable;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

/**
 * What ranged attacks and moving mobs ask the world each tick. No call loads a chunk. Behind an interface because
 * MockBukkit has no ray traces (research/Projectile Collision on Paper 26.3.md).
 */
public interface WorldProbe {

    /** The first block a segment hits: where, and the outward normal of the face it hit. */
    record BlockHit(Vector at, Vector normal) {
    }

    /** Whether the chunk holding (x, z) is loaded. Unloaded chunks read as air, so a projectile must stop there. */
    boolean loaded(World world, double x, double z);

    /** The first block from {@code from} to {@code to} that something solid would hit, or null. */
    BlockHit block(World world, Vector from, Vector to);

    /** The height of the first floor under (x, y, z), at most {@code down} blocks below, or null. */
    default Double floor(World world, double x, double y, double z, double down) {
        RayTraceResult hit = world.rayTraceBlocks(new Location(world, x, y, z), new Vector(0, -1, 0), down,
                FluidCollisionMode.NEVER, true);
        return hit == null ? null : hit.getHitPosition().getY();
    }

    /** Whether no solid block is in {@code box}. */
    default boolean free(World world, BoundingBox box) {
        return !world.hasCollisionsIn(box);
    }

    /** Whether (x, y, z) is in water, waterlogged blocks included. */
    default boolean water(World world, double x, double y, double z) {
        Fluid fluid = world.getFluidData((int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z)).getFluidType();
        if (fluid == Fluid.WATER) {
            return true;
        }
        NamespacedKey key = fluid.getKey();
        return key.getNamespace().equals(NamespacedKey.MINECRAFT) && key.getKey().equals("flowing_water");
    }

    /** Whether the block is powered by a neighbour, or is itself a lever, button or wire that is on. */
    default boolean powered(World world, int x, int y, int z) {
        Block block = world.getBlockAt(x, y, z);
        BlockData data = block.getBlockData();
        return (data instanceof Powerable on && on.isPowered()) || (data instanceof AnaloguePowerable wire && wire.getPower() > 0)
                || block.isBlockIndirectlyPowered();
    }

    WorldProbe BUKKIT = new WorldProbe() {
        @Override
        public boolean loaded(World world, double x, double z) {
            return world.isChunkLoaded((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        }

        @Override
        public BlockHit block(World world, Vector from, Vector to) {
            Vector step = to.clone().subtract(from);
            double length = step.length();
            if (length < 1e-6) {
                return null;
            }
            // ignorePassable: grass and flowers let it through, and a slab stops it only in its solid half.
            RayTraceResult hit = world.rayTraceBlocks(new Location(world, from.getX(), from.getY(), from.getZ()),
                    step.multiply(1 / length), length, FluidCollisionMode.NEVER, true);
            if (hit == null || hit.getHitBlockFace() == null) {
                return null;
            }
            return new BlockHit(hit.getHitPosition(), hit.getHitBlockFace().getDirection());
        }
    };
}
