package com.bbmurloc.victoriaeconomics.architecture;

import com.bbmurloc.victoriaeconomics.VictoriaEconomics;
import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.common.Mod;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ModuleArchitectureTest {
    private static final DescribedPredicate<JavaClass> GAME_TYPES =
            resideInAnyPackage("net.minecraft..", "com.mojang..", "net.neoforged..");
    private static final DescribedPredicate<JavaClass> CORE_ADAPTER_TYPES =
            resideInAnyPackage("com.simibubi.create..", "de.z0rdak..", "com.lowdragmc.lowdraglib2..", "org.sqlite..", "java.sql..");

    @Test
    void coreBoundaryAcceptsPureJavaAndRejectsPlatformAndAdapterDependencies() {
        ClassFileImporter importer = new ClassFileImporter();
        ArchRule rule = coreBoundary(importer.importClasses(PersistenceFixture.class, VictoriaEconomics.class));

        assertThatCode(() -> rule.check(importer.importClasses(CoreFixture.class))).doesNotThrowAnyException();
        assertThatThrownBy(() -> rule.check(importer.importClasses(ForbiddenCoreFixture.class)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(ResourceLocation.class.getName())
                .hasMessageContaining(Mod.class.getName())
                .hasMessageContaining(PersistenceFixture.class.getName())
                .hasMessageContaining(VictoriaEconomics.class.getName());
    }

    @Test
    void persistenceBoundaryAcceptsCoreAndRejectsGameAndPlatformDependencies() {
        ClassFileImporter importer = new ClassFileImporter();
        ArchRule rule = persistenceBoundary(importer.importClasses(VictoriaEconomics.class));

        assertThatCode(() -> rule.check(importer.importClasses(PersistenceFixture.class))).doesNotThrowAnyException();
        assertThatThrownBy(() -> rule.check(importer.importClasses(ForbiddenPersistenceFixture.class)))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(ResourceLocation.class.getName())
                .hasMessageContaining(Mod.class.getName())
                .hasMessageContaining(VictoriaEconomics.class.getName());
    }

    @Test
    void productionBytecodeFollowsModuleBoundaries() {
        JavaClasses core = productionClasses("core");
        JavaClasses persistence = productionClasses("persistence");
        assumeFalse(core.isEmpty() && persistence.isEmpty(), "Core and persistence have no production classes yet");

        JavaClasses neoforge = productionClasses("neoforge");
        if (!core.isEmpty()) {
            coreBoundary(persistence, neoforge).check(core);
        }
        if (!persistence.isEmpty()) {
            persistenceBoundary(neoforge).check(persistence);
        }
    }

    private static ArchRule coreBoundary(JavaClasses... downstreamModules) {
        return noClasses().should().dependOnClassesThat(
                GAME_TYPES.or(CORE_ADAPTER_TYPES).or(typesIn(downstreamModules)));
    }

    @Test
    void productionM1DomainsMaintainDependencyDirection() {
        JavaClasses core = productionClasses("core");
        rejects(core, "actor", "accounting", "goods", "inventory", "settlement", "item");
        rejects(core, "accounting", "goods", "inventory", "settlement", "item");
        rejects(core, "goods", "actor", "accounting", "inventory", "settlement", "item");
        rejects(core, "inventory", "accounting", "settlement", "item");
        rejects(core, "settlement", "item", "market");
        rejects(core, "item", "accounting", "settlement");
    }

    private static void rejects(JavaClasses classes, String source, String... prohibited) {
        String base = "com.bbmurloc.victoriaeconomics.";
        String[] targets = java.util.Arrays.stream(prohibited).map(domain -> base + domain + "..").toArray(String[]::new);
        noClasses().that().resideInAPackage(base + source + "..").should()
                .dependOnClassesThat(resideInAnyPackage(targets)).check(classes);
    }

    private static ArchRule persistenceBoundary(JavaClasses neoforge) {
        return noClasses().should().dependOnClassesThat(GAME_TYPES.or(typesIn(neoforge)));
    }

    private static DescribedPredicate<JavaClass> typesIn(JavaClasses... modules) {
        Set<String> names = new HashSet<>();
        for (JavaClasses module : modules) {
            module.forEach(type -> names.add(type.getName()));
        }
        return DescribedPredicate.describe("belong to a downstream module", type -> names.contains(type.getName()));
    }

    private static JavaClasses productionClasses(String module) {
        Path classes = Path.of(System.getProperty("ve.architecture." + module));
        ClassFileImporter importer = new ClassFileImporter();
        return Files.isDirectory(classes) ? importer.importPath(classes) : importer.importClasses();
    }

    private record CoreFixture(String value) {}

    private record PersistenceFixture(CoreFixture core) {}

    private record ForbiddenCoreFixture(
            ResourceLocation resource, Mod modLoaderType, PersistenceFixture persistence, VictoriaEconomics neoforge) {}

    private record ForbiddenPersistenceFixture(ResourceLocation resource, Mod modLoaderType, VictoriaEconomics neoforge) {}
}
