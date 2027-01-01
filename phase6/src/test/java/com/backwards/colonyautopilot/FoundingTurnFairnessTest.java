// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FoundingTurnFairnessTest {
    @Test
    void livePaidConstructionReceivesItsDueSupplyTurnWithoutSuppressingTheNextFoodTurn(){
        assertTrue(FoundingTurnFairness.constructionFirst(true,true,true,false,false));
        assertFalse(FoundingTurnFairness.constructionFirst(true,false,true,false,false),
            "The immediately following food-first turn must still run");
    }

    @Test
    void missingOrWithdrawnBuilderBillNeverOverridesFood(){
        assertFalse(FoundingTurnFairness.constructionFirst(true,true,false,false,false));
        assertFalse(FoundingTurnFairness.constructionFirst(false,true,true,false,false));
    }

    @Test
    void urgentFoodOrAnEmergencyRetainsFirstRefusal(){
        assertFalse(FoundingTurnFairness.constructionFirst(true,true,true,true,false));
        assertFalse(FoundingTurnFairness.constructionFirst(true,true,true,false,true));
        assertFalse(FoundingTurnFairness.constructionFirst(true,true,true,true,true));
    }

    @Test
    void noFalseConstructionPriorityAcrossEveryBooleanCombination(){
        for(int mask=0;mask<32;mask++){
            boolean bothDue=(mask&1)!=0,supply=(mask&2)!=0,live=(mask&4)!=0,
                hungry=(mask&8)!=0,emergency=(mask&16)!=0;
            boolean expected=bothDue && supply && live && !hungry && !emergency;
            assertEquals(expected,FoundingTurnFairness.constructionFirst(
                bothDue,supply,live,hungry,emergency),"mask="+mask);
        }
    }
}
