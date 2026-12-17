package com.bbmurloc.victoriaeconomics.territory;

import java.util.UUID;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class TerritoryValuesTest {
    @Property
    void coordinatesDoNotIdentifyPositionsAcrossInstances(@ForAll int x, @ForAll int y, @ForAll int z) {
        UUID first = new UUID(0, 1);
        UUID second = new UUID(0, 2);
        assertThat(new SpatialPosition(first, x, y, z)).isEqualTo(new SpatialPosition(first, x, y, z));
        assertThat(new SpatialPosition(first, x, y, z)).isNotEqualTo(new SpatialPosition(second, x, y, z));
        assertThat(new SpatialReference(first, "same")).isNotEqualTo(new SpatialReference(second, "same"));
    }

    @Test
    void regionConversionKeepsIdentityAndSpaceKind() {
        UUID id = UUID.randomUUID();
        var city = new EconomicRegion(id, EconomicRegion.Type.CITY);
        var rural = city.convertTo(EconomicRegion.Type.RURAL);
        var colony = new EconomicRegion(id, EconomicRegion.Type.COLONY);
        assertThat(rural).isEqualTo(new EconomicRegion(id, EconomicRegion.Type.RURAL));
        assertThat(rural.convertTo(EconomicRegion.Type.CITY)).isEqualTo(city);
        assertThatIllegalArgumentException().isThrownBy(() -> city.convertTo(EconomicRegion.Type.COLONY));
        assertThatIllegalArgumentException().isThrownBy(() -> colony.convertTo(EconomicRegion.Type.RURAL));
    }

    @Test
    void onlyColonySpacesCarryGenerationReferences() {
        UUID id = UUID.randomUUID();
        UUID generation = UUID.randomUUID();
        assertThatIllegalArgumentException().isThrownBy(
                () -> new SpatialInstance(id, SpatialInstance.Kind.COLONY, null));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new SpatialInstance(id, SpatialInstance.Kind.OVERWORLD, generation));
        assertThat(new SpatialInstance(id, SpatialInstance.Kind.COLONY, generation).generationId()).isEqualTo(generation);
    }

    @Test
    void referencesAndAdministrativeIdentityRejectInvalidValues() {
        UUID id = UUID.randomUUID();
        assertThatIllegalArgumentException().isThrownBy(() -> new SpatialReference(id, " "));
        assertThatIllegalArgumentException().isThrownBy(() -> new SpatialReference(id, "a\0b"));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new AdministrativeRegion(id, id, new SpatialReference(id, "area")));
    }
}
