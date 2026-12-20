package com.bbmurloc.victoriaeconomics.prototype;

import java.util.*;

/** Public geometry only. Long edges have exactly two vertices. */
public record HexBoard(long version, Map<Cell, Tile> tiles, List<Edge> edges, Set<Cell> closed) {
    public enum Tile { RED, GREEN, BLUE, CENTER, ROCK, GOAL }
    public enum Arrow {
        R1, R2, G1, G2, B1, B2;
        public int length() { return ordinal() % 2 + 1; }
        public Tile color() { return Tile.values()[ordinal() / 2]; }
    }
    public record Cell(int q, int r) {
        public int distance() { return Math.max(Math.abs(q + r), Math.max(Math.abs(q), Math.abs(r))); }
        public Cell step(int direction, int n) {
            Cell d = DIRECTIONS.get(direction);
            return new Cell(q + n * d.q, r + n * d.r);
        }
        public int code() { return (q + 4) * 9 + r + 4; }
        public static Cell decode(int code) {
            if (code < 0 || code > 80) throw new IllegalArgumentException("badEdge");
            return new Cell(code / 9 - 4, code % 9 - 4);
        }
    }
    public record Edge(long id, UUID player, Cell from, Arrow arrow, int direction) {
        public Cell to() { return from.step(direction, arrow.length()); }
    }
    public static final Cell CENTER = new Cell(0, 0);
    public static final List<Cell> DIRECTIONS = List.of(new Cell(1,0), new Cell(0,1), new Cell(-1,1),
            new Cell(-1,0), new Cell(0,-1), new Cell(1,-1));

    public HexBoard {
        tiles = Map.copyOf(tiles);
        edges = List.copyOf(edges);
        closed = Set.copyOf(closed);
    }

    /** Construct disjoint one-step witnesses before sampling rocks. No rejection loop or fallback needed. */
    public static Map<Cell, Tile> generate(long seed, int goals) {
        if (goals < 1 || goals > 3) throw new IllegalArgumentException("goals");
        Random rng = new Random(seed);
        var cells = new ArrayList<Cell>();
        for (int i = 0; i < 81; i++) if (Cell.decode(i).distance() <= 4) cells.add(Cell.decode(i));
        var tiles = new HashMap<Cell, Tile>();
        tiles.put(CENTER, Tile.CENTER);
        var protectedCells = new HashSet<Cell>();
        var directions = new ArrayList<>(List.of(0,1,2,3,4,5));
        Collections.shuffle(directions, rng);
        for (int d : directions.subList(0, goals)) {
            int length = 3 + rng.nextInt(2);
            for (int i = 1; i < length; i++) {
                if (!protectedCells.add(CENTER.step(d, i))) throw new IllegalStateException("Overlapping paths");
            }
            tiles.put(CENTER.step(d, length), Tile.GOAL);
        }
        Collections.shuffle(cells, rng);
        cells.stream().filter(c -> c.distance() > 1 && !protectedCells.contains(c) && !tiles.containsKey(c))
                .limit(6).forEach(c -> tiles.put(c, Tile.ROCK));
        int i = 0;
        for (Cell cell : cells) if (!tiles.containsKey(cell)) tiles.put(cell, Tile.values()[i++ % 3]);
        for (Cell c : protectedCells) if (tiles.get(c).ordinal() >= 3) throw new IllegalStateException("Blocked path");
        return Map.copyOf(tiles);
    }

    public UUID owner(Cell c) {
        return edges.stream().filter(e -> e.to().equals(c)).map(Edge::player).findFirst().orElse(null);
    }

    public boolean legal(Edge edge) {
        if (edge.direction < 0 || edge.direction >= 6 || !tiles.containsKey(edge.from)) return false;
        if (!CENTER.equals(edge.from) && (tiles.get(edge.from) != edge.arrow.color()
                || !reachable(edge.player, -1).containsKey(edge.from))) return false;
        if (edge.arrow.length() == 2) {
            Tile via = tiles.get(edge.from.step(edge.direction, 1));
            if (via == null || via == Tile.ROCK || via == Tile.GOAL) return false;
        }
        Cell to = edge.to();
        if (!tiles.containsKey(to) || to.equals(CENTER) || tiles.get(to) == Tile.ROCK || closed.contains(to)) return false;
        return edges.stream().noneMatch(e -> e.to().equals(to)
                && (!e.player.equals(edge.player) || e.from.equals(edge.from)));
    }

    private Map<Cell, Edge> reachable(UUID player, long omit) {
        var result = new HashMap<Cell, Edge>();
        var queue = new ArrayDeque<Cell>();
        queue.add(CENTER);
        while (!queue.isEmpty()) {
            Cell from = queue.remove();
            for (Edge e : edges) if (e.id != omit && e.player.equals(player) && e.from.equals(from)
                    && result.putIfAbsent(e.to(), e) == null) queue.add(e.to());
        }
        return result;
    }

    public boolean removable(UUID player, long id) {
        var reached = reachable(player, id);
        boolean found = false;
        for (Edge e : edges) if (e.player.equals(player)) {
            if (e.id == id) found = true;
            else if (!e.from.equals(CENTER) && !reached.containsKey(e.from)) return false;
        }
        return found;
    }

    List<Long> path(Edge last) {
        var parent = reachable(last.player, -1);
        var path = new ArrayList<Long>();
        for (Edge e = last; e != null; e = parent.get(e.from)) path.add(e.id);
        return List.copyOf(path.reversed());
    }
}
