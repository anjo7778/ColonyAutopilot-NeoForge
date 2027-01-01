// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static com.backwards.colonyautopilot.SiteSelector.Footprint;
import static org.junit.jupiter.api.Assertions.*;

class UpgradeFootprintsTest
{
    @Test
    void retainsTheExactVariantFolderAndRejectsAmbiguousPaths()
    {
        assertEquals("craftsmanship/storage/warehouse/alt_warehouse1.blueprint",
          UpgradeFootprints.familyPath("/craftsmanship\\storage\\warehouse\\alt_warehouse4.blueprint"));
        assertEquals("craftsmanship/storage/warehouse/alt_warehouse1.blueprint",
          UpgradeFootprints.familyPath("//craftsmanship/storage/warehouse/alt_warehouse1.blueprint"));
        assertNull(UpgradeFootprints.familyPath("craftsmanship/storage/warehouse.blueprint"));
        assertNull(UpgradeFootprints.familyPath("craftsmanship/storage/warehouse11.blueprint"));
        assertNull(UpgradeFootprints.familyPath("../craftsmanship/storage/warehouse4.blueprint"));
        assertNull(UpgradeFootprints.familyPath("E:/unrelated/warehouse4.blueprint"));
    }

    @Test
    void rotatesAndMirrorsAsymmetricFootprintsAroundTheNativeAnchor()
    {
        final var authored = new Footprint(-2, -4, 8, 3);
        assertEquals(new Footprint(-3, -2, 4, 8), UpgradeFootprints.rotate(authored, Rotation.CLOCKWISE_90, Mirror.NONE));
        assertEquals(new Footprint(-8, -3, 2, 4), UpgradeFootprints.rotate(authored, Rotation.CLOCKWISE_180, Mirror.NONE));
        assertEquals(new Footprint(-8, -4, 2, 3), UpgradeFootprints.rotate(authored, Rotation.NONE, Mirror.FRONT_BACK));
        assertEquals(new Footprint(302, -60, 309, -50),
          UpgradeFootprints.translate(UpgradeFootprints.rotate(authored, Rotation.CLOCKWISE_90, Mirror.NONE), new BlockPos(305, 72, -58)));
    }

    @Test
    void reservesEveryAvailableFutureLevelAndRetainsKnownBoundsWhenOneIsMissing()
    {
        final var levelOne = new Footprint(-1, -1, 1, 1);
        final var levelThree = new Footprint(-3, -1, 1, 2);
        final var levelFive = new Footprint(-2, -5, 2, 2);
        final var profile = new UpgradeFootprints.Profile(Arrays.asList(levelOne, null, levelThree, null, levelFive));

        assertTrue(profile.hasMissing(2, 5));
        assertFalse(profile.hasMissing(3, 3));
        assertEquals(new Footprint(-3, -5, 2, 2), profile.relative(Rotation.NONE, Mirror.NONE, 1, 5));
        assertEquals(new Footprint(-2, -3, 5, 2), profile.relative(Rotation.CLOCKWISE_90, Mirror.NONE, 3, 5));
        assertNull(profile.relative(Rotation.NONE, Mirror.NONE, 2, 2));
        for (final Rotation rotation : Rotation.values())
        {
            for (final Mirror mirror : Mirror.values())
            {
                final var first = UpgradeFootprints.rotate(levelThree, rotation, mirror);
                final var last = UpgradeFootprints.rotate(levelFive, rotation, mirror);
                assertEquals(new Footprint(Math.min(first.minX(), last.minX()), Math.min(first.minZ(), last.minZ()),
                    Math.max(first.maxX(), last.maxX()), Math.max(first.maxZ(), last.maxZ())), profile.relative(rotation, mirror, 3, 5));
            }
        }
    }
}
