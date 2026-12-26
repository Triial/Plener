package pl.plener.bridge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.energy.IEnergyStorage;

final class ForgeEnergy implements Energy {
    @Override
    public String unit() {
        return "FE";
    }

    @Override
    public boolean supports(ServerLevel lvl, BlockPos pos, Direction side, boolean receive) {
        IEnergyStorage e = storage(lvl, pos, side);
        return e != null && (receive ? e.canReceive() : e.canExtract());
    }

    @Override
    public long insert(ServerLevel lvl, BlockPos pos, Direction side, long max) {
        IEnergyStorage e = storage(lvl, pos, side);
        return e == null ? -1 : e.receiveEnergy((int) Math.min(max, Integer.MAX_VALUE), false);
    }

    @Override
    public long extract(ServerLevel lvl, BlockPos pos, Direction side, long max) {
        IEnergyStorage e = storage(lvl, pos, side);
        return e == null ? -1 : e.extractEnergy((int) Math.min(max, Integer.MAX_VALUE), false);
    }

    private static IEnergyStorage storage(ServerLevel lvl, BlockPos pos, Direction side) {
        BlockEntity be = lvl.getBlockEntity(pos);
        return be == null ? null : be.getCapability(ForgeCapabilities.ENERGY, side).resolve().orElse(null);
    }
}
