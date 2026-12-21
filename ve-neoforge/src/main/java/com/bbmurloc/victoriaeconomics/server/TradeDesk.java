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
        option(title,()->{
            String[] args=code.split(":");
            String target=args.length>1?" #"+args[1]:"";
            String input=switch(args[0]) {
                case "create" -> " #"+w.firm.getValue()+" ×"+w.quantity.getValue()+" + "+w.reference.getValue()+" ≤"+w.price.getValue();
                case "pack" -> " ← #"+w.firm.getValue()+" ×"+w.quantity.getValue()+" = "+w.price.getValue();
                case "plan","fuel" -> " ↑"+w.quantity.getValue()+" ↓"+w.reference.getValue();
                case "invite","decline","cooperate","disconnect21" -> " ↔ #"+args[2];
                case "select","pledge","drop" -> " ← #"+args[3];
                case "counter" -> " ×"+w.quantity.getValue()+" @"+w.price.getValue();
                case "deliver","sign","accept" -> data.deals().stream().map(View::deal)
                        .filter(d->d.id()==Long.parseLong(args[1]))
                        .map(d->" "+t(d.good())+" ×"+d.units()+" = "+coins(d.total())).findFirst().orElseThrow();
                default -> "";
            };
            w.preview("X:"+code,title+target+input);
        });
    }
    void draw() {
        if(data==null) return;
        String[] tabs={"physical","projects","routes","industry","city"};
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
            case 4 -> city();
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
        text(t("barKey"));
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
        text(t("freightScope"));
        for(int i=0;i<3;i++) {
            var edge=data.network().get(i);
            text((focus==i+3?"§e":"")+labels.get(edge.a())+" ↔ "+labels.get(edge.b())+"  "+edge.free()+"/"+edge.capacity());
        }
        for(boolean via:List.of(false,true)) {
            String name=via?"via":"direct";
            option(t(name),()->{
                try {
                    long count=Long.parseLong(w.quantity.getValue());
                    var seller=data.firms().stream().filter(f->f.id()==Integer.parseInt(w.reference.getValue())).findFirst().orElseThrow();
                    var buyer=data.firms().stream().filter(f->f.id()==Integer.parseInt(w.firm.getValue())&&f.mine()).findFirst().orElseThrow();
                    if(seller.sector()==Scenario.Sector.WORKS||count<=0) throw new IllegalArgumentException();
                    long free=Freight.free(Freight.path(seller.district(),buyer.district(),via,data.network()));
                    long fee=Math.multiplyExact(count,via?6:3);
                    long total=Math.addExact(fee,Math.multiplyExact(count,seller.price()));
                    w.preview("X:"+name+":"+seller.price(),t(name)+" #"+seller.id()+" → #"+buyer.id()+" "+t(seller.sector().good)
                            +" ×"+count+"/"+free+" "+t("fee20")+" "+coins(fee)+" = "+coins(total)
                            +" · "+(data.tick()+(via?40:20))+" t");
                } catch(IllegalArgumentException|NoSuchElementException|ArithmeticException invalid) { w.notice(tr("routeTerms")); }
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

    private int cell=6,corner=-1;
    private String coords(int i) { return "["+City.x(i)+","+City.z(i)+"]"; }
    private void land(String op,String detail) {
        int end=corner<0?cell:corner;
        String command="X:city:"+op+":"+data.city().revision()+":"+cell+":"+end+":"+data.city().lots().get(cell).price();
        option(t(op),()->w.preview(command,t(op)+" "+coords(cell)+" "+(switch(op) {
            case "bind" -> coords(end)+" → #"+w.firm.getValue();
            case "landOffer" -> w.reference.getValue()+" @"+w.price.getValue();
            case "road" -> t("roadLoss");
            default -> detail;
        })));
    }
    private void city() {
        var map=data.city();
        text(t("loc22")+" "+data.position());
        var colors=new ArrayList<Long>();
        var codes=new ArrayList<String>();
        for(var l:map.lots()) {
            String code=l.road()?(map.roads().contains(l.id())?"R":"?"):
                    l.space()!=0?"B":l.owner()==null?"$":me.equals(l.owner())?"M":"P";
            int color=switch(code) {
                case "R" -> 0xff267578;
                case "M" -> 0xff2b6392;
                case "$" -> 0xff3d5941;
                case "B" -> 0xff805775;
                default -> 0xff48494c;
            };
            colors.add(Integer.toUnsignedLong(cell==l.id()?0xffac6929:corner==l.id()?0xff8f462a:color));
            codes.add(code+(map.frontage().contains(l.id())?"+":""));
        }
        int size=Math.min(204,w.column)/6*6;
        w.rows.addScrollViewChild(w.font.plot(new Plot(Plot.Kind.CHUNKS,colors,codes,List.of()),size,size,
                i->{ cell=i; w.redraw(); }));
        text(t("legend22"));
        var l=map.lots().get(cell);
        text("§6"+coords(cell)+" "+codes.get(cell)+"  x "+City.x(cell)*16+"…"+(City.x(cell)*16+15)
                +"  z "+City.z(cell)*16+"…"+(City.z(cell)*16+15));
        text((l.owner()==null?t("public22"):l.owner().toString().substring(0,8))+" v"+l.version()
                +(l.space()!=0?" → #"+l.firm()+" / "+l.space():""));
        if(!map.enabled()) { text(t("landConflict")); return; }
        if(l.road()) return;
        if(l.owner()==null) {
            text(t("claim")+" "+coins(City.PRICE));
            land("claim",coins(City.PRICE));
            return;
        }
        if(l.target()!=null) {
            text("→ "+l.target().toString().substring(0,8)+" @"+coins(l.price()));
            if(me.equals(l.target())) land("landAccept",coins(l.price()));
            land("landReject","");
        }
        if(!me.equals(l.owner())) return;
        if(l.space()!=0) { land("unbind","#"+l.firm()); return; }
        text(t("offer22"));
        land("landOffer","");
        if(l.target()!=null) return;
        option(t("anchor22")+" "+(corner<0?"—":coords(corner)),()->{ corner=corner==cell?-1:cell; w.redraw(); });
        land("bind","");
        text("§c"+t("roadLoss"));
        land("road","");
    }
}
