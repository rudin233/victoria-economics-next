package com.bbmurloc.victoriaeconomics.prototype;

import java.util.*;

public final class Freight {
    private Freight() {}
    public record Edge(int a,int b,int capacity,long used) {
        public long free() { return capacity-used; }
        boolean joins(int from,int to) { return a==Math.min(from,to) && b==Math.max(from,to); }
    }
    public interface Port {
        long used(int edge);
        void route(UUID shipment,int edge);
    }
    public static List<Edge> network(Port store) {
        return List.of(new Edge(0,1,100,store.used(1)),new Edge(0,2,80,store.used(2)),new Edge(1,2,60,store.used(3)));
    }
    public static List<Edge> path(int from,int to,boolean via,List<Edge> network) {
        if(from==to || from<0 || from>2 || to<0 || to>2) throw new IllegalArgumentException("routeFull");
        return network.stream().filter(e->e.joins(from,to)!=via).toList();
    }
    public static long free(List<Edge> route) {
        return route.stream().mapToLong(Edge::free).min().orElseThrow();
    }
}
