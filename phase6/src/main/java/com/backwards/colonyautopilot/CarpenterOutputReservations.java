// Colony Autopilot - GPL-3.0
package com.backwards.colonyautopilot;

import com.minecolonies.api.colony.buildings.IBuilding;
import com.minecolonies.api.colony.requestsystem.request.RequestState;
import com.minecolonies.api.colony.requestsystem.requestable.crafting.PublicCrafting;
import com.minecolonies.api.colony.requestsystem.requestable.deliveryman.Delivery;
import com.minecolonies.core.colony.buildings.workerbuildings.BuildingSawmill;
import com.minecolonies.core.colony.requestsystem.management.IStandardRequestManager;
import net.minecraft.world.item.ItemStack;

/** Keep an older generic pickup from sweeping the Carpenter's already-promised native output. */
public final class CarpenterOutputReservations
{
    private CarpenterOutputReservations() {}

    public static int pickupAllowance(final IBuilding source, final ItemStack offered, final int nativeAllowance)
    {
        if (nativeAllowance <= 0 || offered.isEmpty() || !(source instanceof BuildingSawmill)
              || !(source.getColony().getRequestManager() instanceof IStandardRequestManager manager))
        {
            return nativeAllowance;
        }
        // This is the same source-local request scope inspected by native stock
        // retention. Delivery is not an IDeliverable, so native generic pickup
        // does not otherwise retain its committed output after crafting ends.
        for (final var resolver : source.getResolvers())
        {
            for (final var request : manager.getRequestHandler().getRequestsMadeByRequester(resolver))
            {
                if (!(request.getRequest() instanceof Delivery delivery) || !ColonyLogistics.isOpen(request.getState())
                      || !request.hasParent() || delivery.getStack().isEmpty()
                      || !delivery.getStart().equals(source.getLocation())
                      || !ItemStack.isSameItemSameComponents(delivery.getStack(), offered))
                {
                    continue;
                }
                final var production = manager.getRequestForToken(request.getParent());
                if (production == null || !(production.getRequest() instanceof PublicCrafting)
                      || production.getState() != RequestState.FOLLOWUP_IN_PROGRESS
                      || !production.getChildren().contains(request.getId())
                      || production.getDeliveries().stream().noneMatch(stack -> !stack.isEmpty()
                        && ItemStack.isSameItemSameComponents(stack, offered)))
                {
                    continue;
                }
                // Defer the matching generic pickup until this real native
                // delivery closes. Other surplus still clears normally. The
                // original parent, receipt and Courier delivery remain owners;
                // no material or request state is manufactured here.
                return 0;
            }
        }
        return nativeAllowance;
    }
}
