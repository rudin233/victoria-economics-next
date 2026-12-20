package com.bbmurloc.victoriaeconomics.prototype;

import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static com.bbmurloc.victoriaeconomics.prototype.Scenario.*;
import static com.bbmurloc.victoriaeconomics.prototype.PrototypeRepository.*;

class LabourTest {
    @Test void threeFortyWorkerBidsRotateAcrossOneHundredPlaces() {
        var rates = new Rates(0,15,0,0,15);
        var list = new ArrayList<Company>();
        for (int i=0; i<3; i++) list.add(new Company(Sector.BAKERY,UUID.randomUUID(),"test",
                new Plan(true,260,40,false,""),new Costs(0,0,0,0,0,0),i+1,"B"+i,0));
        var first = new HashSet<Integer>();
        for (int round=1; round<=3; round++)
            first.add(Labour.priority(list,rates,round*PERIOD).getFirst().number);
        assertThat(first).hasSize(3);
        list.getFirst().wage = Wage.LOW;
        list.getLast().wage = Wage.TOP;
        var order = Labour.priority(list,rates,PERIOD);
        assertThat(order.subList(0,100/Sector.BAKERY.workers)).containsExactly(list.getLast(),list.get(1));
    }
}
