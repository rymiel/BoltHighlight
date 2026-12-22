package space.rymiel.bh;

import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.BoundingBox;
import org.popcraft.bolt.BoltAPI;
import org.popcraft.bolt.protection.BlockProtection;
import org.popcraft.bolt.protection.Protection;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

public final class BoltHighlight extends JavaPlugin implements Listener {
    private static final String PERMISSION_ALL = "bolthighlight.all";
    private static final int DEFAULT_RADIUS = 32;
    private static final int MAX_RADIUS = 64;
    private static final int DURATION_TICKS = 30 * 20;
    private static final int TICK_INTERVAL = 5;

    private final Map<UUID, Highlight> highlights = new HashMap<>();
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
        getServer().getScheduler().runTaskTimer(this, this::tick, TICK_INTERVAL, TICK_INTERVAL);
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
        if (args.length > 0 && "clear".equalsIgnoreCase(args[0])) {
            clear(player.getUniqueId());
            return true;
        }
        final boolean all = args.length > 0 && "all".equalsIgnoreCase(args[0]);
        if (all && !player.hasPermission(PERMISSION_ALL)) {
            player.sendMessage(Component.text("You can only highlight your own protections"));
            return true;
        }
        int radius = DEFAULT_RADIUS;
        final String[] rest = all ? Arrays.copyOfRange(args, 1, args.length) : args;
        if (rest.length > 0) {
            try {
                radius = Math.clamp(Integer.parseInt(rest[0]), 1, MAX_RADIUS);
            } catch (NumberFormatException e) {
                return false;
            }
        }
        final int count = highlight(player, radius, all);
        player.sendMessage(Component.text((all ? "Highlighting %d protected blocks within %d blocks" : "Highlighting %d of your protected blocks within %d blocks").formatted(count, radius)));
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        return Stream.of("all", "clear")
                .filter(s -> s.startsWith(args[0].toLowerCase()))
                .filter(s -> !"all".equals(s) || sender.hasPermission(PERMISSION_ALL))
                .toList();
    }

    private int highlight(Player viewer, int radius, boolean all) {
        clear(viewer.getUniqueId());
        final Location center = viewer.getLocation();
        final World world = center.getWorld();
        final Highlight highlight = new Highlight(this, viewer, DURATION_TICKS);
        for (final Protection protection : bolt.findProtections(world, BoundingBox.of(center, radius, radius, radius))) {
            if (!(protection instanceof BlockProtection p) || !(all || p.getOwner().equals(viewer.getUniqueId()))) {
                continue;
            }
            // Never load chunks for this, the player can't see those blocks anyway
            if (world.isChunkLoaded(p.getX() >> 4, p.getZ() >> 4)) {
                highlight.add(world.getBlockAt(p.getX(), p.getY(), p.getZ()));
            }
        }
        highlights.put(viewer.getUniqueId(), highlight);
        return highlight.size();
    }

    private void tick() {
        highlights.values().removeIf(highlight -> {
            if (highlight.tick()) {
                return false;
            }
            highlight.remove();
            return true;
        });
    }

    private void clear(UUID uuid) {
        final Highlight highlight = highlights.remove(uuid);
        if (highlight != null) {
            highlight.remove();
        }
    }
}
