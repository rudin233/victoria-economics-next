package com.bbmurloc.victoriaeconomics;

import com.bbmurloc.victoriaeconomics.persistence.sqlite.SqliteDatabase;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Driver;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.ServiceLoader;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class SqlitePackagingTest {
    @TempDir
    Path directory;

    @Test
    void packagedLibrariesLoadTheDriverWithNativeResourcesOnTheModulePath() throws Exception {
        var modules = new ArrayList<String>();
        Path driver = null;
        try (var release = new ZipFile(System.getProperty("ve.releaseJar"))) {
            var nested = release.stream().filter(entry -> entry.getName().startsWith("META-INF/jarjar/")
                    && entry.getName().endsWith(".jar")).toList();
            assertThat(nested).hasSize(3);
            for (var library : nested) {
                var target = directory.resolve(Path.of(library.getName()).getFileName());
                try (var input = release.getInputStream(library)) {
                    Files.copy(input, target);
                }
                modules.add(target.toString());
                if (target.getFileName().toString().startsWith("sqlite-jdbc-")) {
                    driver = target;
                }
            }
        }
        assertThat(driver).isRegularFile();
        try (var jdbc = new ZipFile(driver.toFile())) {
            assertThat(jdbc.stream().map(entry -> entry.getName())).contains(
                    "META-INF/services/java.sql.Driver",
                    "META-INF/versions/9/module-info.class",
                    "META-INF/maven/org.xerial/sqlite-jdbc/LICENSE",
                    "org/sqlite/native/Windows/x86_64/sqlitejdbc.dll",
                    "org/sqlite/native/Linux/x86_64/libsqlitejdbc.so");
        }

        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        String testClasses = Path.of(getClass().getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        Path output = directory.resolve("packaged-probe.log");
        var process = new ProcessBuilder(java, "--module-path", String.join(File.pathSeparator, modules),
                "--add-modules", "ALL-MODULE-PATH", "-cp", testClasses,
                Probe.class.getName(), directory.resolve("packaged.sqlite").toString())
                .redirectErrorStream(true).redirectOutput(output.toFile()).start();
        try {
            assertThat(process.waitFor(30, TimeUnit.SECONDS)).isTrue();
            assertThat(process.exitValue()).withFailMessage(Files.readString(output)).isZero();
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly().waitFor(5, TimeUnit.SECONDS);
            }
        }
    }

    public static final class Probe {
        public static void main(String[] args) throws Exception {
            boolean namedDriver = ServiceLoader.load(Driver.class).stream()
                    .anyMatch(provider -> "org.xerial.sqlitejdbc".equals(provider.type().getModule().getName()));
            if (!namedDriver) {
                throw new IllegalStateException("SQLite driver missing from the module layer");
            }
            Path path = Path.of(args[0]);
            try (var database = SqliteDatabase.open(path)) {
                if (!database.submit(() -> database.inTransaction(() -> "committed")).get().equals("committed")) {
                    throw new IllegalStateException("Packaged SQLite transaction did not commit");
                }
            }
            try (var connection = DriverManager.getConnection("jdbc:sqlite:" + path.toUri().toASCIIString());
                    var statement = connection.createStatement();
                    var rows = statement.executeQuery("SELECT count(*) FROM ve_schema_identity")) {
                if (!rows.next() || rows.getInt(1) != 1) {
                    throw new IllegalStateException("Packaged schema identity is missing");
                }
            }
        }
    }
}
