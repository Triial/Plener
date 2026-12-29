package pl.plener.launcher;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SiteTest {
    @TempDir
    Path dir;

    private void mod(String file, String id) throws IOException {
        try (var z = new ZipOutputStream(Files.newOutputStream(dir.resolve(file)))) {
            z.putNextEntry(new ZipEntry("fabric.mod.json"));
            z.write(("{\"schemaVersion\":1,\"id\":\"" + id + "\"}").getBytes());
            z.closeEntry();
        }
    }

    @Test
    void detectsFabricApiOrItsLifecycleModule() throws IOException {
        mod("sodium.jar", "sodium");
        assertFalse(Site.hasFabricApi(dir, Set.of()));
        mod("fabric-api.jar", "fabric-api");
        assertTrue(Site.hasFabricApi(dir, Set.of()));
    }

    @Test
    void bothModulesAreNeededWithoutFullApi() throws IOException {
        mod("lifecycle.jar", "fabric-lifecycle-events-v1");
        assertFalse(Site.hasFabricApi(dir, Set.of()));
        mod("transfer.jar", "fabric-transfer-api-v1");
        assertTrue(Site.hasFabricApi(dir, Set.of()));
        assertFalse(Site.hasFabricApi(dir, Set.of("transfer.jar")));
    }

    @Test
    void missingModsFolderMeansNoFabricApi() throws IOException {
        assertFalse(Site.hasFabricApi(dir.resolve("none"), Set.of()));
    }
}
