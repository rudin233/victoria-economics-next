package com.bbmurloc.victoriaeconomics.prototype;

import com.bbmurloc.victoriaeconomics.prototype.HexBoard.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static com.bbmurloc.victoriaeconomics.prototype.HexBoard.CENTER;
import static com.bbmurloc.victoriaeconomics.prototype.HexBoard.Arrow.*;
import static com.bbmurloc.victoriaeconomics.prototype.HexBoard.Tile.*;
import static org.assertj.core.api.Assertions.assertThat;

class HexBoardTest {
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID();
    final Cell east = CENTER.step(0,1), far = CENTER.step(0,2);
    final Map<Cell,Tile> tiles = new HashMap<>();

    HexBoardTest() {
        HexBoard.generate(12,3).keySet().forEach(c -> tiles.put(c, RED));
        tiles.put(CENTER,Tile.CENTER);
    }

    HexBoard board(Edge... edges) { return new HexBoard(1,tiles,List.of(edges),Set.of()); }

    @Test void reproducibleDisjointRoutesIncludingRebuilds() {
        for (int goals=1;goals<=3;goals++) for (int seed=0;seed<100;seed++) {
            var map = HexBoard.generate(seed,goals);
            assertThat(map).hasSize(61).isEqualTo(HexBoard.generate(seed,goals));
            assertThat(Collections.frequency(map.values(),GOAL)).isEqualTo(goals);
            assertThat(Collections.frequency(map.values(),ROCK)).isEqualTo(6);
            if (goals==3) for (Tile color : List.of(RED,GREEN,BLUE))
                assertThat(Collections.frequency(map.values(),color)).isEqualTo(17);
            Set<Cell> used = new HashSet<>();
            for (Cell c : map.keySet()) {
                assertThat(c.distance()).isBetween(0,4);
                if (c.distance()==1) assertThat(map.get(c)).isNotEqualTo(ROCK);
                if (map.get(c)!=GOAL) continue;
                int n=c.distance();
                assertThat(n).isBetween(3,4);
                for (int i=1;i<n;i++) {
                    Cell via = new Cell(c.q()*i/n,c.r()*i/n);
                    assertThat(map.get(via)).isIn(RED,GREEN,BLUE);
                    assertThat(used.add(via)).isTrue();
                }
            }
        }
    }

    @Test void allRotationsAndLengthsRespectColorsAndBounds() {
        for (Arrow arrow : Arrow.values()) for (int d=0;d<6;d++) {
            Edge first = new Edge(1,a,CENTER,arrow,d);
            assertThat(board().legal(first)).isTrue();
            assertThat(first.to().distance()).isEqualTo(arrow.length());
            assertThat(board(first).legal(first)).isFalse();
            assertThat(board(first).legal(new Edge(2,a,first.to(),arrow,d))).isEqualTo(arrow.color()==RED);
            assertThat(board(first).legal(new Edge(2,a,first.to(),arrow,(d+3)%6))).isFalse();
        }
        Edge e = new Edge(1,a,CENTER,R2,0), f = new Edge(2,a,far,R2,0);
        assertThat(board(e,f).legal(new Edge(3,a,f.to(),R1,0))).isFalse();
        for (Tile t : List.of(ROCK,GOAL)) {
            tiles.put(east,t);
            assertThat(board().legal(e)).isFalse();
            assertThat(board().legal(new Edge(1,a,CENTER,R1,0))).isEqualTo(t==GOAL);
        }
    }

    @Test void crossingInEitherOrderDoesNotCreateConnectivity() {
        Edge over = new Edge(1,a,CENTER,G2,0), under = new Edge(2,b,CENTER,B1,0);
        assertThat(board(over).legal(under)).isTrue();
        assertThat(board(under).legal(over)).isTrue();
        assertThat(board(over).owner(east)).isNull();
        assertThat(board(over).legal(new Edge(3,a,east,R1,1))).isFalse();
        assertThat(board(over,under).legal(new Edge(3,b,far,R1,1))).isFalse();
        assertThat(board(over,under).legal(new Edge(3,a,far,R1,3))).isFalse();
        assertThat(board(under).legal(new Edge(3,b,east,R2,3))).isTrue();
        assertThat(board(over,under).removable(a,1)).isTrue();
    }

    @Test void branchesCyclesAndWithdrawalUseDirectedReachability() {
        Edge first = new Edge(1,a,CENTER,R1,0), branch = new Edge(2,a,east,R1,1);
        Edge next = new Edge(3,a,east,R1,0), back = new Edge(4,a,far,R1,3);
        assertThat(board(first,branch).legal(next)).isTrue();
        assertThat(board(first,branch,next).legal(back)).isTrue();
        var network = board(first,branch,next,back);
        assertThat(network.removable(a,1)).isFalse();
        assertThat(network.removable(a,3)).isFalse();
        assertThat(network.removable(a,4)).isTrue();
        assertThat(network.removable(b,4)).isFalse();
        assertThat(network.path(back)).containsExactly(1L,3L,4L);
    }
}
