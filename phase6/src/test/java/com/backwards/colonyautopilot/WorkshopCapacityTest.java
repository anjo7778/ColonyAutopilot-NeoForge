// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;
import java.util.List;
import static com.backwards.colonyautopilot.WorkshopCapacity.*;
import static org.junit.jupiter.api.Assertions.*;

class WorkshopCapacityTest
{
    private static ProductionMonitoring.Window output(final long at, final int windows)
    {
        return new ProductionMonitoring.Window(at, 20 + windows * 6, List.of(1), 0, windows, 6, 1200);
    }

    private static Pressure window(Pressure pressure, final long begin, final int productive)
    {
        for(int tick=0;tick<1200;tick+=200) { pressure=sample(pressure,output(begin,productive-1),begin+tick,true,true); }
        return sample(pressure,output(begin+1200,productive),begin+1200,true,true);
    }

    private static Review review(final String hold, final boolean busy, final Pressure pressure)
    {
        return new Review(BlockPos.ZERO,output(pressure.windowAt(),2),pressure,new Inspection(hold,busy,1,List.of()));
    }

    @Test void processingGrowthRequiresRepeatedFundedBusyWindowsAndStopsAtInputStarvation()
    {
        final var first=window(null,0,1);
        assertEquals(1,first.productiveWindows());
        final var full=new Options(false,false,1,false,true);
        assertEquals(Action.NONE,decide(review(null,true,first),full));
        final var second=window(first,1200,2);
        assertEquals(2,second.productiveWindows());
        assertEquals(Action.EXPAND,decide(review(null,true,second),full));
        final var missing=sample(second,output(2400,2),2600,false,true);
        assertEquals(0,missing.productiveWindows());
        assertEquals(Action.RESTORE,decide(review("missing inputs",true,missing),full));
        assertEquals(Action.RESTORE,decide(review("awaiting native delivery",true,second),full));
    }

    @Test void compatibleSeatsAndPendingWorkTakePrecedenceOverConstruction()
    {
        final var ready=review(null,true,window(window(null,0,1),1200,2));
        assertEquals(Action.STAFF,decide(ready,new Options(false,true,1,true,true)));
        assertEquals(Action.WAIT,decide(ready,new Options(true,false,1,true,true)));
        assertEquals(Action.WAIT,decide(ready,new Options(false,false,0,true,true)));
        assertEquals(Action.UPGRADE,decide(ready,new Options(false,false,1,true,true)));
        assertEquals(Action.EXPAND,decide(ready,new Options(false,false,1,false,true)));
        assertEquals(Action.WAIT,decide(ready,new Options(false,false,1,false,false)));
        assertEquals(Action.NONE,decide(review(null,false,ready.pressure()),new Options(false,false,1,true,true)));
    }

    @Test void idleOutputWindowsReassignmentAndStaleObservationCannotJustifyExpansion()
    {
        var pressure=window(window(null,0,1),1200,2);
        final var steady=output(2400,2);
        for(int tick=2600;tick<3600;tick+=200) { pressure=sample(pressure,steady,tick,true,false); }
        pressure=sample(pressure,output(3600,3),3600,true,false);
        assertEquals(0,pressure.productiveWindows());
        final var before=window(window(null,0,1),1200,2);
        assertEquals(0,sample(before,output(3600,3),3600,true,true).productiveWindows(),"An unobserved gap is not busy time");
        final var reassigned=ProductionMonitoring.sample(steady,2600,40,List.of(2),500);
        assertEquals(0,sample(before,reassigned,2600,true,true).productiveWindows());
        final var noOutput=new ProductionMonitoring.Window(3600,32,List.of(1),1,0,0,1200);
        assertEquals(0,sample(before,noOutput,2600,true,true).productiveWindows());
    }

    @Test void anIndependentProcessingActionIsNotStarvedByAnEarlierSupplyHold()
    {
        final var held=new AdaptiveDevelopment.Goal("kitchen","Restore meals","missing ingredients",75,List.of());
        final var action=new AdaptiveDevelopment.Goal("smith","Provide tool capacity","funded busy workers",71,
          List.of(new AdaptiveDevelopment.Target(net.minecraft.resources.ResourceLocation.parse("minecolonies:blockhutblacksmith"),2,0)));
        assertEquals(List.of(action),preferExecutable(List.of(held,action)));
        assertEquals(List.of(held),preferExecutable(List.of(held)));
        assertTrue(preferExecutable(List.of()).isEmpty());
    }

