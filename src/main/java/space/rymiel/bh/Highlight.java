package space.rymiel.bh;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.popcraft.bolt.BoltAPI;
import org.popcraft.bolt.protection.BlockProtection;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * A set of protections highlighted for one player.
 */
final class Highlight {
    // The copy is slightly smaller than the real block, so that the real block hides it. At full size, z-fighting occurs.
    private static final float SCALE = 0.998f;

    private final Plugin plugin;
    private final BoltAPI bolt;
    private final Player viewer;
    // The client skips entities in chunk sections it hasn't built.
    // So all displays are spawned at the player, and are translated to where the block is.
    private final Location anchor;
    private final Function<BlockProtection, Color> colors;
    private final List<BlockProtection> protections;
    private final Map<Block, BlockDisplay> displays = new HashMap<>();
    private int ticksLeft;

    /**
     * @param colors color of a protection, or null if it shouldn't be highlighted
     */
    Highlight(Plugin plugin, BoltAPI bolt, Player viewer, Collection<BlockProtection> protections, Function<BlockProtection, Color> colors, int durationTicks) {
        this.plugin = plugin;
        this.bolt = bolt;
        this.viewer = viewer;
        this.anchor = viewer.getEyeLocation().getBlock().getLocation();
        this.protections = new ArrayList<>(protections);
        this.colors = colors;
        this.ticksLeft = durationTicks;
        refresh();
    }

    /**
     * @param ticks how many ticks have passed since the last call
     * @return false if the highlight has expired
     */
    boolean tick(int ticks) {
        ticksLeft -= ticks;
        if (ticksLeft <= 0) {
            return false;
        }
        refresh();
        return true;
    }

    /**
     * Makes the displays match the current state of the protections and their blocks.
     */
    private void refresh() {
        final Map<Block, Color> wanted = new HashMap<>();
        protections.removeIf(protection -> {
            // Bolt updates the position of this same object when a protection moves
            final Block block = anchor.getWorld().getBlockAt(protection.getX(), protection.getY(), protection.getZ());
            final BlockProtection current = bolt.loadProtection(block);
            // A different protection means that the block was replaced
            if (current == null || !current.getId().equals(protection.getId())) {
                return true;
            }
            final Color color = colors.apply(current);
            if (color == null) {
                return true;
            }
            if (isLoaded(block) && !isGone(block)) {
                wanted.put(block, color);
                final Block otherHalf = otherHalf(block);
                if (otherHalf != null) {
                    // The other half may have its own protection
                    wanted.putIfAbsent(otherHalf, color);
                }
            }
            return false;
        });
        displays.entrySet().removeIf(entry -> {
            if (wanted.containsKey(entry.getKey()) || !isLoaded(entry.getKey())) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
        wanted.forEach(this::show);
    }

    void remove() {
        displays.values().forEach(BlockDisplay::remove);
        displays.clear();
    }

    private void show(Block block, Color color) {
        final BlockDisplay existing = displays.get(block);
        if (existing != null) {
            if (!block.getBlockData().equals(existing.getBlock())) {
                update(existing, block);
            }
            if (!color.equals(existing.getGlowColorOverride())) {
                existing.setGlowColorOverride(color);
            }
            return;
        }
        final BlockDisplay display = anchor.getWorld().spawn(anchor, BlockDisplay.class, spawn -> {
            spawn.setVisibleByDefault(false);
            spawn.setPersistent(false);
            spawn.setGlowing(true);
            spawn.setGlowColorOverride(color);
            update(spawn, block);
        });
        viewer.showEntity(plugin, display);
        displays.put(block, display);
    }

    private void update(BlockDisplay display, Block block) {
        final BlockData data = block.getBlockData();
        display.setBlock(data);
        // Would otherwise use the light at the anchor
        display.setBrightness(new Display.Brightness(block.getLightFromBlocks(), block.getLightFromSky()));
        // Halves shrink towards the center of the other half, so that they overlap slightly instead of leaving a seam
        final Block otherHalf = otherHalf(block);
        final Block center = otherHalf == null ? block : otherHalf;
        display.setTransformation(new Transformation(
                new Vector3f(
                        translation(block.getX(), center.getX(), anchor.getBlockX()),
                        translation(block.getY(), center.getY(), anchor.getBlockY()),
                        translation(block.getZ(), center.getZ(), anchor.getBlockZ())
                ),
                new Quaternionf(),
                new Vector3f(SCALE),
                new Quaternionf()
        ));
    }

    private static float translation(int block, int center, int anchor) {
        return block - anchor + (center + 0.5f - block) * (1 - SCALE);
    }

    static boolean isLoaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    static boolean isGone(Block block) {
        return block.isEmpty() || block.isLiquid();
    }

    /**
     * Protections only exist on one half of blocks such as double chests, doors and beds.
     *
     * @return the other half of the block, or null if there isn't one.
     */
    private static Block otherHalf(Block block) {
        final BlockFace face = switch (block.getBlockData()) {
            case Chest chest when chest.getType() != Chest.Type.SINGLE -> {
                final BlockFace right = rotateClockwise(chest.getFacing());
                yield chest.getType() == Chest.Type.LEFT ? right : right.getOppositeFace();
            }
            case Bed bed -> bed.getPart() == Bed.Part.FOOT ? bed.getFacing() : bed.getFacing().getOppositeFace();
            // These have a half, but are only one block
            case Stairs ignored -> null;
            case TrapDoor ignored -> null;
            case Bisected bisected -> bisected.getHalf() == Bisected.Half.BOTTOM ? BlockFace.UP : BlockFace.DOWN;
            default -> null;
        };
        if (face == null) {
            return null;
        }
        final Block other = block.getRelative(face);
        return isLoaded(other) && other.getType() == block.getType() ? other : null;
    }

    private static BlockFace rotateClockwise(BlockFace face) {
        return switch (face) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            case WEST -> BlockFace.NORTH;
            default -> throw new IllegalArgumentException("Not a horizontal face: " + face);
        };
    }
}
