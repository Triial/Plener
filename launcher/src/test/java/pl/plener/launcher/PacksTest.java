package pl.plener.launcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PacksTest {
    @TempDir
    Path dir;

    private Path mods(String... names) throws IOException {
        Path mods = Files.createDirectories(dir.resolve("mods"));
        for (String n : names) Files.createFile(mods.resolve(n));
        return mods;
    }

    @Test
    void infersNeoForgeAndVersionFromFileNames() throws IOException {
        Path mods = mods("create-1.21.1-6.0.10.jar", "jei-1.21.1-neoforge-19.64.0.455.jar",
                "cookingforblockheads-neoforge-1.21.1-21.1.26.jar", "Mekanism-1.21.1-10.7.19.85.jar", "config.toml");
        assertArrayEquals(new String[]{"neoforge", "1.21.1"}, Packs.inferFromMods(mods));
    }

    @Test
    void forgeInsideNeoForgeIsNotCountedAsForge() throws IOException {
        Path mods = mods("a-neoforge-1.21.1.jar", "b-neoforge-1.21.1.jar", "c-forge-1.21.1.jar");
        assertArrayEquals(new String[]{"neoforge", "1.21.1"}, Packs.inferFromMods(mods));
    }

    @Test
    void infersFabricOnNewVersionScheme() throws IOException {
        Path mods = mods("sodium-fabric-0.6.0+mc26.1.2.jar", "fabric-api-0.130.0+26.1.2.jar", "lithium-fabric-26.1.2-0.15.0.jar");
        assertArrayEquals(new String[]{"fabric", "26.1.2"}, Packs.inferFromMods(mods));
    }

    @Test
    void loaderVersionsAreNotMistakenForGameVersions() throws IOException {
        Path mods = mods("x-neoforge-21.1.268.jar", "y-neoforge-1.20.1.jar");
        assertArrayEquals(new String[]{"neoforge", "1.20.1"}, Packs.inferFromMods(mods));
    }

    @Test
    void noModsGivesNoGuess() {
        assertNull(Packs.inferFromMods(dir.resolve("missing")));
    }

    @Test
    void versionThreshold() {
        assertTrue(Pack.atLeast120("1.20.1"));
        assertTrue(Pack.atLeast120("1.21"));
        assertTrue(Pack.atLeast120("26.1.2"));
        assertFalse(Pack.atLeast120("1.12.2"));
        assertFalse(Pack.atLeast120("1.19.4"));
    }
}
