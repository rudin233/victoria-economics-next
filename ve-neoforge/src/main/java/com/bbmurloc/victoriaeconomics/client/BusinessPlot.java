package com.bbmurloc.victoriaeconomics.client;

import com.bbmurloc.victoriaeconomics.server.Plot;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import java.util.function.IntConsumer;
import net.minecraft.client.gui.GuiGraphics;

final class BusinessPlot extends UIElement {
    private final Plot plot;
    private final int w,h;
    private static final int GOLD=0xfff5c865, AQUA=0xff59cfbf;
    BusinessPlot(Plot plot,int width,int height,IntConsumer click) {
        this.plot=plot;
        w=width;
        h=height;
        layout(s->s.width(w).height(h).flexShrink(0));
        addEventListener(UIEvents.CLICK,e->{
            int index=plot.hit(e.x-getPositionX(),e.y-getPositionY(),w,h);
            if(index>=0) click.accept(index);
        });
    }
    private void line(GuiGraphics g,int x,int y,int u,int v,int color) {
        int length=Math.max(1,Math.max(Math.abs(u-x),Math.abs(v-y)));
        for(int i=0;i<=length;i++) {
            int a=x+(u-x)*i/length,b=y+(v-y)*i/length;
            g.fill(a,b,a+2,b+2,color);
        }
    }
    @Override public void drawContents(GUIContext ctx) {
        int x=Math.round(getPositionX()),y=Math.round(getPositionY());
        int hover=plot.hit(ctx.mouseX-x,ctx.mouseY-y,w,h);
        var g=ctx.graphics;
        g.fill(x,y,x+w,y+h,0xff0d2330);
        var values=plot.values();
        var font=ctx.mc.font;
        int n=values.size();
        if(n==0) return;
        if(plot.kind()==Plot.Kind.SHARE) {
            double total=values.getFirst()+values.getLast();
            if(total<=0) return;
            for(int i=-20;i<=20;i++) for(int j=-20;j<=20;j++) {
                if(i*i+j*j>400 || i*i+j*j<145) continue;
                int a=x+26+i,b=y+24+j;
                g.fill(a,b,a+1,b+1,Math.atan2(-i,j)+Math.PI<2*Math.PI*values.getFirst()/total?AQUA:GOLD);
            }
            g.drawString(font,"§b"+plot.labels().getFirst()+"  §6"+plot.labels().getLast(),x+54,y+19,0xffffffff);
            return;
        }
        for(int i=0;i<plot.links().size();i++) {
            var link=plot.links().get(i);
            int a=x+plot.x(link.from(),w),b=y+plot.y(link.from(),h);
            int u=x+plot.x(link.to(),w),v=y+plot.y(link.to(),h);
            line(g,a,b,u,v,hover==n+i?GOLD:AQUA);
            if(link.label().contains("→")) {
                double angle=Math.atan2(v-b,u-a);
                int tipX=(a+3*u)/4,tipY=(b+3*v)/4;
                for(int side:new int[]{-1,1})
                    line(g,tipX,tipY,tipX-(int)(9*Math.cos(angle+side*0.55)),tipY-(int)(9*Math.sin(angle+side*0.55)),GOLD);
            }
            g.drawCenteredString(font,link.label(),(a+u)/2,(b+v)/2-6,0xffffffff);
        }
        for(int i=0;i<n;i++) {
            int a=x+plot.x(i,w),b=y+plot.y(i,h),color=hover==i?GOLD:AQUA;
            switch(plot.kind()) {
                case NETWORK -> {
                    g.fill(a-24,b-9,a+24,b+9,hover==i?0xff795530:0xff356071);
                    g.drawCenteredString(font,plot.labels().get(i),a,b-4,0xffffffff);
                }
                case BAR -> {
                    int dx=Math.max(1,w/n/3);
                    g.fill(a-dx,b,a+dx,y+h-13,i%2==0?AQUA:GOLD);
                    g.drawCenteredString(font,plot.labels().get(i),a,y+h-11,0xffffffff);
                }
                case PRICE -> {
                    if(i>0) line(g,x+plot.x(i-1,w),y+plot.y(i-1,h),a,b,AQUA);
                    g.fill(a-2,b-2,a+2,b+2,color);
                }
                case CHUNKS -> {
                    int dx=w/12-1,dy=h/12-1;
                    g.fill(a-dx,b-dy,a+dx,b+dy,hover==i?GOLD:values.get(i).intValue());
                    g.drawCenteredString(font,plot.labels().get(i),a,b-4,0xffffffff);
                }
                default -> {}
            }
        }
        if(hover>=0 && (plot.kind()==Plot.Kind.PRICE||plot.kind()==Plot.Kind.BAR))
            g.drawString(font,plot.labels().get(hover),x+3,y+2,GOLD);
    }
}
