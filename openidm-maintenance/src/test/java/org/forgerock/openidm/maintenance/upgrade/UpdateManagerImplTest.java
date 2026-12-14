/*
 * The contents of this file are subject to the terms of the Common Development and
 * Distribution License (the License). You may not use this file except in compliance with the
 * License.
 *
 * You can obtain a copy of the License at legal/CDDLv1.0.txt. See the License for the
 * specific language governing permission and limitations under the License.
 *
 * When distributing Covered Software, include this CDDL Header Notice in each file and include
 * the License file at legal/CDDLv1.0.txt. If applicable, add the following below the CDDL
 * Header, with the fields enclosed by brackets [] replaced by your own identifying
 * information: "Portions copyright [year] [name of copyright owner]".
 *
 * Copyright 2016 ForgeRock AS.
 * Portions Copyright 2018-2026 Wren Security.
 */

package org.forgerock.openidm.maintenance.upgrade;

import static org.forgerock.json.JsonValue.array;
import static org.forgerock.json.JsonValue.field;
import static org.forgerock.json.JsonValue.json;
import static org.forgerock.json.JsonValue.object;
import static org.forgerock.json.test.assertj.AssertJJsonValueAssert.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.assertj.core.api.Assertions;
import org.forgerock.json.JsonValue;
import org.forgerock.openidm.core.IdentityServer;
import org.forgerock.openidm.core.IdentityServerTestUtils;
import org.forgerock.openidm.core.ServerConstants;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;

/**
 * Unit test to cover testing of the implementation of UpdateManager.
 *
 * @see UpdateManagerImpl
 */
public class UpdateManagerImplTest {
    private final static Logger logger = LoggerFactory.getLogger(UpdateManagerImplTest.class);

    private JsonValue testConfig = json(object());
    private File archiveFile;
    private final List<Path> filesToBeIgnored =
            new ArrayList<>(Arrays.asList(Paths.get("security/keystore.jceks"),
                    Paths.get("security/realm.properties"),
                    Paths.get("security/truststore")));

    @BeforeClass
    public void setup() {
        IdentityServerTestUtils.initInstanceForTest();
    }

    @BeforeMethod
    public void setupListAvailableUpdates() throws Exception {
        archiveFile = mock(File.class);
        when(archiveFile.getName()).thenReturn("test.zip");

        // Setup update properties for further tests.
        testConfig.clear();
    }

    // Create a "concrete", mock UpdateManagerImpl - good for many tests
    private UpdateManagerImpl newUpdateManager() {
        return new UpdateManagerImpl() {
            {
                bindUpdateLogService(mock(UpdateLogService.class));
            }
            @Override
            File[] getUpdateFiles() {
                return new File[]{ archiveFile };
            }
            @Override
            JsonValue readUpdateConfig(File file) throws InvalidArchiveUpdateException {
                return testConfig;
            }
            @Override
            ChecksumFile resolveChecksumFile(Path path) throws UpdateException {
                return mock(ChecksumFile.class);
            }
            @Override
            Path extractFileToDirectory(File zipFile, String fileToExtract) throws UpdateException {
                return mock(Path.class);
            }
            // This is to avoid ServiceTracker issues in test
            @Override
            String getDbDirName() {
                return "mysql";
            }
        };
    }

    @Test
    public void testListAvailableUpdatesBadFilename() throws Exception {
        when(archiveFile.getName()).thenReturn("test.xyz");

        UpdateManagerImpl updateManager = newUpdateManager();

        // Test when properties file isn't found in the archive.
        JsonValue responseJson = updateManager.listAvailableUpdates();
        logger.info("response json is {}", responseJson.toString());
        // Rejects should be populated as can't read properties of the mocked archiveFile.
        assertThat(responseJson).hasArray("rejects").hasSize(1);
        // Reject reason message is expected to be regarding properties testing.
        assertThat(responseJson.get("rejects").get(0)).stringAt("reason").endsWith("'.zip' extension.");
    }

    @DataProvider
    public Object[][] files() {
        return new Object[][] {
                // @formatter:off
                { "conf/config.properties", UpdateManagerImpl.FileType.STATIC },
                { "conf/workflow.json.patch",  UpdateManagerImpl.FileType.PATCH },
                { "bin/launcher.json", UpdateManagerImpl.FileType.CONF },
                { "security/keystore.jceks", UpdateManagerImpl.FileType.IGNORE },
                { "security/realm.properties", UpdateManagerImpl.FileType.IGNORE },
                { "security/truststore", UpdateManagerImpl.FileType.IGNORE },
                { "bundle/HelloWorld-2.0.jar", UpdateManagerImpl.FileType.BUNDLE },
                { "conf/jetty.xml",  UpdateManagerImpl.FileType.STATIC },
                { "update.json",  UpdateManagerImpl.FileType.CONF },
                { "db/mysql/conf/repo.jdbc.json.patch",  UpdateManagerImpl.FileType.PATCH },
                { "db/mysql/conf/repo.jdbc.json",  UpdateManagerImpl.FileType.CONF },
                { "boot.properties", UpdateManagerImpl.FileType.STATIC }  ,
                { "conf/jetty.json",  UpdateManagerImpl.FileType.CONF }
                // @formatter:on
        };
    }

