package pl.plener.launcher;

import java.nio.file.Path;

/**
 * An installed modpack.
 *
 * @param loader        neoforge, forge, fabric or quilt
 * @param loaderVersion exact loader version, or null when the launcher does not record it
 */
record Pack(String name, String launcher, Path gameDir, String mc, String loader, String loaderVersion) {

    /** Bridges are built per loader family: Quilt runs Fabric mods. */
    String bridgeLoader() {
        return loader.equals("quilt") ? "fabric" : loader;
    }

    static boolean atLeast120(String mc) {
        String[] p = mc.split("\\.");
        try {
            int major = Integer.parseInt(p[0]);
            return major > 1 || (p.length > 1 && Integer.parseInt(p[1]) >= 20);
        } catch (NumberFormatException e) {
            return false;
        }
    }
}
