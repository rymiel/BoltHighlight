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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A set of blocks highlighted for one player.
 */
final class Highlight {
    private static final Color GLOW_COLOR = Color.fromRGB(0x55FF55);
    // The copy is slightly smaller than the real block, so that the real block hides it. At full size, z-fighting occurs.
    private static final float SCALE = 0.998f;

    private final Plugin plugin;
    private final Player viewer;
    // The client skips entities in chunk sections it hasn't built.
    // So all displays are spawned at the player, and are translated to where the block is.
    private final Location anchor;
    private final Map<Block, BlockDisplay> displays = new LinkedHashMap<>();
    private int ticksLeft;

    Highlight(Plugin plugin, Player viewer, int durationTicks) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.anchor = viewer.getEyeLocation().getBlock().getLocation();
        this.ticksLeft = durationTicks;
    }

    /**
     * Highlights the block, along with its other half if it has one.
     */
    void add(Block block) {
        if (isGone(block)) {
            return;
        }
        addSingle(block);
        final Block otherHalf = otherHalf(block);
        if (otherHalf != null) {
            addSingle(otherHalf);
        }
    }

    int size() {
        return displays.size();
    }

    /**
     * Makes the displays match the current state of the blocks.
     *
     * @return false if the highlight has expired
     */
    boolean tick() {
        if (--ticksLeft <= 0) {
            return false;
        }
        final List<Block> changed = new ArrayList<>();
        displays.entrySet().removeIf(entry -> {
            final Block block = entry.getKey();
            final BlockDisplay display = entry.getValue();
            if (!isLoaded(block) || block.getBlockData().equals(display.getBlock())) {
                return false;
            }
            if (isGone(block)) {
                display.remove();
                return true;
            }
            update(display, block);
            changed.add(block);
            return false;
        });
        // A single chest may have become a double chest
        changed.forEach(this::add);
        return true;
    }

    void remove() {
        displays.values().forEach(BlockDisplay::remove);
        displays.clear();
    }

    private void addSingle(Block block) {
        if (displays.containsKey(block)) {
            return;
        }
        final BlockDisplay display = anchor.getWorld().spawn(anchor, BlockDisplay.class, spawn -> {
            spawn.setVisibleByDefault(false);
            spawn.setPersistent(false);
            spawn.setGlowing(true);
            spawn.setGlowColorOverride(GLOW_COLOR);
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

    private static boolean isLoaded(Block block) {
        return block.getWorld().isChunkLoaded(block.getX() >> 4, block.getZ() >> 4);
    }

    private static boolean isGone(Block block) {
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
