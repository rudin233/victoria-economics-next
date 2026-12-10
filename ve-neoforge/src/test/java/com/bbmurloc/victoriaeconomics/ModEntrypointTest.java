package com.bbmurloc.victoriaeconomics;

import net.neoforged.fml.common.Mod;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class ModEntrypointTest {
    @Test
    void declaresTheVictoriaEconomicsModId() {
        assertThat(VictoriaEconomics.class.getAnnotation(Mod.class))
                .isNotNull()
                .extracting(Mod::value)
                .isEqualTo("victoria_economics");
    }

    @Test
    void canConstructTheEntrypointInAPlainJvm() {
        assertThatCode(VictoriaEconomics::new).doesNotThrowAnyException();
    }
}