    @Test void fundedCapacityFeedbackCanRequestLaborAgainAfterAnEarlierGrowthCycle()
    {
        final var noAdult = new Options(false, false, 0, false, true);
        final var first = window(null, 0, 1);
        assertFalse(needsWorker(review(null, true, first), noAdult, false));
        var pressure = window(first, 1200, 2);
        var busy = review(null, true, pressure);
        for (int decision = 0; decision < 4; decision++)
        {
            assertEquals(Action.WAIT, decide(busy, noAdult), "Construction still waits for an actual worker");
            assertTrue(needsWorker(busy, noAdult, false));
            assertTrue(housing(1, 0, 0, 0, 0, true).needsBed(), "A full employed workforce can prepare its next paid home");
        }
        assertFalse(housing(1, 0, 0, 1, 1, true).needsBed(), "Keep the one admitted housing project");
        assertFalse(housing(1, 0, 1, 0, 0, true).needsBed(), "A completed free bed covers the request");
        assertFalse(housing(1, 1, 0, 0, 0, true).needsBed(), "An existing child or idle adult covers future labor");
        assertFalse(needsWorker(busy, new Options(false, false, 1, false, true), false));
        assertEquals(Action.EXPAND, decide(busy, new Options(false, false, 1, false, true)));
        assertFalse(needsWorker(busy, new Options(true, false, 0, false, true), false), "The committed workplace owns its next staffing step");

        // A real quiet interval resets pressure; a later funded backlog must establish fresh evidence.
        pressure = sample(pressure, output(2400, 2), 2600, false, false);
        assertFalse(needsWorker(review("no pending paid tasks", false, pressure), noAdult, false));
        assertFalse(housing(0, 0, 0, 0, 0, true).needsBed(), "Employment alone is not an endless population target");
        pressure = window(null, 3000, 1);
        assertFalse(needsWorker(review(null, true, pressure), noAdult, false));
        busy = review(null, true, window(pressure, 4200, 2));
        assertTrue(needsWorker(busy, noAdult, false), "A later service bottleneck must not stop at the first growth cycle");
        assertTrue(housing(1, 0, 0, 0, 0, true).needsBed());
    }

    @Test void extraSeatsRequireLaborOnlyWhenCurrentInputsAndNativeCapacityPermitIt()
    {
        final var ready = review(null, true, window(window(null, 0, 1), 1200, 2));
        final var seat = new Options(false, true, 0, false, false);
        assertEquals(Action.STAFF, decide(ready, seat));
        assertTrue(needsWorker(ready, seat, false), "An admitted empty extra seat still needs a real next worker");
        assertFalse(needsWorker(ready, seat, true), "A compatible existing idle worker is already capacity");
        assertFalse(needsWorker(ready, new Options(false, false, 0, false, false), false), "No permitted seat or construction route means no growth commitment");
        assertFalse(needsWorker(ready, new Options(true, true, 0, true, true), false));
        assertFalse(needsWorker(review("protected or manual workplace", true, ready.pressure()), seat, false));
        assertFalse(needsWorker(review("missing paid inputs or native delivery", true, ready.pressure()), seat, false));
        assertFalse(needsWorker(review(null, false, ready.pressure()), seat, false));
        assertFalse(housing(1, 0, 0, 0, 0, false).needsBed(), "A processing need cannot raise the native research/server population cap");
    }

    @Test void realLaborAtTheResearchCeilingCanNeedStudyEvenWithAnEmptyBed()
    {
        final var capped = housing(1, 0, 2, 0, 0, false);
        assertFalse(capped.needsBed());
        assertTrue(capped.needsPopulationResearch(), "Unoccupied beds cannot produce new adults while the native cap is full");
        assertFalse(housing(1, 1, 0, 0, 0, false).needsPopulationResearch(), "An existing child or available adult already covers the real job");
        assertFalse(housing(0, 0, 0, 0, 0, false).needsPopulationResearch(), "Reaching a population number alone creates no labor objective");
        assertFalse(housing(1, 0, 0, 0, 0, true).needsPopulationResearch(), "Housing and ordinary native growth suffice below the cap");
    }

    private static AdaptiveDevelopment.LaborHousing housing(final int workers, final int future, final int free,
      final int pendingBeds, final int projects, final boolean growthAllowed)
    {
        return new AdaptiveDevelopment.LaborHousing(workers, future, free, pendingBeds, projects,
          "funded native processing", 0, false, growthAllowed, false);
    }
}
