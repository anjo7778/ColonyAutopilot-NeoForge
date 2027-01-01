// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import org.junit.jupiter.api.Test;

import java.util.HashSet;

import static org.junit.jupiter.api.Assertions.*;

class ProspectingEpisodesTest {
    private static final BlockPos HALL=new BlockPos(0,80,0);

    @Test
    void surveyHasFiniteDistinctNativeCellsAndStableSurfaceOnlyColumnOrder(){
        for(var anchor:new BlockPos[]{HALL,new BlockPos(15,80,-17),new BlockPos(-16,64,31)}){
            var cells=ProspectingEpisodes.cells(anchor);
            assertEquals(169,cells.size());assertEquals(cells.size(),new HashSet<>(cells).size());
            assertEquals(cells,ProspectingEpisodes.cells(anchor));
            for(var cell:cells){
                var columns=ProspectingEpisodes.columns(cell);
                assertEquals(256,columns.size());assertEquals(columns.size(),new HashSet<>(columns).size());
                assertEquals(cell.center(),columns.getFirst());
                assertTrue(columns.stream().allMatch(pos->ProspectingEpisodes.Cell.at(pos).equals(cell)));
            }
        }
    }

    @Test
    void aNewSiteNeedsBothAnUnusedCellAndRealHorizontalSeparation(){
        var data=empty();assertTrue(ProspectingEpisodes.admit(data,new BlockPos(15,80,0),1));
        data.putString("phase",ProspectingEpisodes.SETTLED);
        assertFalse(ProspectingEpisodes.available(data,new BlockPos(0,80,15)),"A second position in one native cell cannot buy another budget");
        assertFalse(ProspectingEpisodes.available(data,new BlockPos(16,80,0)),"A neighboring cell only one block away is not a new exploratory site");
        assertTrue(ProspectingEpisodes.available(data,new BlockPos(31,80,0)));
        assertFalse(ProspectingEpisodes.available(data,new BlockPos(97,80,0)));
        assertFalse(ProspectingEpisodes.available(data,new BlockPos(31,89,0)));
        assertNull(ProspectingEpisodes.invalid(data,HALL));
    }

    @Test
    void importedLegacyGeometryKeepsItsOldDirectionWhileNewEpisodesPersistTheirOutwardOrder() throws Exception {
        var data=legacy(11,2);data.putInt("worker",7);
        assertNull(ProspectingEpisodes.initialize(data,HALL));
        assertEquals(Direction.SOUTH,ProspectingEpisodes.direction(data));assertFalse(data.contains("directions"));
        data.putString("phase",ProspectingEpisodes.SETTLED);data.putLong("returnObservedAt",100);
        assertTrue(ProspectingEpisodes.admit(data,new BlockPos(24,80,8),101));
        assertEquals(Direction.EAST,ProspectingEpisodes.direction(data));
        var saved=TagParser.parseTag(data.toString());
        assertArrayEquals(data.getIntArray("directions"),saved.getIntArray("directions"));
        assertEquals(Direction.EAST,ProspectingEpisodes.direction(saved));
        assertNull(ProspectingEpisodes.invalid(saved,HALL));
        var history=saved.getList("completedEpisodes",Tag.TAG_COMPOUND).getCompound(0);
        assertTrue(history.getBoolean("legacy"));assertEquals(144,history.getInt("maxCutsGlobal"));
        assertEquals(11,history.getInt("cuts"));assertEquals(2,history.getInt("heading"));
        assertEquals(Direction.SOUTH,ProspectingEpisodes.direction(history));
        for(var field:new String[]{"schema","surveyAnchor","admittedCells","completedEpisodes","lifetimeCuts","surveyCell","surveyColumn"}){
            assertFalse(history.contains(field),"Completed episodes must not recursively contain global ledger field "+field);
        }
        assertFalse(saved.contains("maxCutsGlobal"));assertEquals(144,saved.getInt("maxCutsPerEpisode"));
    }

