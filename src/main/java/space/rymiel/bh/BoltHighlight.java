package space.rymiel.bh;

import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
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
import org.popcraft.bolt.util.Profiles;
import org.popcraft.bolt.util.Protections;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

public final class BoltHighlight extends JavaPlugin implements Listener {
    private static final String PERMISSION_ALL = "bolthighlight.all";
    private static final int DEFAULT_RADIUS = 32;
    private static final int MAX_RADIUS = 64;
    private static final int DURATION_TICKS = 30 * 20;
    private static final int TICK_INTERVAL = 5;
    private static final int COOLDOWN_TICKS = 2 * 20;
    private static final int MAX_COLORED_OWNERS = 10;

    private final Map<UUID, Highlight> highlights = new HashMap<>();
    private final Map<UUID, Integer> lastUsed = new HashMap<>();
    private final Palette palette = new Palette();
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
        lastUsed.remove(event.getPlayer().getUniqueId());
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
        final List<String> words = new ArrayList<>(List.of(args));
        int radius = DEFAULT_RADIUS;
        if (!words.isEmpty() && isNumber(words.getLast())) {
            radius = Math.clamp(Integer.parseInt(words.removeLast()), 1, MAX_RADIUS);
        }
        if (!words.isEmpty() && !player.hasPermission(PERMISSION_ALL)) {
            player.sendMessage(Component.text("You can only highlight your own protections"));
            return true;
        }
        final boolean all = !words.isEmpty() && "all".equalsIgnoreCase(words.getFirst());
        if (all && words.size() > 1) {
            return false;
        }
        final Set<UUID> owners = new HashSet<>();
        if (!all) {
            for (final String name : words) {
                final UUID owner = Profiles.findProfileByName(name).uuid();
                if (owner == null) {
                    player.sendMessage(Component.text("Unknown player: " + name));
                    return true;
                }
                owners.add(owner);
            }
        }
        final int now = getServer().getCurrentTick();
        final Integer last = lastUsed.get(player.getUniqueId());
        if (last != null && now - last < COOLDOWN_TICKS) {
            player.sendMessage(Component.text("Please wait a moment before highlighting again"));
            return true;
        }
        lastUsed.put(player.getUniqueId(), now);
        clear(player.getUniqueId());
        if (words.isEmpty()) {
            highlightOwn(player, radius);
        } else {
            highlightOwners(player, radius, all ? owner -> true : owners::contains);
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        final List<String> previous = List.of(args).subList(0, args.length - 1);
        final List<String> suggestions = new ArrayList<>();
        if (previous.isEmpty()) {
            suggestions.add("clear");
        }
        if (previous.isEmpty() || sender.hasPermission(PERMISSION_ALL) && !isNumber(previous.getLast()) && !"clear".equalsIgnoreCase(previous.getFirst())) {
            suggestions.add(String.valueOf(DEFAULT_RADIUS));
            if (sender.hasPermission(PERMISSION_ALL)) {
                if (previous.isEmpty()) {
                    suggestions.add("all");
                }
                if (previous.isEmpty() || !"all".equalsIgnoreCase(previous.getFirst())) {
                    getServer().getOnlinePlayers().stream().map(Player::getName).filter(name -> !previous.contains(name)).forEach(suggestions::add);
                }
            }
        }
        final String current = args[args.length - 1].toLowerCase();
        return suggestions.stream().filter(s -> s.toLowerCase().startsWith(current)).toList();
    }

    private static boolean isNumber(String s) {
        // Short enough to never overflow
        return s.matches("\\d{1,9}");
    }

    private void highlightOwn(Player viewer, int radius) {
        final UUID uuid = viewer.getUniqueId();
        final List<BlockProtection> protections = findProtections(viewer, radius, uuid::equals);
        final List<Legend.Entry> legend = groupBy(protections, BlockProtection::getType).entrySet().stream()
                .map(type -> new Legend.Entry(Protections.protectionType(type.getValue().getFirst(), viewer), palette.type(type.getKey()), type.getValue().size()))
                .toList();
        start(viewer, protections, p -> p.getOwner().equals(uuid) ? palette.type(p.getType()) : null);
        report(viewer, "Highlighting %d of your protections within %d blocks".formatted(protections.size(), radius), legend, legend.size());
    }

    private void highlightOwners(Player viewer, int radius, Predicate<UUID> owners) {
        final List<BlockProtection> protections = findProtections(viewer, radius, owners);
        // Only owners in the legend get a color
        final Map<UUID, Color> colors = new HashMap<>();
        final List<Legend.Entry> legend = new ArrayList<>();
        groupBy(protections, BlockProtection::getOwner).forEach((owner, owned) -> {
            final Color color = legend.size() < MAX_COLORED_OWNERS ? palette.owner(owner) : Color.WHITE;
            colors.put(owner, color);
            legend.add(new Legend.Entry(ownerName(owner), color, owned.size()));
        });
        start(viewer, protections, p -> owners.test(p.getOwner()) ? colors.getOrDefault(p.getOwner(), Color.WHITE) : null);
        report(viewer, "Highlighting %d protections within %d blocks".formatted(protections.size(), radius), legend, MAX_COLORED_OWNERS);
    }

    private List<BlockProtection> findProtections(Player viewer, int radius, Predicate<UUID> owners) {
        final Location center = viewer.getLocation();
        final World world = center.getWorld();
        final List<BlockProtection> protections = new ArrayList<>();
        for (final Protection protection : bolt.findProtections(world, BoundingBox.of(center, radius, radius, radius))) {
            if (!(protection instanceof BlockProtection p) || !owners.test(p.getOwner())) {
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

    private void start(Player viewer, List<BlockProtection> protections, Function<BlockProtection, Color> colors) {
        highlights.put(viewer.getUniqueId(), new Highlight(this, bolt, viewer, protections, colors, DURATION_TICKS));
    }

    private static void report(Player viewer, String message, List<Legend.Entry> legend, int limit) {
        viewer.sendMessage(Component.text(message));
        if (!legend.isEmpty()) {
            viewer.sendMessage(Legend.render(legend, limit));
        }
    }

    private static Component ownerName(UUID owner) {
        return Component.text(Objects.requireNonNullElse(Profiles.findProfileByUniqueId(owner).name(), "Unknown"));
    }

    private void tick() {
        highlights.values().removeIf(highlight -> {
            if (highlight.tick(TICK_INTERVAL)) {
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
