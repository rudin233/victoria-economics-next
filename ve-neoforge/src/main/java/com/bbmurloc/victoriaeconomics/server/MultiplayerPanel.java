package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.HexBoard.*;
import com.bbmurloc.victoriaeconomics.prototype.Negotiations.*;
import com.bbmurloc.victoriaeconomics.prototype.Research.Method;
import com.bbmurloc.victoriaeconomics.server.MultiplayerForm.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import java.util.*;
import static com.bbmurloc.victoriaeconomics.server.EconomyWindow.*;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.coins;

/** Small screens use the same drill-down pages as the wide menu. Only a confirmed draft submits a write. */
final class MultiplayerPanel {
    private final EconomyWindow w;
    private Snapshot data;
    private long before = Long.MAX_VALUE;
    private long selected;
    private int tab;
    private Arrow arrow = Arrow.R1;
    private Cell origin;
    private Cell inspect;
    private boolean creating;

    MultiplayerPanel(EconomyWindow window) { w = window; }
    String read(int page) { return page == 8 ? "T:read:" + before : "R:read"; }
    void reset() {
        data = null;
        selected = tab = 0;
        before = Long.MAX_VALUE;
        origin = inspect = null;
        creating = false;
    }

    void receive(String json) {
        Snapshot next = MultiplayerForm.decode(json);
        if (next.research() != null && data != null && data.research() != null
                && data.research().map().version() != next.research().map().version()) origin = null;
        before = next.before();
        data = next;
    }

    void done() {
        if (creating && !data.quotes().isEmpty()) selected = data.quotes().getFirst().quote().id();
        creating = false;
    }

    private String label(String key) { return tr(key).getString(); }
    private void text(String value) { w.wrap(w.rows,value,"",w.column); }
    private void heading(String key) { text("§6" + label(key)); }
    private UIElement line() {
        var row = row(19);
        w.rows.addScrollViewChild(row);
        return row;
    }
    private Button option(String value, int width, Runnable click) {
        var b = new Button().setText(net.minecraft.network.chat.Component.literal(value));
        b.layout(s -> s.width(width).height(18));
        b.setOnClick(e -> click.run());
        return b;
    }
    private void check(String key, boolean pass) { text((pass ? "§a+ " : "§c– ") + label(key)); }
    private String who(UUID player) { return player.equals(data.me()) ? label("self") : player.toString().substring(0,8); }
    private String firm(int number) {
        return "#" + number + " " + data.firms().stream().filter(f -> f.number()==number)
                .map(Firm::name).findFirst().orElse("");
    }

    void draw(int page) {
        if (data == null) return;
        if (page == 8) table();
        else {
            var bar = row(19);
            w.actions.addChild(bar);
            String[] tabs = {"hex","packs","recipes"};
            for (int i=0;i<3;i++) {
                int index = i;
                bar.addChild(option((i==tab?"§6":"")+label(tabs[i]),w.column/3,() -> { tab=index; w.redraw(); }));
            }
            switch (tab) {
                case 0 -> map();
                case 1 -> packs();
                case 2 -> recipes();
            }
        }
    }

    private void table() {
        var item = data.quotes().stream().filter(v -> v.quote().id()==selected).findFirst();
        if (item.isPresent()) { detail(item.get()); return; }
        if (creating) { draft(); return; }
        line().addChild(button("physical",w.column,w::commerce));
        heading("talks");
        for (var view : data.quotes()) {
            var q = view.quote();
            String title = (q.proposer().equals(data.me())?"↑ ":"↓ ") + q.id() + "   #" + q.seller().number()
                    + " → #" + q.buyer().number() + "   " + label(q.state().name());
            line().addChild(option(title,w.column,() -> { selected=q.id(); w.redraw(); }));
        }
        var bar = row(19);
        w.actions.addChild(bar);
        bar.addChild(button("newQuote",w.column/3,() -> { creating=true; w.redraw(); }));
        if (before != Long.MAX_VALUE) bar.addChild(button("latest",w.column/3,() -> { before=Long.MAX_VALUE; w.refresh(); }));
        if (data.quotes().size()==16) bar.addChild(button("older",w.column/3,() -> {
            before=data.quotes().getLast().quote().id(); w.refresh();
        }));
        text(label("inbox"));
    }

