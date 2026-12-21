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
        option(title,()->w.preview("X:"+code,title+" #"+w.firm.getValue()+" ×"+w.quantity.getValue()+" @"+w.price.getValue()));
    }
    void draw() {
        if(data==null) return;
        String[] tabs={"physical"};
        UIElement bar=row(19);
        w.actions.addChild(bar);
        for(int i=0;i<tabs.length;i++) {
            int selected=i;
            bar.addChild(button(tabs[i],w.column/tabs.length,()->{ tab=selected; w.redraw(); }));
        }
        text("§6"+t(tabs[tab])+"  ·  "+data.tick()+" t");
        switch(tab) {
            case 0 -> ore();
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
}
