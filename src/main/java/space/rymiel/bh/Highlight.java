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
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * A set of protections highlighted for one player.
 */
final class Highlight {
    // The copy is slightly smaller than the real block, so that the real block hides it. At full size, z-fighting occurs.
    private static final float SCALE = 0.998f;

    // Displays aren't rendered when the player is too far from the anchor, 64 blocks by default
    private static final int MAX_ANCHOR_DISTANCE = 16;

    // How long displays at the previous anchor stay, to avoid flickering while the client gets the new ones
    private static final int REPLACED_TICKS = 5;

    private final Plugin plugin;
    private final BoltAPI bolt;
    private final Scanner scanner;
    private final Player viewer;
    private final Query query;
    private final long lifetimeTicks;
    private final Consumer<Scanner.Result> onStart;
    private final Map<Block, BlockDisplay> displays = new HashMap<>();
    // Displays at the previous anchor
    private final List<BlockDisplay> replaced = new ArrayList<>();
    // The client skips entities in chunk sections it hasn't built.
    // So all displays are spawned at the player, and are translated to where the block is.
    private Location anchor;
    private Scanner.Result result;
    private List<BlockProtection> protections;
    // Results of any scan before this one are ignored
    private int latestScan;
    private boolean scanning;
    private long ticksLeft;
    private int replacedTicksLeft;

    /**
     * @param lifetimeTicks how long until the highlight expires, or until it looks for protections again if it's live
     * @param onStart       called once the first scan is done
     */
    Highlight(Plugin plugin, BoltAPI bolt, Scanner scanner, Player viewer, Query query, long lifetimeTicks, Consumer<Scanner.Result> onStart) {
        this.plugin = plugin;
        this.bolt = bolt;
        this.scanner = scanner;
        this.viewer = viewer;
        this.query = query;
        this.lifetimeTicks = lifetimeTicks;
        this.onStart = onStart;
        rescan();
    }

    boolean isLive() {
        return query.live();
    }

    /**
     * @return null if the first scan isn't done yet
     */
    Scanner.Result result() {
        return result;
    }

    /**
     * @param ticks how many ticks have passed since the last call
     * @return false if the highlight has expired
     */
    boolean tick(int ticks) {
        replacedTicksLeft -= ticks;
        if (replacedTicksLeft <= 0) {
            replaced.forEach(BlockDisplay::remove);
            replaced.clear();
        }
        if (result == null) {
            return true;
        }
        if (!scanning) {
            ticksLeft -= ticks;
        }
        if (scanning || ticksLeft > 0) {
            refresh();
            return true;
        }
        // Permissions may have changed since the highlight was started
        if (!isLive() || !query.isAllowed(viewer)) {
            return false;
        }
        rescan();
        return true;
    }

    /**
     * Highlights the protections that are around the player now, once they have been found.
     */
    void rescan() {
        final int scan = ++latestScan;
        scanning = true;
        scanner.findNearby(viewer, query.radius(), nearby -> {
            if (scan == latestScan) {
                scanning = false;
                apply(scanner.select(viewer, query, nearby));
            }
        });
    }

    private void apply(Scanner.Result found) {
        final boolean first = result == null;
        ticksLeft = lifetimeTicks;
        result = found;
        protections = new ArrayList<>(found.protections());
        final Location location = viewer.getEyeLocation().getBlock().getLocation();
        if (anchor == null || !anchor.getWorld().equals(location.getWorld()) || anchor.distanceSquared(location) > MAX_ANCHOR_DISTANCE * MAX_ANCHOR_DISTANCE) {
            // Moving the existing displays would show them in the wrong place until the client's next tick
            anchor = location;
            replaced.addAll(displays.values());
            displays.clear();
            replacedTicksLeft = REPLACED_TICKS;
        }
        refresh();
        if (first) {
            onStart.accept(found);
        }
    }

    /**
     * Makes the displays match the current state of the protections and their blocks.
     */
    private void refresh() {
        if (!isLoaded(anchor.getBlock())) {
            // The player teleported away
            return;
        }
        final Map<Block, Color> wanted = new HashMap<>();
        protections.removeIf(protection -> {
            // Bolt updates the position of this same object when a protection moves
            final Block block = anchor.getWorld().getBlockAt(protection.getX(), protection.getY(), protection.getZ());
            final BlockProtection current = bolt.loadProtection(block);
            // A different protection means that the block was replaced
            if (current == null || !current.getId().equals(protection.getId())) {
                return true;
            }
            final Color color = result.colors().apply(current);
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
            if (wanted.containsKey(entry.getKey())) {
                return false;
            }
            entry.getValue().remove();
            return true;
        });
        wanted.forEach(this::show);
    }

    void remove() {
        // Ignore the current scan
        latestScan++;
        displays.values().forEach(BlockDisplay::remove);
        displays.clear();
        replaced.forEach(BlockDisplay::remove);
        replaced.clear();
    }

    private void show(Block block, Color color) {
        final BlockDisplay existing = displays.get(block);
        // It's gone if the chunk of the anchor was unloaded
        if (existing != null && existing.isValid()) {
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
