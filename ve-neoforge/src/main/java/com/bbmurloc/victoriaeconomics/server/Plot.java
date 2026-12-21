package com.bbmurloc.victoriaeconomics.server;

import java.util.*;

public record Plot(Kind kind,List<Long> values,List<String> labels,List<Link> links) {
    public enum Kind { BAR, SHARE, PRICE, NETWORK, CHUNKS }
    public record Link(int from,int to,String label) {}
    public Plot {
        values=List.copyOf(values);
        labels=List.copyOf(labels);
        links=List.copyOf(links);
        if(values.size()>64 || labels.size()!=values.size() || values.stream().anyMatch(v->v<0))
            throw new IllegalArgumentException("Plot range");
    }
    public int x(int i,int w) {
        return switch(kind) {
            case NETWORK -> (int)(w/2+Math.sin(i*2*Math.PI/values.size())*(w/2-30));
            case CHUNKS -> (i%6*2+1)*w/12;
            default -> (2*i+1)*w/(2*values.size());
        };
    }
    public int y(int i,int h) {
        return switch(kind) {
            case NETWORK -> (int)(h/2-Math.cos(i*2*Math.PI/values.size())*(h/2-19));
            case CHUNKS -> (i/6*2+1)*h/12;
            default -> h-13-(int)((h-24)*ratio(i));
        };
    }
    public double ratio(int i) {
        return values.get(i)/(double)Math.max(1,Collections.max(values));
    }
    public int hit(double x,double y,int w,int h) {
        if(x<0||x>=w||y<0||y>=h||values.isEmpty()) return -1;
        if(kind==Kind.CHUNKS) return (int)(y*6/h)*6+(int)(x*6/w);
        if(kind!=Kind.NETWORK) return (int)(x*values.size()/w);
        for(int i=0;i<values.size();i++) if(Math.abs(x-x(i,w))<=24 && Math.abs(y-y(i,h))<=9) return i;
        for(int i=0;i<links.size();i++) {
            var e=links.get(i);
            double a=x(e.from,w),b=y(e.from,h),dx=x(e.to,w)-a,dy=y(e.to,h)-b;
            double t=((x-a)*dx+(y-b)*dy)/(dx*dx+dy*dy);
            if(t>=0 && t<=1 && Math.hypot(x-a-t*dx,y-b-t*dy)<6) return values.size()+i;
        }
        return -1;
    }
}
