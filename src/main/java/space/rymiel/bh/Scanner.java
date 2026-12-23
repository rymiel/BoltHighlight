package space.rymiel.bh;

import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.BoundingBox;
import org.popcraft.bolt.BoltAPI;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.Protection;
import org.popcraft.bolt.util.Profiles;
import org.popcraft.bolt.util.Protections;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Finds the protections near a player, and picks their colors.
 */
final class Scanner {
    private static final int MAX_COLORED_OWNERS = 10;

    private final BoltAPI bolt;
    private final Palette palette = new Palette();

    Scanner(BoltAPI bolt) {
        this.bolt = bolt;
    }

    /**
     * @param colors color of a protection, or null if it shouldn't be highlighted
     */
    record Result(List<BlockProtection> protections, Function<BlockProtection, Color> colors, Component legend) {
    }

    Result scan(Player viewer, Query query) {
        final List<BlockProtection> protections = findProtections(viewer, query);
        return query.scope() == Query.Scope.OWN ? colorByType(viewer, query, protections) : colorByOwner(viewer, query, protections);
    }

    private Result colorByType(Player viewer, Query query, List<BlockProtection> protections) {
        final List<Legend.Entry> legend = groupBy(protections, BlockProtection::getType).entrySet().stream()
                .map(type -> new Legend.Entry(Protections.protectionType(type.getValue().getFirst(), viewer), palette.type(type.getKey()), type.getValue().size()))
                .toList();
        return new Result(protections, p -> query.matches(viewer, p.getOwner()) ? palette.type(p.getType()) : null, Legend.render(legend, legend.size()));
    }

    private Result colorByOwner(Player viewer, Query query, List<BlockProtection> protections) {
        // Only owners in the legend get a color
        final Map<UUID, Color> colors = new HashMap<>();
        final List<Legend.Entry> legend = new ArrayList<>();
        groupBy(protections, BlockProtection::getOwner).forEach((owner, owned) -> {
            final Color color = legend.size() < MAX_COLORED_OWNERS ? palette.owner(owner) : Color.WHITE;
            colors.put(owner, color);
            legend.add(new Legend.Entry(ownerName(owner), color, owned.size()));
        });
        return new Result(protections, p -> query.matches(viewer, p.getOwner()) ? colors.getOrDefault(p.getOwner(), Color.WHITE) : null, Legend.render(legend, MAX_COLORED_OWNERS));
    }

    private List<BlockProtection> findProtections(Player viewer, Query query) {
        final Location center = viewer.getLocation();
        final World world = center.getWorld();
        final int radius = query.radius();
        final List<BlockProtection> protections = new ArrayList<>();
        for (final Protection protection : bolt.findProtections(world, BoundingBox.of(center, radius, radius, radius))) {
            if (!(protection instanceof BlockProtection p) || !query.matches(viewer, p.getOwner())) {
                continue;
            }
            // Never load chunks for this, the player can't see those blocks anyway
            final Block block = world.getBlockAt(p.getX(), p.getY(), p.getZ());
            if (Highlight.isLoaded(block) && !Highlight.isGone(block)) {
                protections.add(p);
            }
        }
        return protections;
    }

    /**
     * Groups the protections, with the largest group first.
     */
    private static <K> Map<K, List<BlockProtection>> groupBy(List<BlockProtection> protections, Function<BlockProtection, K> key) {
        final Map<K, List<BlockProtection>> sorted = new LinkedHashMap<>();
        protections.stream().collect(Collectors.groupingBy(key)).entrySet().stream()
                .sorted(Comparator.comparingInt((Map.Entry<K, List<BlockProtection>> group) -> group.getValue().size()).reversed())
                .forEach(group -> sorted.put(group.getKey(), group.getValue()));
        return sorted;
    }

    private static Component ownerName(UUID owner) {
        return Component.text(Objects.requireNonNullElse(Profiles.findProfileByUniqueId(owner).name(), "Unknown"));
    }
}