    @Test(dataProvider = "files")
    public void testDetermineFileType(final String fileName, final UpdateManagerImpl.FileType expectedFileType)
            throws Exception {
        UpdateManagerImpl updateManager = newUpdateManager();
        Assertions.assertThat(updateManager.getFileType(filesToBeIgnored, Paths.get(fileName), Paths.get("db", "mysql", "conf")))
                .isEqualTo(expectedFileType);
    }

    @Test
    public void testListAvailableUpdatesBadProperties() throws Exception {
        // this UpdateManagerImpl throws an exception on reading the update config to test
        // listAvailableUpdates' ability to return the proper error
        UpdateManagerImpl updateManager = new UpdateManagerImpl() {
            @Override
            File[] getUpdateFiles() {
                return new File[]{ archiveFile };
            }
            @Override
            JsonValue readUpdateConfig(File file) throws InvalidArchiveUpdateException {
                throw new InvalidArchiveUpdateException("test.zip", "bad properties");
            }
            @Override
            ChecksumFile resolveChecksumFile(Path path) throws UpdateException {
                return mock(ChecksumFile.class);
            }
        };

        // Test when properties file isn't found in the archive.
        JsonValue responseJson = updateManager.listAvailableUpdates();
        logger.info("response json is {}", responseJson.toString());
        // Rejects should be populated as can't read properties of the mocked archiveFile.
        assertThat(responseJson).hasArray("rejects").hasSize(1);
        // Reject reason message is expected to be regarding properties testing.
        assertThat(responseJson.get("rejects").get(0)).stringAt("reason").isEqualTo("bad properties");
    }

    @Test
    public void testListAvailableUpdatesDifferentProducts() throws Exception {
        // Test when update is for different product.
        testConfig.add("origin", object(
                field("product", "OTHER_PRODUCT")
                ));

        UpdateManagerImpl updateManager = newUpdateManager();

        JsonValue responseJson = updateManager.listAvailableUpdates();
        logger.info("response json is {}", responseJson.toString());
        // Rejects should be populated as the update is for a different product.
        assertThat(responseJson).hasArray("rejects").hasSize(1);
        // Reject reason message is expected to be the product mismatch error.
        assertThat(responseJson.get("rejects").get(0)).stringAt("reason").endsWith(UpdateManagerImpl.PRODUCT_NAME);
    }

    @Test
    public void testListAvailableUpdatesDifferentVersion() throws Exception {
        // Test when update is for different version.
        testConfig.add("origin", object(
                field("product", UpdateManagerImpl.PRODUCT_NAME),
                field("version", array("X.X.X"))
                ));

        UpdateManagerImpl updateManager = newUpdateManager();

        JsonValue responseJson = updateManager.listAvailableUpdates();
        logger.info("response json is {}", responseJson.toString());
        // Rejects should be populated as the update is for a different product version.
        assertThat(responseJson).hasArray("rejects").hasSize(1);
        // Reject reason message is expected to be the version mismatch error.
        assertThat(responseJson.get("rejects").get(0)).stringAt("reason").endsWith(ServerConstants.getVersion());
    }

    @Test
    public void testListAvailableUpdatesIsValid() throws Exception {
        // Test when update should be valid.
        testConfig.add("origin", object(
                field("product", UpdateManagerImpl.PRODUCT_NAME),
                field("version", array(ServerConstants.getVersion()))
                ));
        testConfig.add("destination", object(
                field("product", UpdateManagerImpl.PRODUCT_NAME),
                field("version", ServerConstants.getVersion())
                ));
        testConfig.add("update", object(
                field("description", "description"),
                field("resource", "url"),
                field("restartRequired", false)
                ));
        UpdateManagerImpl updateManager = newUpdateManager();

        JsonValue responseJson = updateManager.listAvailableUpdates();
        logger.info("response json is {}", responseJson.toString());
        // Archive should not be rejected.
        assertThat(responseJson).hasArray("rejects").isEmpty();
        // The archive should match our test filename.
        assertThat(responseJson).hasArray("updates").hasSize(1);
        assertThat(responseJson.get("updates").get(0)).stringAt("archive").isEqualTo("test.zip");
    }

