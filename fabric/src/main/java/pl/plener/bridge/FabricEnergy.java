package pl.plener.bridge;

import net.fabricmc.fabric.api.transfer.v1.transaction.Transaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import team.reborn.energy.api.EnergyStorage;

final class FabricEnergy implements Energy {
    @Override
    public String unit() {
        return "E";
    }

    @Override
    public boolean supports(ServerLevel lvl, BlockPos pos, Direction side, boolean receive) {
        EnergyStorage storage = EnergyStorage.SIDED.find(lvl, pos, side);
        return storage != null && (receive ? storage.supportsInsertion() : storage.supportsExtraction());
    }

    @Override
    public long insert(ServerLevel lvl, BlockPos pos, Direction side, long max) {
        EnergyStorage storage = EnergyStorage.SIDED.find(lvl, pos, side);
        if (storage == null) return -1;
        try (Transaction transaction = Transaction.openOuter()) {
            long inserted = storage.insert(max, transaction);
            transaction.commit();
            return inserted;
        }
    }

    @Override
    public long extract(ServerLevel lvl, BlockPos pos, Direction side, long max) {
        EnergyStorage storage = EnergyStorage.SIDED.find(lvl, pos, side);
        if (storage == null) return -1;
        try (Transaction transaction = Transaction.openOuter()) {
            long extracted = storage.extract(max, transaction);
            transaction.commit();
            return extracted;
        }
    }
}
