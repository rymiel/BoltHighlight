package space.rymiel.bh;

import org.bukkit.Color;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Picks bright glow colors for protection types and owners.
 */
final class Palette {
    // Generally, the more others can do with it, the warmer the color
    private static final Map<String, Color> TYPES = Map.of(
            "private", Color.fromRGB(0x55FF55),
            "display", Color.fromRGB(0x55FFFF),
            "deposit", Color.fromRGB(0xFFFF55),
            "withdrawal", Color.fromRGB(0xFFAA00),
            "public", Color.fromRGB(0xFF5555)
    );
    private static final float SATURATION = 0.65f;
    // Successive multiples of this are always far apart from each other
    private static final float GOLDEN_RATIO = 0.618034f;

    private final Map<UUID, Color> owners = new HashMap<>();

    Color type(String type) {
        final Color color = TYPES.get(type);
        // Custom type from the Bolt config
        return color != null ? color : hue((type.hashCode() & 0xFFFF) / 65536f);
    }

    /**
     * Owners keep their color until the server restarts.
     */
    Color owner(UUID owner) {
        return owners.computeIfAbsent(owner, ignored -> hue(owners.size() * GOLDEN_RATIO));
    }

    private static Color hue(float hue) {
        return Color.fromRGB(java.awt.Color.HSBtoRGB(hue, SATURATION, 1) & 0xFFFFFF);
    }
}
