// GPL-3.0. Explicit fixture-only normal terrain; never part of the production mod.
package fixture;

/** Fixed before any world generation. A saved natural replay must opt in again. */
public final class NaturalWorldBootstrap {
    public static final String NAMESPACE = "colonyautopilot_natural_readiness";
    public static final long SEED = 20261121L;
    public static final int SITE_ORIGIN_X = 128, SITE_ORIGIN_Z = 128;
    public static final int SITE_RADIUS = 128, SITE_SPACING = 8, WALKABLE_RADIUS = 2;

    private NaturalWorldBootstrap() {}

    /** Economic fixture isolation is independent of a saved world's generator. */
    public static boolean economyIsolated() {
        return enabled() || Boolean.getBoolean("colonyautopilot.fixture.economicIsolation");
    }

    public static boolean enabled() {
        if (!Boolean.getBoolean("colonyautopilot.fixture.naturalTerrain")) return false;
        String namespace = System.getProperty("neoforge.enabledGameTestNamespaces", "");
        if (!NAMESPACE.equals(namespace) && !"colonyautopilot_settlement_resume".equals(namespace)) {
            throw new IllegalStateException("Natural terrain is restricted to its new founding case or an explicitly declared saved replay");
        }
        return true;
    }

    static void requireMatchingSavedWorld(net.minecraft.nbt.CompoundTag data) {
        if (!enabled()) return;
        var settings = data.getCompound("WorldGenSettings");
        var generator = settings.getCompound("dimensions").getCompound("minecraft:overworld").getCompound("generator");
        if (settings.getLong("seed") != SEED || !settings.getBoolean("generate_features") || settings.getBoolean("bonus_chest")
            || !"minecraft:noise".equals(generator.getString("type")) || !"minecraft:overworld".equals(generator.getString("settings"))) {
            throw new IllegalStateException("A natural replay must restore the exact declared normal-world generator; never reinterpret an old flat save");
        }
    }
}
