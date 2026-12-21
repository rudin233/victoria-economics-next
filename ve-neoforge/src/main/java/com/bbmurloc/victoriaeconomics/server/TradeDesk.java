package com.bbmurloc.victoriaeconomics.server;

import com.bbmurloc.victoriaeconomics.prototype.*;
import com.bbmurloc.victoriaeconomics.prototype.OreTrade.*;
import com.lowdragmc.lowdraglib2.gui.ui.UIElement;
import com.lowdragmc.lowdraglib2.gui.ui.elements.Button;
import java.util.*;
import net.minecraft.network.chat.Component;
import static com.bbmurloc.victoriaeconomics.prototype.Prototype.coins;
import static com.bbmurloc.victoriaeconomics.server.EconomyWindow.*;

final class TradeDesk {
    private final EconomyWindow w;
    private final UUID me;
    private Commerce.Page data;
    private int tab;
    TradeDesk(EconomyWindow w,UUID me) { this.w=w; this.me=me; }
    void reset() { data=null; tab=0; }
    void receive(String value) { data=MultiplayerForm.unpack(value,Commerce.Page.class); }
    private String t(String key) { return tr(key).getString(); }
    private void text(String value) { w.wrap(w.rows,value,"",w.column); }
    private void option(String title,Runnable action) {
        Button b=new Button().setText(Component.literal(title));
        b.layout(s->s.width(w.column).height(18).flexShrink(0));
        b.setOnClick(e->action.run());
        w.rows.addScrollViewChild(b);
    }
    private void action(String title,String code) {
        option(title,()->w.preview("X:"+code,title+" · "+code.substring(code.indexOf(':')+1)+" ×"+w.quantity.getValue()+" @"+w.price.getValue()+" #"+w.reference.getValue()));
    }
    void draw() {
        if(data==null) return;
        String[] tabs={"physical","projects","routes","industry"};
        UIElement bar=row(19);
        w.actions.addChild(bar);
        for(int i=0;i<tabs.length;i++) {
            if(i==3) w.actions.addChild(bar=row(19));
            int selected=i;
            bar.addChild(button(tabs[i],w.column/3,()->{ tab=selected; w.redraw(); }));
        }
        text("§6"+t(tabs[tab])+"  ·  "+data.tick()+" t");
        switch(tab) {
            case 0 -> ore();
            case 1 -> projects();
            case 2 -> routes();
            case 3 -> industry();
        }
    }
    private void ore() {
        text(t("gate")+" · "+data.generation());
        action(t("travel"),"travel");
        var hand=data.hand();
        text(t("oreHelp"));
        text((hand.eligible()?"§a":"§c")+(hand.good().isEmpty()?"—":t(hand.good()))+" ×"+hand.count());
        for(var f:data.firms()) if(!f.mine() && f.district()==0 && f.sector()==Scenario.Sector.MILL)
            option(t("sell")+" #"+f.id()+" "+f.name(),()->{
                w.firm.setText(""+f.id());
                w.preview("X:sell",t("sell")+" #"+f.id()+" ×"+w.quantity.getValue()+" @"+w.price.getValue());
            });
        for(var v:data.deals()) {
            var d=v.deal();
            boolean seller=d.seller().equals(me);
            String suffix=":"+d.id()+":"+d.version();
            text("§6"+d.id()+" v"+d.version()+" · "+t("ore."+d.state()));
            text(d.seller().toString().substring(0,8)+" → #"+d.firm()+" "+t(d.good())+" ×"+d.units()+" @"+coins(d.price())+" = "+coins(d.total()));
            if(d.operation()!=null) text(d.operation().toString());
            if(d.state().ordinal()>State.SIGNED.ordinal()) continue;
            text(t("bothOK")+mark(v.authority())+" "+t("buyerRoom")+mark(v.space())+" "+t("buyerCash")+mark(v.cash()));
            if(seller) text(t("oreHand")+mark(v.hand()));
            if(d.state()==State.OFFER && !me.equals(d.proposer())) {
                action(t("ACCEPT"),"accept"+suffix);
                action(t("COUNTER"),"counter"+suffix);
            }
            if(!seller && d.state()==State.AGREED) action(t("SIGN"),"sign"+suffix);
            if(seller && d.state()==State.SIGNED && v.hand() && v.authority() && v.space() && v.cash())
                action(t("deliverOre"),"deliver"+suffix);
            action(t("END"),"end"+suffix);
        }
    }
    private String mark(boolean ok) { return ok?" §a✓§r":" §c×§r"; }