    private void draft() {
        text(label("quoteHelp"));
        for (Firm f : data.firms()) if (f.mine()) {
            heading(f.sector().name());
            text(firm(f.number()) + " · R" + f.district());
            for (Firm other : data.firms()) {
                if (other.mine() || other.district()!=f.district()) continue;
                boolean sell = other.sector().needs(f.sector().good);
                if (!sell && !f.sector().needs(other.sector().good)) continue;
                String op = sell?"sell":"buy";
                String title = label(op) + " " + label((sell?f:other).sector().good) + " · " + firm(other.number());
                line().addChild(option(title,w.column,() -> {
                    w.firm.setText(""+f.number());
                    w.reference.setText(""+other.number());
                    w.preview("T:"+op,"#"+f.number()+" "+title+" ×"+w.quantity.getValue()+" @"+w.price.getValue());
                }));
            }
        }
        w.actions.addChild(button("BACK",68,() -> { creating=false; w.redraw(); }));
    }

    private void detail(Negotiations.View view) {
        Quote q = view.quote();
        Check c = view.check();
        text("§6"+q.id()+" · v"+q.version()+" · "+label(q.state().name())+" · "+who(q.proposer()));
        text(firm(q.seller().number())+" → "+firm(q.buyer().number()));
        text(label(q.good())+" ×"+q.units()+" @"+coins(q.price())+" = §6"+coins(q.total()));
        var bar = row(19);
        w.actions.addChild(bar);
        int width = w.column/4;
        bar.addChild(button("BACK",width,() -> { selected=0; w.redraw(); }));
        if (q.settlement()!=null) text("§a"+q.settlement());
        if (!q.open()) return;
        check("bothOK",c.authority());
        check("termsOK",c.terms());
        check("sellerStock",c.stock());
        check("buyerCash",c.funds());
        check("buyerRoom",c.space());
        check("AGREED",q.state()==State.AGREED);
        check("soldSign",q.sold());
        check("buySign",q.bought());
        var ops = new ArrayList<Reply>();
        if (c.authority() && !data.me().equals(q.proposer())) {
            if (q.state()==State.OFFERED) ops.add(Reply.ACCEPT);
            ops.add(Reply.COUNTER);
            text(label("counterHelp"));
        }
        if (c.ready() && q.state()==State.AGREED && !q.signed(data.me())) ops.add(Reply.SIGN);
        ops.add(Reply.END);
        for (var op : ops) bar.addChild(button(op.name(),width,() ->
                w.preview("T:"+op+":"+q.id()+":"+q.version()+":"+before,
                        label(op.name())+" "+q.id()+" v"+q.version()+(op==Reply.COUNTER?
                                " ×"+w.quantity.getValue()+" @"+w.price.getValue():" · "+coins(q.total())))));
    }

