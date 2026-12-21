package com.bbmurloc.victoriaeconomics.server;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

class PlotTest {
    @Test void hitCoordinatesAndEmptyRange() {
        var net=new Plot(Plot.Kind.NETWORK,List.of(0L,0L,0L),List.of("a","b","c"),List.of(new Plot.Link(1,2,"free")));
        assertThat(net.hit(net.x(0,240),net.y(0,120),240,120)).isZero();
        assertThat(net.hit(120,net.y(1,120),240,120)).isEqualTo(3);
        assertThat(net.ratio(0)).isZero();
        assertThat(new Plot(Plot.Kind.PRICE,List.of(),List.of(),List.of()).hit(0,0,100,50)).isNegative();
    }
}