    @Test
    public void testListAvailableUpdatesMissingChecksum() throws Exception {
        testConfig.add("origin", object(
                field("product", UpdateManagerImpl.PRODUCT_NAME),
                field("version", array(ServerConstants.getVersion()))
        ));
        // this UpdateManagerImpl throws an exception when extracting the file
        // to simulate a bad checksum in order to test listAvailableUpdates'
        // ability to return the proper error
        UpdateManagerImpl updateManager = new UpdateManagerImpl() {
            @Override
            File[] getUpdateFiles() {
                return new File[]{ archiveFile };
            }
            @Override
            JsonValue readUpdateConfig(File file) throws InvalidArchiveUpdateException {
                return testConfig;
            }
            @Override
            ChecksumFile resolveChecksumFile(Path path) throws UpdateException {
                return mock(ChecksumFile.class);
            }
            @Override
            Path extractFileToDirectory(File zipFile, String fileToExtract) throws UpdateException {
                throw new UpdateException("missing checksum file");
            }
        };

        JsonValue responseJson = updateManager.listAvailableUpdates();
        logger.info("response json is {}", responseJson.toString());
        // Rejects should be populated as checksum file is missing.
        assertThat(responseJson).hasArray("rejects").hasSize(1);
        // The archive should match our test filename.
        assertThat(responseJson.get("rejects").get(0)).stringAt("archive").isEqualTo("test.zip");
        assertThat(responseJson.get("rejects").get(0)).stringAt("reason").isEqualTo("The archive test.zip does not appear to contain a checksums file.");
        assertThat(responseJson.get("rejects").get(0)).stringAt("errorMessage").isEqualTo("missing checksum file");
    }

    @DataProvider
    public Object[][] versions() {
        return new Object[][] {
                // @formatter:off
                { "5.0.0", "5.0.0", true },
                { "5.0.0-1", "5.0.0-1", false },
                { "5.0.1", "5.0.1", false },
                { "5.0.0-RC1", "5.0.0", true },
                { "5.0.0-SNAPSHOT", "5.0.0", true },
                { "5.0.0-RC3-SNAPSHOT", "5.0.0", true },
                { "5.0.0-1-SNAPSHOT", "5.0.0-1", false }
                // @formatter:on
        };
    }

    @Test(dataProvider = "versions")
    public void testGetBaseProductVersion(final String fullVersion, final String baseVersion, boolean unused) {
        UpdateManagerImpl updateManager = new UpdateManagerImpl() {
            @Override
            String getProductVersion() {
                return fullVersion;
            }
        };
        Assertions.assertThat(baseVersion).isEqualTo(updateManager.getBaseProductVersion());
    }

    @Test(dataProvider = "versions")
    public void testArchiveVersionMatch(final String version, final String baseVersion, final boolean shouldMatch)
            throws Exception {
        testConfig.add("origin", object(
                field("product", UpdateManagerImpl.PRODUCT_NAME),
                field("version", array("5.0.0"))
        ));
        testConfig.add("destination", object(
                field("product", UpdateManagerImpl.PRODUCT_NAME),
                field("version", ServerConstants.getVersion())
        ));
        testConfig.add("update", object(
                field("description", "description"),
                field("resource", "url"),
                field("restartRequired", false)
        ));
        UpdateManagerImpl updateManager = new UpdateManagerImpl() {
            @Override
            String getProductVersion() {
                return version;
            }
            @Override
            String getBaseProductVersion() {
                return baseVersion;
            }
        };
        try {
            updateManager.validateCorrectVersion(testConfig, new File("foo"));
            org.assertj.core.api.Assertions.assertThat(shouldMatch).isTrue();
        } catch (InvalidArchiveUpdateException e) {
            org.assertj.core.api.Assertions.assertThat(shouldMatch).isFalse();
        }
    }

