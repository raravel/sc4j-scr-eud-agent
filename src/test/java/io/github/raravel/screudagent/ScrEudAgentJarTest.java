package io.github.raravel.screudagent;

import org.fogofwarlabs.sc4j.manifest.ManifestException;
import org.fogofwarlabs.sc4j.manifest.ModManifest;
import org.fogofwarlabs.sc4j.manifest.ModManifestReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.*;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Checks the built mod jar against the built SC:R mod jar: the manifest and the notices differ, the own package and service files are added.
 */
final class ScrEudAgentJarTest {
    private static final @NotNull String OWN_PACKAGE = "io/github/raravel/screudagent/";
    private static final @NotNull String SERVICES = "META-INF/services/org.fogofwarlabs.sc4j.scr.";
    private static final @NotNull Path MOD_JAR = Path.of(System.getProperty("scr.eud.agent.jar"));
    private static final @NotNull Path SCR_JAR = Path.of(System.getProperty("sc4j.scr.jar"));

    private static @NotNull Map<@NotNull String, byte @NotNull []> readEntries(@NotNull Path jar) throws IOException {
        Map<String, byte[]> entries = new TreeMap<>();

        try (JarFile file = new JarFile(jar.toFile())) {
            for (JarEntry entry : file.stream().filter(candidate -> !candidate.isDirectory()).toList()) {
                try (InputStream input = file.getInputStream(entry)) {
                    entries.put(entry.getName(), input.readAllBytes());
                }
            }
        }

        return entries;
    }


    @Test
    void the_jar_changes_only_the_manifest_notice_and_lan_host_and_adds_own_classes() throws IOException {
        Map<String, byte[]> scr = readEntries(SCR_JAR);
        Map<String, byte[]> own = readEntries(MOD_JAR);
        Set<String> changed = new TreeSet<>();

        for (Map.Entry<String, byte[]> entry : scr.entrySet()) {
            Assertions.assertTrue(own.containsKey(entry.getKey()), entry.getKey());

            if (!Arrays.equals(entry.getValue(), own.get(entry.getKey()))) {
                changed.add(entry.getKey());
            }
        }

        own.keySet().removeAll(scr.keySet());

        Assertions.assertEquals(Set.of("META-INF/NOTICE", "sc4j-mod.json",
                                       "org/fogofwarlabs/sc4j/scr/client/glue/lobby/HostLaunch.class"), changed);
        Assertions.assertTrue(own.keySet().stream().allMatch(name -> name.startsWith(OWN_PACKAGE) || name.startsWith(SERVICES)),
                              own.keySet()::toString);
    }

    @Test
    void the_manifest_has_its_own_id_and_the_settings_of_the_sc_r_mod() throws ManifestException {
        ModManifest own = ModManifestReader.read(MOD_JAR).getManifest();
        ModManifest scr = ModManifestReader.read(SCR_JAR).getManifest();

        Assertions.assertEquals("scr-eud-agent", own.getId());
        Assertions.assertEquals(scr.getEntry(), own.getEntry());
        Assertions.assertEquals(scr.getEngine(), own.getEngine());

        for (String key : Set.of("gameFolder", "locale", "memoryLayout")) {
            Assertions.assertNotNull(own.getSettings().findDefinition(key), key);
        }
    }
}
