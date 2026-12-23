package space.rymiel.bh;

import org.bukkit.configuration.Configuration;

/**
 * @param duration     in seconds
 * @param liveInterval in seconds
 * @param tickInterval in ticks
 */
record Settings(int duration, int defaultRadius, int maxRadius, int liveInterval, int tickInterval) {
    static Settings load(Configuration config) {
        final int maxRadius = positive(config, "max-radius");
        return new Settings(
                positive(config, "duration"),
                Math.min(positive(config, "default-radius"), maxRadius),
                maxRadius,
                positive(config, "live-interval"),
                positive(config, "tick-interval")
        );
    }

    private static int positive(Configuration config, String key) {
        return Math.max(1, config.getInt(key));
    }
}
