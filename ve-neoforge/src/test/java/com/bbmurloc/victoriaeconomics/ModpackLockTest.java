package com.bbmurloc.victoriaeconomics;

import com.google.gson.Gson;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.maven.artifact.versioning.DefaultArtifactVersion;
import org.apache.maven.artifact.versioning.VersionRange;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModpackLockTest {
    private static final Set<String> FINANCE = Set.of("foundation", "stable");

    private record Manifest(String minecraft, String neoforge, int java, List<ModFile> files) {}

    private record ModFile(String file, String version, String stage, Set<String> sides, String sha512,
                           String url, String license, Map<String, String> mods, List<List<String>> dependencies) {}

    @Test
    void verifiesBothSidesOfEachLockedProfile() throws Exception {
        Manifest stable = read("stable");
        Manifest experiments = read("experiments");
        assertThat(stable.minecraft()).isEqualTo("1.21.1");
        assertThat(stable.neoforge()).isEqualTo("21.1.268");
        assertThat(stable.java()).isEqualTo(21);
        assertThat(experiments.minecraft()).isEqualTo(stable.minecraft());
        assertThat(experiments.neoforge()).isEqualTo(stable.neoforge());
        assertThat(experiments.java()).isEqualTo(stable.java());
        assertThat(stable.files()).extracting(ModFile::stage).containsOnly("foundation", "industry", "stable");
        assertThat(experiments.files()).extracting(ModFile::stage).containsOnly("vehicles", "openmap");
        assertThat(stable.files()).hasSize(8);
        assertThat(experiments.files()).hasSize(3);
        var files = new ArrayList<>(stable.files());
        files.addAll(experiments.files());
        assertThat(files).extracting(ModFile::file).doesNotHaveDuplicates();

        for (var stages : List.of(Set.of(), Set.of("foundation"), FINANCE, Set.of("foundation", "industry"),
                Set.of("foundation", "industry", "stable"), Set.of("foundation", "industry", "vehicles"),
                Set.of("foundation", "industry", "openmap"))) {
            for (var side : List.of("client", "server")) {
                var selected = files.stream().filter(f -> stages.contains(f.stage()) && f.sides().contains(side)).toList();
                Map<String, String> installed = new HashMap<>(Map.of("minecraft", stable.minecraft(), "neoforge", stable.neoforge()));
                for (ModFile mod : selected) {
                    assertThat(mod.sha512()).matches("[0-9a-f]{128}");
                    assertThat(mod.url()).startsWith("https://cdn.modrinth.com/data/");
                    assertThat(mod.license()).isNotBlank();
                    mod.mods().forEach((id, version) -> {
                        assertThat(installed.putIfAbsent(id, version)).as("duplicate mod %s", id).isNull();
                    });
                }
                assertThat(installed).doesNotContainKeys("economycore", "economy_core");
                if (stages.equals(FINANCE)) {
                    assertThat(installed).containsEntry("ldlib2", "2.2.48");
                    if (side.equals("client")) {
                        assertThat(selected).hasSize(1);
                        assertThat(installed).containsOnlyKeys("minecraft", "neoforge", "ldlib2");
                    } else {
                        assertThat(selected).hasSize(4);
                        assertThat(installed).containsOnlyKeys("minecraft", "neoforge", "ldlib2",
                                "yawp", "forgeconfigapiport", "squaremap", "cloud");
                        assertThat(installed).containsEntry("yawp", "0.6.3-beta4")
                                .containsEntry("forgeconfigapiport", "21.1.6")
                                .containsEntry("squaremap", "1.3.2");
                    }
                }
                if (side.equals("server")) {
                    assertThat(installed).doesNotContainKeys("jei", "mezz_config");
                } else {
                    assertThat(installed).doesNotContainKeys("yawp", "squaremap");
                }
                for (ModFile mod : selected) {
                    for (List<String> dependency : mod.dependencies()) {
                        String target = dependency.get(1);
                        String type = dependency.get(2);
                        String range = dependency.get(3);
                        if (!List.of("both", side).contains(dependency.get(4))) {
                            continue;
                        }
                        String version = installed.get(target);
                        String context = mod.file() + " -> " + target + " " + range + " on " + stages + "/" + side;
                        if (type.equals("required")) {
                            assertThat(version).as(context).isNotNull();
                        }
                        if (version != null && !type.equals("discouraged")) {
                            assertThat(supports(target, version, range)).as(context).isEqualTo(!type.equals("incompatible"));
                        }
                    }
                }
            }
        }
    }

    private static boolean supports(String mod, String version, String spec) throws Exception {
        if (spec.equals("*")) {
            return true;
        }
        VersionRange range = VersionRange.createFromVersionSpec(spec);
        if (range.containsVersion(new DefaultArtifactVersion(version))) {
            return true;
        }
        // FML 4.0.45's VersionSupportMatrix adds these fallbacks on Minecraft 1.21.1.
        String fallback = switch (mod) {
            case "minecraft" -> "1.21";
            case "neoforge" -> "21.0.166";
            default -> null;
        };
        return fallback != null && range.containsVersion(new DefaultArtifactVersion(fallback));
    }

    private static Manifest read(String lock) throws Exception {
        Path path = Path.of(System.getProperty("ve.modpackLocks"), lock + ".json");
        try (var input = Files.newBufferedReader(path)) {
            return new Gson().fromJson(input, Manifest.class);
        }
    }
}
