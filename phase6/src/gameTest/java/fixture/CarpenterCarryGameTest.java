package fixture;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("colonyautopilot_carpenter")
@PrefixGameTestTemplate(false)
public final class CarpenterCarryGameTest {
    @GameTest(template="colony",timeoutTicks=1200)
    public static void fortressGateAlignsWithAuthoredTownHall(GameTestHelper test) {
        var pack = com.ldtteam.structurize.storage.StructurePacks.getStructurePack("Fortress");
        if (pack == null) {
            test.runAfterDelay(10, () -> fortressGateAlignsWithAuthoredTownHall(test));
            return;
        }
        var gate = com.ldtteam.structurize.storage.StructurePacks.getBlueprintFuture("Fortress", "military/barracks1.blueprint", test.getLevel().registryAccess());
        var hall = com.ldtteam.structurize.storage.StructurePacks.getBlueprintFuture("Fortress", "fundamentals/townhall1.blueprint", test.getLevel().registryAccess());
        test.succeedWhen(() -> {
            test.assertTrue(hall.isDone() && gate.isDone(), "Waiting for installed Fortress blueprints");
            try {
                var th = hall.get(); var barracks = gate.get();
                var type = Class.forName("com.backwards.colonyautopilot.FortressGate");
                var constructor = type.getDeclaredConstructors()[0]; constructor.setAccessible(true);
                var anchor = type.getDeclaredMethod("anchor"); anchor.setAccessible(true);
                var origin = test.absolutePos(new net.minecraft.core.BlockPos(1,2,3));
                for (var pose : com.ldtteam.structurize.api.RotationMirror.values()) {
                    th.setRotationMirror(pose, test.getLevel());
                    barracks.setRotationMirror(pose, test.getLevel());
                    var gateHut = (net.minecraft.core.BlockPos)anchor.invoke(constructor.newInstance(origin, pose));
                    var a = origin.subtract(th.getPrimaryBlockOffset());
                    var b = gateHut.subtract(barracks.getPrimaryBlockOffset());
                    int ax = 2*a.getX()+th.getSizeX()-1, az = 2*a.getZ()+th.getSizeZ()-1;
                    int bx = 2*b.getX()+barracks.getSizeX()-1, bz = 2*b.getZ()+barracks.getSizeZ()-1;
                    test.assertTrue(a.getY()==b.getY() && (ax==bx && Math.abs(az-bz)==80 || az==bz && Math.abs(ax-bx)==80),
                        "Fortress foundations or central gate axis are misaligned at "+pose);
                }
            } catch (ReflectiveOperationException | java.util.concurrent.ExecutionException e) { throw new IllegalStateException(e); }
              catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IllegalStateException(e); }
        });
    }

    @GameTest(template="colony",timeoutTicks=2600)
    public static void carpenterCarriesWoodBetweenSeparatedFloors(GameTestHelper test) throws ReflectiveOperationException {
        var pack="Fortress";
        var path="craftsmanship/carpentry/sawmill2.blueprint";
        if(com.ldtteam.structurize.storage.StructurePacks.getStructurePack(pack)==null){
            test.runAfterDelay(10,()->start(test,pack,path));return;
        }
        start(test,pack,path);
    }

    private static void start(GameTestHelper test,String pack,String path){
        if(com.ldtteam.structurize.storage.StructurePacks.getStructurePack(pack)==null){
            test.runAfterDelay(10,()->start(test,pack,path));return;
        }
        var future=com.ldtteam.structurize.storage.StructurePacks.getBlueprintFuture(pack,path,test.getLevel().registryAccess());
        poll(test,future);
    }
    private static void poll(GameTestHelper test,java.util.concurrent.Future<com.ldtteam.structurize.blueprints.v1.Blueprint> future){
        if(!future.isDone()){test.runAfterDelay(10,()->poll(test,future));return;}
        com.ldtteam.structurize.blueprints.v1.Blueprint blueprint;
        try{blueprint=future.get();}catch(Exception e){throw new IllegalStateException("Fortress blueprint loading failed",e);}
        test.assertTrue(blueprint!=null,"Missing installed Fortress level-two Sawmill");
        try{WoodConversionGameTest.constructionConversion(test,false,true,blueprint);}
        catch(ReflectiveOperationException e){throw new IllegalStateException(e);}
    }
}
