// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;

import java.util.HashSet;
import java.util.Set;

/** Existing paid stair geometry, not a reservation of future excavation or ore. */
final class FoundingProspectingSupports {
    private FoundingProspectingSupports() {}

    static Set<BlockPos> opened(CompoundTag data,BlockPos hall){
        var phase=data.getString("phase");
        if(!(ProspectingEpisodes.ACTIVE.equals(phase) || ProspectingEpisodes.RETURNING.equals(phase)
            || ProspectingEpisodes.RETURN_HOLD.equals(phase)) || data.getInt("cuts")<=0
            || !data.contains("lastCut",Tag.TAG_LONG) || !data.contains("lastCutAt",Tag.TAG_LONG)
            || ProspectingEpisodes.invalid(data,hall)!=null){return Set.of();}
        var supports=new HashSet<BlockPos>();
        // Advancing the saved segment already required an opened, supported
        // standing cell. Keep that real prefix through ordinary cargo trips,
        // rest, withdrawn demand, expired leases and owner reassignment.
        for(int index=0;index<=data.getInt("segment");index++){
            var stand=FoundingProspecting.stand(data,index);
            if(stand==null){return Set.of();}
            supports.add(stand.below());
        }
        // The last feet cut opens the next stand before a later review moves
        // the segment cursor. A crown/body cut alone does not reserve it.
        var next=FoundingProspecting.stand(data,data.getInt("segment")+1);
        if(next!=null && data.getLong("lastCut")==next.asLong()){supports.add(next.below());}
        // Only the current heading is needed: changing it already observes
        // arrival back at the entrance. SETTLED/history creates no hold.
        return Set.copyOf(supports);
    }
}
