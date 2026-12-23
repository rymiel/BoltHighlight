package space.rymiel.bh;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.popcraft.bolt.BoltAPI;
import org.popcraft.bolt.BoltPlugin;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

public final class BoltHighlight extends JavaPlugin implements Listener {
    private static final int COOLDOWN_TICKS = 2 * 20;

    private final Map<UUID, Highlight> highlights = new HashMap<>();
    private final Map<UUID, Integer> lastUsed = new HashMap<>();
    private Settings settings;
    private BoltAPI bolt;
    private Scanner scanner;

    @Override
    public void onEnable() {
        this.bolt = getServer().getServicesManager().load(BoltAPI.class);
        if (this.bolt == null) {
            getLogger().severe("Bolt API is not available, disabling");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        saveDefaultConfig();
        this.settings = Settings.load(this.getConfig());
        this.scanner = new Scanner(this, getPlugin(BoltPlugin.class).getBolt());
        Objects.requireNonNull(getCommand("bolthighlight")).setExecutor(new HighlightCommand(this, this.settings));
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, this::tick, settings.tickInterval(), settings.tickInterval());
    }

    @Override
    public void onDisable() {
        highlights.values().forEach(Highlight::remove);
        highlights.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastUsed.remove(event.getPlayer().getUniqueId());
        clear(event.getPlayer());
    }

    @EventHandler
    public void onChangedWorld(PlayerChangedWorldEvent event) {
        final Highlight highlight = highlights.get(event.getPlayer().getUniqueId());
        if (highlight == null) {
            return;
        }
        if (highlight.isLive()) {
            highlight.rescan();
        } else {
            clear(event.getPlayer());
        }
    }

    /**
     * @return false if the player has highlighted something too recently
     */
    boolean tryUse(Player player) {
        final int now = getServer().getCurrentTick();
        final Integer last = lastUsed.get(player.getUniqueId());
        if (last != null && now - last < COOLDOWN_TICKS) {
            return false;
        }
        lastUsed.put(player.getUniqueId(), now);
        return true;
    }

    /**
     * Replaces the current highlight of the player, if there is one.
     *
     * @param onStart called once the protections have been found, unless it's turned off before that
     */
    void start(Player viewer, Query query, Consumer<Scanner.Result> onStart) {
        clear(viewer);
        final int seconds = query.live() ? settings.liveInterval() : settings.duration();
        highlights.put(viewer.getUniqueId(), new Highlight(this, bolt, scanner, viewer, query, seconds * 20L, onStart));
    }

    /**
     * @return what is currently highlighted for the player, or null if there is no highlight
     */
    Scanner.Result current(Player viewer) {
        final Highlight highlight = highlights.get(viewer.getUniqueId());
        return highlight == null ? null : highlight.result();
    }

    /**
     * @return false if there was no highlight
     */
    boolean clear(Player viewer) {
        final Highlight highlight = highlights.remove(viewer.getUniqueId());
        if (highlight == null) {
            return false;
        }
        highlight.remove();
        return true;
    }

    private void tick() {
        highlights.values().removeIf(highlight -> {
            if (highlight.tick(settings.tickInterval())) {
                return false;
            }
            highlight.remove();
            return true;
        });
    }
}
