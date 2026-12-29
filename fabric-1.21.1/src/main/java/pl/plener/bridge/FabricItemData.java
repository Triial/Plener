package pl.plener.bridge;

final class FabricItemData {
    static void register() {
        Plener.applyItemData = (be, stack) -> be.applyComponentsFromItemStack(stack);
    }
}
