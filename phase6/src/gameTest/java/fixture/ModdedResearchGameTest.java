package fixture;

import com.backwards.colonyautopilot.GrowthDirector;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.mojang.authlib.GameProfile;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import java.util.UUID;

@GameTestHolder("colonyautopilot_modded_research")
@PrefixGameTestTemplate(false)
public final class ModdedResearchGameTest {
    @GameTest(template="colony")
    public static void plannerReadsInstalledIndustryBranchAndItsCosts(GameTestHelper test) throws ReflectiveOperationException {
        var level=test.getLevel();
        var owner=FakePlayerFactory.get(level,new GameProfile(UUID.fromString("a903779f-9a19-436a-af0c-aaaa84170835"),"TreeReader"));
        var colony=IColonyManager.getInstance().createColony(level,test.absolutePos(new BlockPos(4,8,4)),owner,"Modded research","Caledonia");
        test.assertTrue(colony!=null,"Could not found disposable research colony");
        try {
            var instance=GrowthDirector.class.getDeclaredField("instance");
            var planning=GrowthDirector.class.getDeclaredField("planning");
            instance.setAccessible(true);
            planning.setAccessible(true);
            var planner=planning.get(instance.get(null));
            var live=Class.forName(planner.getClass().getName()+"$LiveColony");
            var ctor=live.getDeclaredConstructor(planner.getClass(),IColony.class,ServerLevel.class);
            ctor.setAccessible(true);
            var view=ctor.newInstance(planner,colony,level);
            var key=Class.forName("com.backwards.colonyautopilot.ResearchPlanning$Research");
            var research=key.getDeclaredConstructor(ResourceLocation.class,ResourceLocation.class);
            research.setAccessible(true);
            var inspect=live.getDeclaredMethod("declaredResearch",key);
            inspect.setAccessible(true);
            var branch=ResourceLocation.parse("colonyoverhaul:industry");
            var gauges=ResourceLocation.parse("colonyoverhaul:industry/workshop_gauges");
            var saws=ResourceLocation.parse("colonyoverhaul:industry/calibrated_saws");
            test.assertTrue(com.minecolonies.api.research.IGlobalResearchTree.getInstance().hasResearch(branch,gauges)
                && com.minecolonies.api.research.IGlobalResearchTree.getInstance().hasResearch(branch,saws),
                "This installed-pack fixture requires the ColonyOverhaul industry research datapack; it is absent from this runtime");
            String root=inspect.invoke(view,research.newInstance(branch,gauges)).toString();
            String child=inspect.invoke(view,research.newInstance(branch,saws)).toString();
            test.assertTrue(root.contains("8 × minecraft:oak_planks"),"Wrong live root cost: "+root);
            test.assertTrue(child.contains(gauges.toString()) && child.contains("4 × minecraft:iron_ingot")
                && child.contains("researcher") && child.contains("/slot"),"Wrong child prerequisites: "+child);
            test.assertTrue(colony.getResearchManager().getResearchTree().getResearch(branch,saws)==null,"Reading a locked study started it");
            var center=colony.getCenter();
            owner.setPos(center.getX()+0.5,center.getY(),center.getZ()+0.5);
            NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutTownHall,center,"fundamentals/townhall",1);
            var university=(com.minecolonies.core.colony.buildings.workerbuildings.BuildingUniversity)
                NativeStrategicGovernorGameTests.hut(test,colony,com.minecolonies.api.blocks.ModBlocks.blockHutUniversity,
                  center.east(5),"education/university",2);
            var stock=NativeStrategicGovernorGameTests.rack(test,university);
            test.assertTrue(stock.insertItem(0,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_PLANKS,9),false).isEmpty()
                &&stock.insertItem(1,new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_INGOT,4),false).isEmpty(),"Could not fund native University");
            var local=colony.getResearchManager().getResearchTree();
            var global=com.minecolonies.api.research.IGlobalResearchTree.getInstance();
            var start=Class.forName("com.backwards.colonyautopilot.ResearchDirector").getDeclaredMethod("tryBeginResearch",
                net.neoforged.neoforge.common.util.FakePlayer.class,IColony.class,university.getClass(),
                com.minecolonies.api.research.ILocalResearchTree.class,com.minecolonies.api.research.IGlobalResearch.class);
            start.setAccessible(true);
            test.assertTrue(!(boolean)start.invoke(null,owner,colony,university,local,global.getResearch(branch,gauges)),
                "Unstaffed University started modded research");
            NativeStrategicGovernorGameTests.staff(test,colony,university,university.getModuleMatching(
                com.minecolonies.core.colony.buildings.modules.WorkerBuildingModule.class,
                module -> module.getJobEntry()==com.minecolonies.api.colony.jobs.ModJobs.researcher.get()),university.getID().east());
            test.assertTrue(!(boolean)start.invoke(null,owner,colony,university,local,global.getResearch(branch,gauges))
                && stock.getStackInSlot(0).getCount()==9,"Provider admission spent stock before authorization");
            test.assertTrue(!(boolean)start.invoke(null,owner,colony,university,local,global.getResearch(branch,saws))
                && local.getResearch(branch,saws)==null && stock.getStackInSlot(1).getCount()==4,"Locked child study started or spent iron");
            var nativeBranch=ResourceLocation.parse("minecolonies:technology");
            var paidId=ResourceLocation.parse("colonyautopilot_gametest:paid_study");
            var paid=global.getResearch(nativeBranch,paidId);
            test.assertTrue(paid!=null,"MineColonies did not load the test datapack study");
            var director=new com.backwards.colonyautopilot.ResearchDirector();
            var bind=director.getClass().getDeclaredMethod("setPlanning",planner.getClass());
            bind.setAccessible(true);
            bind.invoke(director,planner);
            var priorities=director.getClass().getDeclaredMethod("prioritizedResearch",IColony.class);
            priorities.setAccessible(true);
            boolean selected=false;
            for(var candidate:(java.util.List<?>)priorities.invoke(director,colony)){
                var id=candidate.getClass().getDeclaredMethod("id");
                id.setAccessible(true);
                if(paidId.equals(id.invoke(candidate))){selected=true;break;}
            }
            test.assertTrue(!selected,"A no-effect leaf was selected as useful background research");
            test.assertTrue((boolean)start.invoke(null,owner,colony,university,local,paid)
                && local.getResearch(nativeBranch,paidId)!=null && stock.getStackInSlot(0).getCount()==1,
                "Automatic start path did not spend exactly eight planks on the eligible modded study");
            test.succeed();
        } finally {IColonyManager.getInstance().deleteColonyByWorld(colony.getID(),false,level);}
    }
}
