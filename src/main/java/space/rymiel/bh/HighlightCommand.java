package space.rymiel.bh;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.popcraft.bolt.util.Profiles;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

final class HighlightCommand implements TabExecutor {
    private final BoltHighlight plugin;
    private final Settings settings;

    HighlightCommand(BoltHighlight plugin, Settings settings) {
        this.plugin = plugin;
        this.settings = settings;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage(Component.text("Only players can see highlights"));
            return true;
        }
        final List<String> words = new ArrayList<>(List.of(args));
        if (words.size() == 1 && "clear".equalsIgnoreCase(words.getFirst())) {
            player.sendMessage(Component.text(plugin.clear(player) ? "Highlight turned off" : "You have no active highlight"));
            return true;
        }
        if (words.size() == 1 && "legend".equalsIgnoreCase(words.getFirst())) {
            showLegend(player);
            return true;
        }
        final boolean live = !words.isEmpty() && "live".equalsIgnoreCase(words.getFirst());
        if (live) {
            words.removeFirst();
        }
        if (live && !player.hasPermission(Query.PERMISSION_LIVE)) {
            player.sendMessage(Component.text("You can't use live highlights"));
            return true;
        }
        Query.Scope scope = Query.Scope.OWN;
        if (!words.isEmpty() && !isNumber(words.getFirst())) {
            switch (words.removeFirst().toLowerCase()) {
                case "all" -> scope = Query.Scope.ALL;
                case "player" -> scope = Query.Scope.PLAYERS;
                default -> {
                    return false;
                }
            }
        }
        if (scope != Query.Scope.OWN && !player.hasPermission(Query.PERMISSION_ALL)) {
            player.sendMessage(Component.text("You can only highlight your own protections"));
            return true;
        }
        // The first word after "player" is always a name, even if it's a number
        final int names = scope == Query.Scope.PLAYERS ? 1 : 0;
        int radius = settings.defaultRadius();
        if (words.size() > names && isNumber(words.getLast())) {
            radius = Math.clamp(Integer.parseInt(words.removeLast()), 1, settings.maxRadius());
        }
        if ((scope == Query.Scope.PLAYERS) == words.isEmpty()) {
            return false;
        }
        final Set<UUID> owners = new HashSet<>();
        for (final String name : words) {
            final UUID owner = Profiles.findProfileByName(name).uuid();
            if (owner == null) {
                player.sendMessage(Component.text("Unknown player: " + name));
                return true;
            }
            owners.add(owner);
        }
        if (!plugin.tryUse(player)) {
            player.sendMessage(Component.text("Please wait a moment before highlighting again"));
            return true;
        }
        final Query query = new Query(scope, owners, radius, live);
        plugin.start(player, query, result -> sendStarted(player, query, result));
        return true;
    }

    private void sendStarted(Player player, Query query, Scanner.Result result) {
        final boolean own = query.scope() == Query.Scope.OWN;
        if (query.live()) {
            player.sendMessage(Component.text()
                    .append(Component.text("Highlighting %s within %d blocks as you move.".formatted(own ? "your protections" : "protections", query.radius())))
                    .append(Component.newline())
                    .append(button("Show legend", "legend", NamedTextColor.AQUA))
                    .append(Component.space())
                    .append(button("Turn off", "clear", NamedTextColor.RED)));
            return;
        }
        player.sendMessage(Component.text()
                .append(Component.text("Highlighting %d %s within %d blocks for %d seconds.".formatted(
                        result.protections().size(), own ? "of your protections" : "protections", query.radius(), settings.duration())))
                .append(Component.newline())
                .append(button("Turn off", "clear", NamedTextColor.RED)));
        if (!result.protections().isEmpty()) {
            player.sendMessage(result.legend());
        }
    }

    private void showLegend(Player player) {
        final Scanner.Result result = plugin.current(player);
        if (result == null) {
            player.sendMessage(Component.text("You have no active highlight"));
        } else if (result.protections().isEmpty()) {
            player.sendMessage(Component.text("Nothing is highlighted nearby"));
        } else {
            player.sendMessage(result.legend());
        }
    }

    private static Component button(String text, String subcommand, NamedTextColor color) {
        return Component.text("[" + text + "]", color, TextDecoration.BOLD)
                .hoverEvent(Component.text("/bolthighlight " + subcommand))
                .clickEvent(ClickEvent.runCommand("/bolthighlight " + subcommand));
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        final String current = args[args.length - 1].toLowerCase();
        return suggestions(sender, new ArrayList<>(List.of(args).subList(0, args.length - 1))).stream()
                .filter(s -> s.toLowerCase().startsWith(current))
                .toList();
    }

    private List<String> suggestions(CommandSender sender, List<String> previous) {
        final List<String> suggestions = new ArrayList<>();
        final boolean canLive = sender.hasPermission(Query.PERMISSION_LIVE);
        if (previous.isEmpty()) {
            suggestions.addAll(List.of("clear", "legend"));
            if (canLive) {
                suggestions.add("live");
            }
        } else if (canLive && "live".equalsIgnoreCase(previous.getFirst())) {
            previous.removeFirst();
        }
        final String radius = String.valueOf(settings.defaultRadius());
        final boolean canAll = sender.hasPermission(Query.PERMISSION_ALL);
        if (previous.isEmpty()) {
            suggestions.add(radius);
            if (canAll) {
                suggestions.addAll(List.of("all", "player"));
            }
        } else if (canAll && previous.size() == 1 && "all".equalsIgnoreCase(previous.getFirst())) {
            suggestions.add(radius);
        } else if (canAll && "player".equalsIgnoreCase(previous.getFirst())) {
            final List<String> names = previous.subList(1, previous.size());
            if (names.size() > 1 && isNumber(names.getLast())) {
                return suggestions;
            }
            if (!names.isEmpty()) {
                suggestions.add(radius);
            }
            Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(name -> !names.contains(name)).forEach(suggestions::add);
        }
        return suggestions;
    }

    private static boolean isNumber(String s) {
        // Short enough to never overflow
        return s.matches("\\d{1,9}");
    }
}