    @Test
    void exhaustionCannotResetPaymentHistoryBeforeObservedSettlementAndDistinctAdmission() throws Exception {
        var data=empty();assertTrue(ProspectingEpisodes.admit(data,new BlockPos(-8,80,8),1));
        // This is a ledger boundary control, not a claim that a native actor mined144 blocks.
        for(int cut=0;cut<144;cut++){ProspectingEpisodes.paidCut(data,new BlockPos(-8,79-cut%32,8),cut+2);}
        assertEquals(ProspectingEpisodes.RETURNING,data.getString("phase"));
        assertEquals(144,data.getInt("cuts"));assertEquals(144,data.getInt("lifetimeCuts"));
        assertFalse(ProspectingEpisodes.admit(data,new BlockPos(24,80,8),200));
        data=TagParser.parseTag(data.toString());
        assertFalse(ProspectingEpisodes.admit(data,new BlockPos(24,80,8),201));
        data.putString("phase",ProspectingEpisodes.SETTLED);data.putLong("returnObservedAt",202);data.putInt("returnedBy",7);
        assertTrue(ProspectingEpisodes.admit(data,new BlockPos(24,80,8),203));
        ProspectingEpisodes.paidCut(data,new BlockPos(25,79,8),204);
        assertEquals(1,data.getInt("cuts"));assertEquals(145,data.getInt("lifetimeCuts"));assertEquals(1,data.getInt("episode"));
        assertEquals(144,data.getList("completedEpisodes",Tag.TAG_COMPOUND).getCompound(0).getInt("cuts"));
        assertNull(ProspectingEpisodes.invalid(data,HALL));
    }

    @Test
    void missingLegacyOwnerRecordsUnknownReturnWithoutInventingOne(){
        var data=legacy(144,4);assertNull(ProspectingEpisodes.initialize(data,HALL));
        assertTrue(data.getBoolean("legacyReturnUnknown"));assertFalse(data.contains("returnObservedAt"));
        assertEquals(ProspectingEpisodes.RETURNING,data.getString("phase"));
        assertFalse(ProspectingEpisodes.admit(data,new BlockPos(24,80,8),10));
        // The native boundary separately proves no unresolved cargo and a new
        // actor's Hall arrival. This staged ledger receipt states only that fact.
        data.putString("phase",ProspectingEpisodes.SETTLED);data.putLong("admissionObservedAt",11);data.putInt("admissionBy",9);
        assertTrue(ProspectingEpisodes.admit(data,new BlockPos(24,80,8),12));
        var history=data.getList("completedEpisodes",Tag.TAG_COMPOUND).getCompound(0);
        assertTrue(history.getBoolean("legacyReturnUnknown"));assertEquals(11,history.getLong("admissionObservedAt"));
        assertFalse(history.contains("returnObservedAt"));assertEquals(144,data.getInt("lifetimeCuts"));
    }

    @Test
    void damagedNewGeometryOrAccountingHoldsInsteadOfSilentlyChangingThePaidStair(){
        var data=empty();assertTrue(ProspectingEpisodes.admit(data,new BlockPos(-8,80,8),1));
        var missingDirection=data.copy();missingDirection.remove("directions");
        assertNotNull(ProspectingEpisodes.invalid(missingDirection,HALL));assertNull(ProspectingEpisodes.direction(missingDirection));
        var duplicateDirection=data.copy();duplicateDirection.putIntArray("directions",new int[]{2,2,3,4});
        assertNotNull(ProspectingEpisodes.invalid(duplicateDirection,HALL));
        var falsePayment=data.copy();falsePayment.putInt("lifetimeCuts",1);assertNotNull(ProspectingEpisodes.invalid(falsePayment,HALL));
        assertNotNull(ProspectingEpisodes.invalid(data,HALL.east()),"Moving the Hall cannot reset or enlarge its original survey anchor");
        var badCount=data.copy();badCount.putLongArray("admittedCells",new long[170]);assertNotNull(ProspectingEpisodes.invalid(badCount,HALL));
        assertEquals(0,data.getInt("cuts"));assertEquals(1,data.getLongArray("admittedCells").length);
    }

    private static CompoundTag empty(){var data=new CompoundTag();assertNull(ProspectingEpisodes.initialize(data,HALL));return data;}
    private static CompoundTag legacy(int cuts,int heading){
        var data=new CompoundTag();data.putLong("entrance",new BlockPos(-6,80,0).asLong());data.putInt("cuts",cuts);
        data.putInt("heading",heading);data.putInt("segment",4);data.putInt("maxCutsGlobal",144);return data;
    }
}
