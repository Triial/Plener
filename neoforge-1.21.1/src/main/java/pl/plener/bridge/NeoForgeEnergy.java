package pl.plener.bridge;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

final class NeoForgeEnergy implements Energy {
    @Override
    public String unit() {
        return "FE";
    }

    @Override
    public boolean supports(ServerLevel lvl, BlockPos pos, Direction side, boolean receive) {
        IEnergyStorage e = lvl.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side);
        return e != null && (receive ? e.canReceive() : e.canExtract());
    }

    @Override
    public long insert(ServerLevel lvl, BlockPos pos, Direction side, long max) {
        IEnergyStorage e = lvl.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side);
        return e == null ? -1 : e.receiveEnergy((int) Math.min(max, Integer.MAX_VALUE), false);
    }

    @Override
    public long extract(ServerLevel lvl, BlockPos pos, Direction side, long max) {
        IEnergyStorage e = lvl.getCapability(Capabilities.EnergyStorage.BLOCK, pos, side);
        return e == null ? -1 : e.extractEnergy((int) Math.min(max, Integer.MAX_VALUE), false);
    }
}
