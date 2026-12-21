package com.bbmurloc.victoriaeconomics.prototype;

import java.util.*;

/** Connected floor columns in a stone dimension. Every branch is carved from an existing junction. */
public record Cavern(Map<Point,Floor> cells) {
    public enum Floor { STONE, GUIDE, CAMP, IRON, COAL }
    public record Point(int x,int z) {
        public int depth() { return Math.max(Math.abs(x),Math.abs(z)); }
    }
    public static Cavern plan(long seed,int layout) {
        var rng=new Random(seed);
        Map<Point,Floor> cells=new LinkedHashMap<>();
        for (int d=0;d<(layout==0?1:4);d++) {
            int length=layout==0?108:48;
            for(int i=0;i<=length;i++) {
                carve(cells,d,i,0,i%16==0?5:1);
                if(i>0 && i%16==0) {
                    int side=rng.nextBoolean()?1:-1;
                    int n=rng.nextInt(8,16);
                    for(int j=0;j<=n;j++) carve(cells,d,i,j*side,j==n?4:1);
                }
                if(layout==2 && i<=32) carve(cells,d,32-i,i,2);
            }
        }
        carve(cells,0,0,0,6);
        cells.replaceAll((p,v)->{
            if(p.depth()<=6) return Floor.CAMP;
            if((p.x==0 || p.z==0) && p.depth()%6==0) return Floor.GUIDE;
            if(rng.nextInt(p.depth()<24?65:18)==0) return rng.nextBoolean()?Floor.IRON:Floor.COAL;
            return v;
        });
        return new Cavern(Collections.unmodifiableMap(cells));
    }
    private static void carve(Map<Point,Floor> cells,int d,int x,int z,int radius) {
        for(int i=0;i<d;i++) { int swap=x; x=-z; z=swap; }
        for(int a=-radius;a<=radius;a++) for(int b=-radius;b<=radius;b++)
            cells.put(new Point(x+a,z+b),Floor.STONE);
    }

    public static int wave(int players,int live) {
        return players==0?0:Math.max(0,Math.min(3+2*players,12-live));
    }

    public static boolean canRotate(int generation,int expected,boolean ready,Set<UUID> visitors,int present) {
        return ready && generation==expected && visitors.isEmpty() && present==0;
    }
}
