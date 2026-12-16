package com.van_uber.famapos.service;

import com.van_uber.famapos.service.UpdateService.UpdateInfo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.BuildProperties;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.*;

class UpdateServiceTest {

    private UpdateService createService(String currentVersion, boolean enabled) {
        Properties props = new Properties();
        props.setProperty("version", currentVersion);
        BuildProperties buildProperties = new BuildProperties(props);
        ObjectProvider<BuildProperties> provider = new ObjectProvider<>() {
            @Override
            public BuildProperties getObject(Object... args) {
                return buildProperties;
            }

            @Override
            public BuildProperties getIfAvailable() {
                return buildProperties;
            }

            @Override
            public BuildProperties getIfUnique() {
                return buildProperties;
            }

            @Override
            public BuildProperties getObject() {
                return buildProperties;
            }
        };
        return new UpdateService(
                provider,
                enabled,
                "IhebelTenorio",
                "fama-pos",
                "famapos.jar",
                "/opt/famapos",
                "/opt/famapos/run.sh",
                "/opt/famapos/backup.sh",
                5,
                10
        );
    }

    @Test
    void compareVersionsHandlesSemVerAndSnapshots() {
        assertTrue(UpdateService.isNewerVersion("v1.0.0", "0.0.1-SNAPSHOT"));
        assertTrue(UpdateService.isNewerVersion("1.0.0", "1.0.0-SNAPSHOT"));
        assertTrue(UpdateService.isNewerVersion("v1.2.10", "v1.2.2"));
        assertTrue(UpdateService.isNewerVersion("2.0.0", "1.9.9"));

        assertFalse(UpdateService.isNewerVersion("v1.0.0", "1.0.0"));
        assertFalse(UpdateService.isNewerVersion("1.0.0", "v1.0.0"));
        assertFalse(UpdateService.isNewerVersion("v1.0.0", "1.1.0"));
        assertFalse(UpdateService.isNewerVersion("1.0.0-SNAPSHOT", "1.0.0"));
    }

    @Test
    void parseReleaseJsonSelectsPreferredJarAndSha256() {
        UpdateService service = createService("1.0.0", true);
        String json = """
                {
                  "tag_name": "v1.1.0",
                  "name": "FaMa POS v1.1.0",
                  "body": "- Mejora de velocidad\\n- Corrección en tickets",
                  "html_url": "https://github.com/IhebelTenorio/fama-pos/releases/tag/v1.1.0",
                  "draft": false,
                  "prerelease": false,
                  "assets": [
                    {
                      "name": "famapos-sources.jar",
                      "size": 100000,
                      "browser_download_url": "https://example.com/famapos-sources.jar"
                    },
                    {
                      "name": "famapos.jar",
                      "size": 45000000,
                      "browser_download_url": "https://example.com/famapos.jar"
                    },
                    {
                      "name": "famapos.jar.sha256",
                      "size": 78,
                      "browser_download_url": "https://example.com/famapos.jar.sha256"
                    }
                  ]
                }
                """;

        Optional<UpdateInfo> result = service.parseReleaseJson(json, "1.0.0", "famapos.jar");
        assertTrue(result.isPresent());
        UpdateInfo info = result.get();
        assertEquals("1.0.0", info.currentVersion());
        assertEquals("1.1.0", info.latestVersion());
        assertEquals("FaMa POS v1.1.0", info.releaseTitle());
        assertEquals("https://example.com/famapos.jar", info.downloadUrl());
        assertEquals("https://example.com/famapos.jar.sha256", info.sha256Url());
        assertEquals(45_000_000L, info.assetSizeBytes());
    }

    @Test
    void parseReleaseJsonIgnoresSameVersionDraftOrPrerelease() {
        UpdateService service = createService("1.1.0", true);

        String sameVersionJson = """
                {
                  "tag_name": "v1.1.0",
                  "draft": false,
                  "prerelease": false,
                  "assets": [{"name": "famapos.jar", "size": 1024, "browser_download_url": "https://example.com/famapos.jar"}]
                }
                """;
        assertTrue(service.parseReleaseJson(sameVersionJson, "1.1.0", "famapos.jar").isEmpty());

        String prereleaseJson = """
                {
                  "tag_name": "v2.0.0",
                  "draft": false,
                  "prerelease": true,
                  "assets": [{"name": "famapos.jar", "size": 1024, "browser_download_url": "https://example.com/famapos.jar"}]
                }
                """;
        assertTrue(service.parseReleaseJson(prereleaseJson, "1.0.0", "famapos.jar").isEmpty());
    }

    @Test
    void extractSha256HexParsesSha256SumFormat() {
        String content = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855  famapos.jar\n";
        assertEquals(
                "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
                UpdateService.extractSha256Hex(content)
        );
        assertNull(UpdateService.extractSha256Hex("invalid content"));
    }

    @Test
    void verifyJarFileValidatesMagicBytesAndSize(@TempDir Path tempDir) throws IOException {
        Path validJar = tempDir.resolve("valid.jar");
        byte[] content = new byte[2048];
        content[0] = 0x50; // P
        content[1] = 0x4B; // K
        content[2] = 0x03;
        content[3] = 0x04;
        Files.write(validJar, content);

        assertDoesNotThrow(() -> UpdateService.verifyJarFile(validJar, 2048));
        assertThrows(IOException.class, () -> UpdateService.verifyJarFile(validJar, 4096));

        Path corruptJar = tempDir.resolve("corrupt.jar");
        Files.writeString(corruptJar, "<html>Not a jar file</html>".repeat(100));
        assertThrows(IOException.class, () -> UpdateService.verifyJarFile(corruptJar, -1));
    }

    @Test
    void extractJarPathHandlesSpringBootNestedAndLegacyUrls(@TempDir Path tempDir) throws IOException {
        Path dirWithSpace = Files.createDirectories(tempDir.resolve("FaMa POS"));
        Path jarFile = dirWithSpace.resolve("famapos.jar");
        Files.writeString(jarFile, "dummy");

        String encodedPath = jarFile.toAbsolutePath().toString().replace(" ", "%20");
        String nestedUrl = "jar:nested:" + encodedPath + "/!BOOT-INF/classes/!/";
        String legacyUrl = "jar:file:" + encodedPath + "!/BOOT-INF/classes!/";

        assertEquals(Optional.of(jarFile), UpdateService.extractJarPathFromCodeSourceUrl(nestedUrl));
        assertEquals(Optional.of(jarFile), UpdateService.extractJarPathFromCodeSourceUrl(legacyUrl));
    }

    @Test
    void claimStartupCheckRunsOnlyOnce() {
        UpdateService service = createService("1.0.0", true);
        assertTrue(service.claimStartupCheck());
        assertFalse(service.claimStartupCheck());

        UpdateService disabledService = createService("1.0.0", false);
        assertFalse(disabledService.claimStartupCheck());
    }
}