    private boolean mine(int number) {
        return data.firms().stream().anyMatch(f->f.id()==number&&f.mine());
    }
    private void projects() {
        text(t("projectHelp"));
        action(t("createProject"),"create");
        for(var v:data.projects()) {
            var p=v.project();
            String key=":"+p.id()+":"+p.version();
            boolean active=p.state().equals("OPEN");
            text("§6#"+p.id()+" v"+p.version()+" · "+t("company")+" #"+p.buyer()+mark(p.signed()));
            if(p.units()>0) text(t(p.material())+" "+v.units()+"/"+p.units());
            text(t(Scenario.TOOL)+" "+v.tools()+"/"+p.tools()+" · "+coins(v.cost())+"/"+coins(p.budget()));
            w.rows.addScrollViewChild(w.font.plot(new Plot(Plot.Kind.BAR,List.of(v.units(),(long)p.units(),v.tools(),(long)p.tools()),
                    List.of(""+v.units(),""+p.units(),""+v.tools(),""+p.tools()),List.of()),w.column,44,i->{}));
            text(t("balance19")+" "+coins(p.budget()-v.cost())+" · "+(v.condition().isEmpty()?"✓":t(v.condition())));
            if(active) {
                action(t("offerPack"),"pack"+key);
                if(mine(p.buyer())) {
                    if(v.condition().isEmpty()&&!p.signed()) action(t("buySign"),"approve"+key+":0");
                    action(t("END"),"cancel"+key+":0");
                }
            }
            for(var pack:v.packs()) {
                String suffix=key+":"+pack.seller();
                text((pack.selected()?"§a✓ ":"§7· ")+"#"+pack.seller()+" "+t(pack.good())+" ×"+pack.units()
                        +" = "+coins(pack.total())+mark(pack.signed()));
                if(pack.settlement()!=null) text(pack.settlement().toString());
                if(!active) continue;
                if(mine(p.buyer())) action(t("togglePack"),"select"+suffix);
                if(mine(pack.seller())) {
                    action(t("withdraw"),"drop"+suffix);
                    if(pack.selected()&&!pack.signed()&&v.condition().isEmpty()) action(t("soldSign"),"pledge"+suffix);
                }
            }
        }
    }

    private int focus=-1;
    private void routes() {
        var links=data.network().stream().map(e->new Plot.Link(e.a(),e.b(),e.free()+"/"+e.capacity())).toList();
        var labels=List.of(t("zone0"),t("zone1"),t("zone2"));
        w.rows.addScrollViewChild(w.font.plot(new Plot(Plot.Kind.NETWORK,List.of(0L,0L,0L),labels,links),
                w.column,114,i->{ focus=i; w.redraw(); }));
        text(t("routeHelp"));
        for(int i=0;i<3;i++) {
            var edge=data.network().get(i);
            text((focus==i+3?"§e":"")+labels.get(edge.a())+" ↔ "+labels.get(edge.b())+"  "+edge.free()+"/"+edge.capacity());
        }
        for(boolean via:List.of(false,true)) {
            String name=via?"via":"direct";
            option(t(name),()->{
                try {
                    long count=Long.parseLong(w.quantity.getValue());
                    w.preview("X:"+name,t(name)+" #"+w.reference.getValue()+" → #"+w.firm.getValue()+" ×"+count
                            +" "+t("fee20")+" "+coins(Math.multiplyExact(count,via?6:3))+" @≤"+w.price.getValue());
                } catch(RuntimeException invalid) { w.redraw(); }
            });
        }
        for(var f:data.firms()) if(focus<0 || focus>=3 || focus==f.district())
            text("#"+f.id()+" "+f.name()+" R"+f.district()+" "+t(f.sector().good)+" ×"+f.available()+" @"+coins(f.price()));
    }

