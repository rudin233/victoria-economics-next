package com.bbmurloc.victoriaeconomics.persistence;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PersistenceClasspathTest {
    @Test
    void persistenceRunsWithoutGameOrModLoaderClasses() {
        ClassLoader classLoader = getClass().getClassLoader();

        assertThat(classLoader.getResource("net/minecraft/server/MinecraftServer.class")).isNull();
        assertThat(classLoader.getResource("net/neoforged/fml/common/Mod.class")).isNull();
        assertThat(classLoader.getResource("com/bbmurloc/victoriaeconomics/VictoriaEconomics.class")).isNull();
    }
}