    @DataProvider
    public Object[][] actionsTaken() {
        return new Object[][] {
                // @formatter:off
                { "conf/config.properties",         FileState.UNCHANGED, UpdateManagerImpl.UpdateAction.REPLACED },
                { "conf/jetty.xml",                 FileState.UNCHANGED, UpdateManagerImpl.UpdateAction.REPLACED },
                { "update.json",                    FileState.UNCHANGED, UpdateManagerImpl.UpdateAction.REPLACED },
                { "db/mysql/conf/repo.jdbc.json",   FileState.UNCHANGED, UpdateManagerImpl.UpdateAction.REPLACED },
                { "boot.properties",                FileState.UNCHANGED, UpdateManagerImpl.UpdateAction.REPLACED },
                { "bin/launcher.json",              FileState.UNCHANGED, UpdateManagerImpl.UpdateAction.REPLACED },
                { "conf/config.properties",         FileState.DIFFERS, UpdateManagerImpl.UpdateAction.PRESERVED },
                { "conf/jetty.xml",                 FileState.DIFFERS, UpdateManagerImpl.UpdateAction.PRESERVED },
                { "update.json",                    FileState.DIFFERS, UpdateManagerImpl.UpdateAction.PRESERVED },
                { "db/mysql/conf/repo.jdbc.json",   FileState.DIFFERS, UpdateManagerImpl.UpdateAction.PRESERVED },
                { "boot.properties",                FileState.DIFFERS, UpdateManagerImpl.UpdateAction.PRESERVED },
                { "bin/launcher.json",              FileState.DIFFERS, UpdateManagerImpl.UpdateAction.REPLACED }
                // @formatter:on
        };
    }

    @Test(dataProvider = "actionsTaken")
    public void testUpdateStaticFile(final String filePath, final FileState fileState,
            final UpdateManagerImpl.UpdateAction actionTaken) throws Exception {
        final FileStateChecker fileStateChecker = mock(FileStateChecker.class);
        when(fileStateChecker.getCurrentFileState(any(Path.class))).thenReturn(fileState);
        final UpdateLogEntry updateEntry = new UpdateLogEntry();
        final UpdateManagerImpl updateManager = newUpdateManager();
        final Path installDir = IdentityServer.getInstance().getInstallLocation().toPath();

        UpdateManagerImpl.UpdateThread updateThread = updateManager.
                new UpdateThread(updateEntry, mock(Path.class), mock(Archive.class), fileStateChecker,
                installDir, mock(JsonValue.class), mock(Path.class));
        updateThread.updateStaticFile(Paths.get(filePath));

        assertThat(updateEntry.getFiles().get(0)).stringAt("actionTaken").isEqualTo(actionTaken.name());
    }

    @Test
    public void testGetArchiveFile() throws Exception {
        Assertions.assertThat(newUpdateManager().getArchiveFile(createUpdateArchive(), Paths.get("conf/test.txt"))
                .get("contents").asString()).isEqualTo("archived");
    }

    @DataProvider
    public Object[][] pathsOutsideArchive() {
        return new Object[][] {
            { "../outside.txt" },
            { "conf/../../outside.txt" },
            { "../../../../../../../../etc/passwd" },
            { "/etc/passwd" },
        };
    }

    @Test(dataProvider = "pathsOutsideArchive")
    public void testGetArchiveFileRejectsPathsOutsideArchive(String path) throws Exception {
        final Path archive = createUpdateArchive();
        Assertions.assertThatThrownBy(() -> newUpdateManager().getArchiveFile(archive, Paths.get(path)))
                .isInstanceOf(UpdateException.class);
    }

    /** Create an update archive accepted by {@link #newUpdateManager()}, with a file inside and outside openidm/. */
    private Path createUpdateArchive() throws Exception {
        testConfig.add("origin", object(
                field("product", UpdateManagerImpl.PRODUCT_NAME),
                field("version", array(ServerConstants.getVersion()))));
        final Path archive = Files.createTempDirectory("updateManagerImplTest").resolve("update.zip");
        try (OutputStream out = Files.newOutputStream(archive); ZipOutputStream zip = new ZipOutputStream(out)) {
            zip.putNextEntry(new ZipEntry("openidm/conf/test.txt"));
            zip.write("archived".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            // extracted next to the openidm root folder, so "../outside.txt" exists
            zip.putNextEntry(new ZipEntry("outside.txt"));
            zip.write("outside".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return archive;
    }

    @Test
    public void testGetArchivePath() throws Exception {
        Assertions.assertThat(newUpdateManager().getArchivePath("update.zip"))
                .isEqualTo(IdentityServer.getInstance().getInstallLocation().toPath()
                        .resolve("bin/update/update.zip").normalize());
    }

    @DataProvider
    public Object[][] invalidArchiveNames() {
        return new Object[][] {
            { null },
            { "" },
            { "." },
            { ".." },
            { "../update.zip" },
            { "../../../tmp/update.zip" },
            { "subdir/update.zip" },
            { "/tmp/update.zip" },
        };
    }

    @Test(dataProvider = "invalidArchiveNames")
    public void testGetArchivePathRejectsInvalidNames(String archiveName) {
        Assertions.assertThatThrownBy(() -> newUpdateManager().getArchivePath(archiveName))
                .isInstanceOf(UpdateException.class);
    }
}
