// Colony Autopilot - Copyright (C) 2026 Backwards - GPL-3.0
package com.backwards.colonyautopilot.client;

import com.backwards.colonyautopilot.ColonyDashboard.Marker;
import net.minecraft.core.BlockPos;

import java.util.List;

/** Projects the supplied world records onto the schematic, with north toward the top of the screen. */
final class DashboardMap
{
    private static final int INSET = 12;
    private static final double HIT_RADIUS = 7;

    record Point(int x, int y) {}

    record Feature(Marker marker, Point start, Point end, Geometry geometry)
    {
        private double distance(final double x, final double y)
        {
            if (geometry == Geometry.POINT)
            {
                return Math.hypot(start.x() - x, start.y() - y);
            }
            if (geometry == Geometry.AREA)
            {
                final int left = Math.min(start.x(), end.x());
                final int right = Math.max(start.x(), end.x());
                final int top = Math.min(start.y(), end.y());
                final int bottom = Math.max(start.y(), end.y());
                if (x >= left && x <= right && y >= top && y <= bottom)
                {
                    return Math.min(Math.min(x - left, right - x), Math.min(y - top, bottom - y));
                }
                return Math.hypot(x - Math.clamp(x, left, right), y - Math.clamp(y, top, bottom));
            }
            final double dx = end.x() - start.x();
            final double dy = end.y() - start.y();
            final double lengthSquared = dx * dx + dy * dy;
            final double along = lengthSquared == 0 ? 0 : Math.clamp(((x - start.x()) * dx + (y - start.y()) * dy) / lengthSquared, 0, 1);
            return Math.hypot(x - (start.x() + along * dx), y - (start.y() + along * dy));
        }
    }

    enum Geometry { AREA, LINE, POINT }

    private final Point origin;
    private final List<Feature> features;

    private DashboardMap(final Point origin, final List<Feature> features)
    {
        this.origin = origin;
        this.features = features;
    }

    static DashboardMap project(final BlockPos origin, final List<Marker> markers, final int x, final int y, final int width, final int height)
    {
        int minX = origin.getX() - 8;
        int maxX = origin.getX() + 8;
        int minZ = origin.getZ() - 8;
        int maxZ = origin.getZ() + 8;
        for (final Marker marker : markers)
        {
            minX = Math.min(minX, Math.min(marker.position().getX(), marker.end().getX()));
            maxX = Math.max(maxX, Math.max(marker.position().getX(), marker.end().getX()));
            minZ = Math.min(minZ, Math.min(marker.position().getZ(), marker.end().getZ()));
            maxZ = Math.max(maxZ, Math.max(marker.position().getZ(), marker.end().getZ()));
        }
        final double scale = Math.min(Math.max(1, width - 2 * INSET) / ((double) maxX - minX),
          Math.max(1, height - 2 * INSET) / ((double) maxZ - minZ));
        final double worldX = ((double) minX + maxX) / 2;
        final double worldZ = ((double) minZ + maxZ) / 2;
        final double viewX = x + width / 2.0;
        final double viewY = y + height / 2.0;

        final List<Feature> features = markers.stream().map(marker -> new Feature(marker,
          project(marker.position(), worldX, worldZ, viewX, viewY, scale),
          project(marker.end(), worldX, worldZ, viewX, viewY, scale), geometryOf(marker))).toList();
        return new DashboardMap(project(origin, worldX, worldZ, viewX, viewY, scale), features);
    }

    private static Geometry geometryOf(final Marker marker)
    {
        final BlockPos start = marker.position();
        final BlockPos end = marker.end();
        if (start.getX() == end.getX() && start.getZ() == end.getZ())
        {
            return Geometry.POINT;
        }
        return switch (marker.kind())
        {
            case "district", "protected", "expansion", "terrain", "operating_area" -> Geometry.AREA;
            default -> Geometry.LINE;
        };
    }

    private static Point project(final BlockPos at, final double worldX, final double worldZ, final double mapX, final double mapY, final double scale)
    {
        return new Point((int) Math.round(mapX + (at.getX() - worldX) * scale), (int) Math.round(mapY + (at.getZ() - worldZ) * scale));
    }

    /** Keep selection on the same physical record when its progress or ordering changes. */
    static int indexOf(final List<Marker> markers, final Marker previouslySelected)
    {
        for (int i = 0; i < markers.size(); i++)
        {
            final Marker candidate = markers.get(i);
            final boolean matchesKind = candidate.kind().equals(previouslySelected.kind())
              || building(candidate) && building(previouslySelected);
            if (matchesKind && candidate.position().equals(previouslySelected.position())
              && candidate.end().equals(previouslySelected.end()) && candidate.title().equals(previouslySelected.title()))
            {
                return i;
            }
        }
        return -1;
    }

    static boolean building(final Marker marker)
    {
        return switch (marker.kind())
        {
            case "building", "protected_building", "planned_building" -> true;
            default -> false;
        };
    }

    Point origin()
    {
        return origin;
    }

    List<Feature> features()
    {
        return features;
    }

    int hit(final double x, final double y)
    {
        int selected = -1;
        double best = Double.POSITIVE_INFINITY;
        for (int i = 0; i < features.size(); i++)
        {
            final Feature feature = features.get(i);
            final double distance = feature.distance(x, y);
            if (distance > HIT_RADIUS)
            {
                continue;
            }
            // Where records overlap, favor point markers and then routes over broad areas.
            final double score = distance + switch (feature.geometry())
            {
                case POINT -> 0;
                case LINE -> HIT_RADIUS;
                case AREA -> HIT_RADIUS * 2;
            };
            if (score <= best)
            {
                selected = i;
                best = score;
            }
        }
        return selected;
    }
}
