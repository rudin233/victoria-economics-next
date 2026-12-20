package com.bbmurloc.victoriaeconomics.client;

import com.bbmurloc.victoriaeconomics.prototype.HexBoard;
import com.bbmurloc.victoriaeconomics.prototype.HexBoard.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.event.UIEvents;
import com.lowdragmc.lowdraglib2.gui.ui.rendering.GUIContext;
import java.util.*;
import java.util.function.Consumer;
import net.minecraft.client.gui.GuiGraphics;

/** Pointy-top axial projection. A dashed span passes over the middle cell without a junction. */
final class ResearchCanvas extends UIElement {
    private final HexBoard board;
    private final UUID me;
    private final Set<Cell> highlights;
    private final Cell selected;
    private final double pitch;

    ResearchCanvas(HexBoard board, UUID me, Set<Cell> highlights, Cell selected,
                   int width, int height, Consumer<Cell> click) {
        this.board = board;
        this.me = me;
        this.highlights = highlights;
        this.selected = selected;
        pitch = Math.min(width/9.2,height/8.3);
        layout(s -> s.width(width).height(height).flexShrink(0));
        addEventListener(UIEvents.CLICK, event -> {
            for (Cell cell : board.tiles().keySet()) {
                double dx = Math.abs(event.x - x(cell)), dy = Math.abs(event.y - y(cell));
                if (dx <= pitch/2 && dx + Math.sqrt(3)*dy <= pitch) {
                    click.accept(cell);
                    return;
                }
            }
        });
    }

    private int x(Cell c) { return Math.round(getPositionX()+getSizeWidth()/2) + (int)Math.round(pitch*(c.q()+c.r()*0.5)); }
    private int y(Cell c) { return Math.round(getPositionY()+getSizeHeight()/2) + (int)Math.round(pitch*c.r()*Math.sqrt(3)/2); }
    private int ink(UUID player) {
        if (me.equals(player)) return 0xffffdc66;
        return switch (Math.floorMod(player.hashCode(),4)) {
            case 0 -> 0xff7dfbff;
            case 1 -> 0xffff93da;
            case 2 -> 0xffbdffa3;
            default -> 0xffd6adff;
        };
    }

    @Override public void drawContents(GUIContext ctx) {
        GuiGraphics g = ctx.graphics;
        board.tiles().forEach((c,t) -> {
            int color = switch (t) {
                case RED -> 0xff943e49;
                case GREEN -> 0xff23705c;
                case BLUE -> 0xff335e93;
                case ROCK -> 0xff080e16;
                case CENTER -> 0xffad7622;
                case GOAL -> board.closed().contains(c) ? 0xff684c91 : 0xff747e88;
            };
            int x = x(c), y = y(c);
            int radius = (int)(pitch/Math.sqrt(3));
            UUID owner = board.owner(c);
            int border = c.equals(selected) ? 0xffffffff : highlights.contains(c) ? 0xff61ffad
                    : owner == null ? 0xff142331 : ink(owner);
            for (int i=-radius; i<=radius; i++) {
                int half = (int)Math.min(pitch/2-0.5,pitch-Math.sqrt(3)*Math.abs(i));
                g.fill(x-half,y+i,x+half+1,y+i+1,border);
                if (half>1 && Math.abs(i)<radius-1) g.fill(x-half+1,y+i,x+half,y+i+1,color);
            }
            String mark = switch (t) {
                case RED -> "R"; case GREEN -> "G"; case BLUE -> "B";
                case CENTER -> "+"; case ROCK -> "X"; case GOAL -> board.closed().contains(c) ? "*" : "?";
            };
            g.drawCenteredString(ctx.mc.font,mark,x,y-4,0xffecf2fa);
        });
        for (Edge e : board.edges()) {
            double dx = Math.cos(e.direction()*Math.PI/3), dy = Math.sin(e.direction()*Math.PI/3);
            int color = ink(e.player());
            int end = (int)(e.arrow().length()*pitch - pitch*0.25);
            for (int i=(int)(pitch*0.25); i<=end; i++) {
                if (e.arrow().length()==2 && Math.abs(i-pitch)<pitch*0.43 && i%4>=2) continue;
                dot(g,e,dx,dy,i,0,color);
            }
            for (int i=1;i<=3;i++) {
                dot(g,e,dx,dy,end-i,i*0.8,color);
                dot(g,e,dx,dy,end-i,-i*0.8,color);
            }
        }
    }

    private void dot(GuiGraphics g, Edge edge, double dx, double dy, int along, double across, int color) {
        int x = x(edge.from()) + (int)Math.round(dx*along-dy*(across+1.5));
        int y = y(edge.from()) + (int)Math.round(dy*along+dx*(across+1.5));
        g.fill(x,y,x+2,y+2,color);
    }
}