    private int district,selectedFirm;
    private void industry() {
        for(int i=0;i<3;i++) {
            int zone=i;
            option(t("zone"+i),()->{ district=zone; selectedFirm=0; w.redraw(); });
        }
        var board=data.districts().get(district);
        text("§6"+t("zone"+district)+" · "+t("window21"));
        for(String good:List.of(Scenario.WHEAT,Scenario.BREAD,Scenario.ORE,Scenario.COAL,Scenario.INGOT,Scenario.TOOL)) {
            long balance=board.balance(good);
            text(t(good)+"  "+(balance<0?"§c":"§a+")+balance);
        }
        var nodes=board.nodes();
        if(nodes.isEmpty()) return;
        var a=nodes.stream().filter(n->n.firm()==selectedFirm).findFirst().orElse(nodes.getFirst());
        var visible=new ArrayList<Industry.Node>();
        visible.add(a);
        nodes.stream().filter(b->b!=a&&(a.output().equals(b.input())||a.input().equals(b.output())))
                .limit(5).forEach(visible::add);
        var links=new ArrayList<Plot.Link>();
        for(int i=1;i<visible.size();i++) {
            var b=visible.get(i);
            boolean selling=a.output().equals(b.input());
            var from=selling?a:b;
            var to=selling?b:a;
            if(from.supply()>0&&to.demand()>0) links.add(new Plot.Link(selling?0:i,selling?i:0,
                    from.supply()+"→"+to.demand()));
        }
        w.rows.addScrollViewChild(w.font.plot(new Plot(Plot.Kind.NETWORK,Collections.nCopies(visible.size(),0L),
                visible.stream().map(v->"#"+v.firm()).toList(),links),w.column,140,i->{
                    if(i<visible.size()) { selectedFirm=visible.get(i).firm(); w.redraw(); }
                }));
        text(t("guide21"));
        text("§6#"+a.firm()+" v"+a.version()+"  "+flow(a));
        if(mine(a.firm())) {
            String key=":"+a.firm()+":"+a.version();
            action(t("plan21"),"plan"+key);
            if(a.output().equals(Scenario.INGOT)) action(t("fuel21"),"fuel"+key);
            action(t("withdraw"),"erase"+key);
        }
        for(var f:data.firms()) if(f.district()==district) {
            var b=board.node(f.id());
            option((f.mine()?"★ ":"")+"#"+f.id()+" "+f.name(),()->{ selectedFirm=f.id(); w.redraw(); });
            text(flow(b));
            text(t("actual21")+" "+f.available()+" @"+coins(f.price())+" / "+f.made());
            if(!mine(a.firm())||b.firm()==a.firm()) continue;
            boolean sell=a.output().equals(b.input())&&a.supply()>0&&b.demand()>0;
            if(!sell&&!(b.output().equals(a.input())&&b.supply()>0&&a.demand()>0)) continue;
            int seller=sell?a.firm():b.firm(),buyer=sell?b.firm():a.firm();
            var l=board.links().stream().filter(e->e.seller()==seller&&e.buyer()==buyer).findFirst().orElse(null);
            String key=":"+a.firm()+":"+b.firm()+":"+a.version()+":"+b.version()+":"+(l==null?0:l.version());
            text("#"+seller+" → #"+buyer+" "+(l==null?"":t(l.state())));
            if(l==null||l.state().equals("disconnect21")||l.state().equals("decline")) action(t("invite"),"invite"+key);
            else {
                if(l.state().equals("invite")&&l.partner()==a.firm()) {
                    action(t("cooperate"),"cooperate"+key);
                    action(t("decline"),"decline"+key);
                }
                action(t("disconnect21"),"disconnect21"+key);
            }
        }
    }
    private String flow(Industry.Node n) {
        return "↑ "+t(n.output())+" ×"+n.supply()+(n.input().isEmpty()?"":"   ↓ "+t(n.input())+" ×"+n.demand());
    }
}
