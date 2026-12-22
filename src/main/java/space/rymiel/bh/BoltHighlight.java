package space.rymiel.bh;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Chest;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.block.data.type.TrapDoor;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.popcraft.bolt.BoltAPI;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.Protection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class BoltHighlight extends JavaPlugin implements Listener {
    private static final int DEFAULT_RADIUS = 32;
    private static final int MAX_RADIUS = 64;
    private static final long DURATION_TICKS = 30 * 20L;
    private static final Color GLOW_COLOR = Color.fromRGB(0x55FF55);
    // The copy is slightly smaller than the real block, so that the real block hides it. At full size, z-fighting occurs.
    private static final float SCALE = 0.998f;

    private final Map<UUID, List<BlockDisplay>> highlights = new HashMap<>();
    private BoltAPI bolt;

    @Override
    public void onEnable() {
        this.bolt = getServer().getServicesManager().load(BoltAPI.class);
        if (this.bolt == null) {
            getLogger().severe("Bolt API is not available, disabling");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        getServer().getPluginManager().registerEvents(this, this);
    }

    @Override
    public void onDisable() {
        List.copyOf(highlights.keySet()).forEach(this::clear);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        clear(event.getPlayer().getUniqueId());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can see highlights"));
            return true;
        }
        int radius = DEFAULT_RADIUS;
        if (args.length > 0) {
            if ("clear".equalsIgnoreCase(args[0])) {
                clear(player.getUniqueId());
                return true;
            }
            try {
                radius = Math.clamp(Integer.parseInt(args[0]), 1, MAX_RADIUS);
            } catch (NumberFormatException e) {
                return false;
            }
        }
        final int count = highlight(player, findProtectedBlocks(player.getLocation(), radius));
        player.sendMessage(Component.text("Highlighting %d protected blocks within %d blocks".formatted(count, radius)));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        return args.length == 1 && "clear".startsWith(args[0].toLowerCase()) ? List.of("clear") : List.of();
    }

    private Set<Block> findProtectedBlocks(Location center, int radius) {
        final World world = center.getWorld();
        final Set<Block> blocks = new LinkedHashSet<>();
        for (final Protection protection : bolt.findProtections(world, BoundingBox.of(center, radius, radius, radius))) {
            // Never load chunks for this, the player can't see those blocks anyway
            if (!(protection instanceof BlockProtection p) || !world.isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                continue;
            }
            final Block block = world.getBlockAt(p.getX(), p.getY(), p.getZ());
            if (block.isEmpty()) {
                continue;
            }
            blocks.add(block);
            final Block otherHalf = otherHalf(block);
            if (otherHalf != null) {
                blocks.add(otherHalf);
            }
        }
        return blocks;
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
        final boolean loaded = block.getWorld().isChunkLoaded(other.getX() >> 4, other.getZ() >> 4);
        return loaded && other.getType() == block.getType() ? other : null;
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

    private int highlight(Player viewer, Set<Block> blocks) {
        final UUID uuid = viewer.getUniqueId();
        clear(uuid);
        if (blocks.isEmpty()) {
            return 0;
        }
        // The client skips entities in chunk sections it hasn't built.
        // So all displays are spawned at the player, and are translated to where the block is.
        final Block eye = viewer.getEyeLocation().getBlock();
        final Location anchor = eye.getLocation();
        final List<BlockDisplay> displays = new ArrayList<>(blocks.size());
        for (final Block block : blocks) {
            final BlockDisplay display = spawnDisplay(anchor, block);
            viewer.showEntity(this, display);
            displays.add(display);
        }
        highlights.put(uuid, displays);
        Bukkit.getScheduler().runTaskLater(this, () -> {
            // A newer highlight has its own timer
            if (highlights.get(uuid) == displays) {
                clear(uuid);
            }
        }, DURATION_TICKS);
        return displays.size();
    }

    private static BlockDisplay spawnDisplay(Location anchor, Block block) {
        final BlockData data = block.getBlockData();
        final float inset = (1 - SCALE) / 2;
        final Vector3f translation = new Vector3f(
                block.getX() - anchor.getBlockX() + inset,
                block.getY() - anchor.getBlockY() + inset,
                block.getZ() - anchor.getBlockZ() + inset
        );
        return anchor.getWorld().spawn(anchor, BlockDisplay.class, display -> {
            display.setVisibleByDefault(false);
            display.setPersistent(false);
            display.setBlock(data);
            display.setGlowing(true);
            display.setGlowColorOverride(GLOW_COLOR);
            // Would otherwise use the light at the anchor
            display.setBrightness(new Display.Brightness(block.getLightFromBlocks(), block.getLightFromSky()));
            display.setTransformation(new Transformation(translation, new Quaternionf(), new Vector3f(SCALE), new Quaternionf()));
        });
    }

    private void clear(UUID uuid) {
        final List<BlockDisplay> displays = highlights.remove(uuid);
        if (displays != null) {
            displays.forEach(BlockDisplay::remove);
        }
    }
}
