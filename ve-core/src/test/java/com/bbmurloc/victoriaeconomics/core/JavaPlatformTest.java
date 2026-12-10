package com.bbmurloc.victoriaeconomics.core;

import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class JavaPlatformTest {
    @Test
    void testsRunOnJava21() {
        assertThat(Runtime.version().feature()).isEqualTo(21);
    }

    @Property(tries = 64)
    void uuidStringRoundTripPreservesBothHalves(@ForAll long high, @ForAll long low) {
        UUID id = new UUID(high, low);
        UUID restored = UUID.fromString(id.toString());

        assertThat(restored.getMostSignificantBits()).isEqualTo(high);
        assertThat(restored.getLeastSignificantBits()).isEqualTo(low);
    }
}
