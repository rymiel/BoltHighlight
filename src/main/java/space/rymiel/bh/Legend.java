package space.rymiel.bh;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Color;

import java.util.List;

/**
 * Explains what the colors of a highlight mean.
 */
final class Legend {
    private Legend() {
    }

    /**
     * @param limit how many entries to show, the rest are only listed when hovering
     */
    static Component render(List<Entry> entries, int limit) {
        if (entries.size() <= limit) {
            return join(entries);
        }
        return Component.text()
                .append(join(entries.subList(0, limit)))
                .append(Component.text(", "))
                .append(Component.text("and %d more".formatted(entries.size() - limit), null, TextDecoration.UNDERLINED)
                        .hoverEvent(join(entries.subList(limit, entries.size()))))
                .build();
    }

    private static Component join(List<Entry> entries) {
        return Component.join(JoinConfiguration.commas(true), entries.stream().map(Entry::render).toList());
    }

    record Entry(Component name, Color color, long count) {
        private Component render() {
            return Component.text()
                    .append(name)
                    .append(Component.text(" (" + count + ")"))
                    .color(TextColor.color(color.asRGB()))
                    .build();
        }
    }
}
