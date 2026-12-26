package pl.plener.bridge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;

/** Loader-specific access to block energy storages. Each loader entry point that supports energy provides one. */
public interface Energy {
    /** Units the loader's energy API counts in. */
    String unit();

    /** Whether the block exposes energy storage on that side (null = no side) that can receive or extract. */
    boolean supports(ServerLevel lvl, BlockPos pos, Direction side, boolean receive);

    /** Inserts up to max units, returns the amount accepted, or -1 when there is no storage. */
    long insert(ServerLevel lvl, BlockPos pos, Direction side, long max);

    /** Extracts up to max units, returns the amount extracted, or -1 when there is no storage. */
    long extract(ServerLevel lvl, BlockPos pos, Direction side, long max);
}