    private void map() {
        var r = data.research();
        var map = r.map();
        var allowed = new HashSet<Cell>();
        if (!r.complete() && r.arrows().getOrDefault(arrow,0)>0) {
            for (Cell from : map.tiles().keySet()) {
                if (origin!=null && !origin.equals(from)) continue;
                for (int d=0;d<6;d++) {
                    Edge e = new Edge(0,data.me(),from,arrow,d);
                    if (map.legal(e)) allowed.add(origin==null?from:e.to());
                }
            }
        }
        int h = Math.min(w.viewport-2, (int)(w.column*0.9));
        w.rows.addScrollViewChild(w.font.board(map,data.me(),allowed,origin==null?inspect:origin,w.column,h,cell -> {
            inspect = cell;
            if (origin!=null && allowed.contains(cell)) {
                for (int d=0;d<6;d++) if (origin.step(d,arrow.length()).equals(cell)) {
                    String action = "R:place:"+map.version()+":"+origin.code()+":"+arrow+":"+d;
                    w.preview(action,arrow+"  "+coords(origin)+" → "+coords(cell));
                    return;
                }
            }
            origin = origin==null && allowed.contains(cell) ? cell : null;
            w.redraw();
        }));
        if (r.complete()) heading("complete");
        if (!r.complete()) text(label(origin==null?"chooseStart":"chooseEnd"));
        if (inspect!=null) {
            UUID owner = map.owner(inspect);
            text(coords(inspect)+" · "+label(map.tiles().get(inspect).name())+" "+(owner==null?"":who(owner)));
            for (Edge e : map.edges()) if (e.from().equals(inspect) || e.to().equals(inspect)) {
                text(who(e.player())+" "+e.arrow()+" "+coords(e.from())+" → "+coords(e.to()));
                if (!r.complete() && map.removable(data.me(),e.id()))
                    line().addChild(button("removeEdge",w.column,() ->
                            w.preview("R:remove:"+map.version()+":"+e.id()+":confirmed",label("noRefund")+" #"+e.id())));
            }
        }
        text(label("mapHelp"));
        var inventory = row(19);
        w.actions.addChild(inventory);
        for (Arrow a : Arrow.values()) inventory.addChild(option((a==arrow?"§e":"")+a+"·"+r.arrows().getOrDefault(a,0),
                w.column/6,() -> { arrow=a; origin=null; w.redraw(); }));
    }

    private String coords(Cell cell) { return "("+cell.q()+","+cell.r()+")"; }

    private void packs() {
        var sale = data.research().auction();
        text(label("wallet")+" "+coins(data.cash()));
        if (sale.sale()==0) heading(data.research().complete()?"complete":"wait");
        else {
            text("§6#"+sale.sale()+" · "+label("round")+" "+sale.round()+"/3 · "+(sale.due()-data.tick())+" t");
            for (int i=0;i<2;i++) {
                String terms = ":"+sale.sale()+":"+sale.round()+":"+i;
                String name = (i==0?"A":"B")+"  "+sale.packs().subList(3*i,3*i+3);
                text(name+"   "+label("reserved")+" "+coins(sale.mine().get(i)));
                var bar = line();
                bar.addChild(button("packBid",w.column/2,() -> w.preview("R:bid"+terms,name+" @"+w.price.getValue())));
                if (sale.mine().get(i)>0) bar.addChild(button("withdraw",w.column/2,() ->
                        w.preview("R:withdraw"+terms,label("withdraw")+" "+name)));
            }
        }
        text(label("auctionHelp"));
        heading("revealed");
        for (var b : sale.publicBids()) text("#"+b.sale()+" · "+b.round()+(b.lot()==0?"A ":"B ")
                +who(b.player())+" "+coins(b.amount())+(b.paid()>0?" §a→ "+coins(b.paid()):""));
    }

    private void recipes() {
        text(label("recipeHelp"));
        for (Method method : Method.values()) {
            heading("recipe."+method);
            text(method.wheat+" + "+method.workers+" → "+method.bread);
            var d = data.research().discoveries().stream().filter(x -> x.method()==method).findFirst().orElse(null);
            if (d==null && method!=Method.STANDARD) { text(label("unknown")); continue; }
            boolean open = d==null || d.expires()<=data.tick();
            if (d!=null) text(coords(d.goal())+" · "+who(d.player())+" · "+(open?label("publicUse"):
                    (d.expires()-data.tick())+" t "+(d.firm()==0?"":firm(d.firm()))));
            for (var f : data.firms()) {
                boolean use = open || d.firm()==f.number();
                if (!use && !(d.firm()==0 && d.player().equals(data.me()))) continue;
                String op = use?"use":"assign";
                String title = label(op)+" "+firm(f.number());
                if (f.method()==method) text("§a✓ "+firm(f.number()));
                else line().addChild(option(title,w.column,() -> {
                    w.firm.setText(""+f.number());
                    w.preview("R:"+op+":"+method,title+" · "+label("recipe."+method));
                }));
            }
        }
    }
}
