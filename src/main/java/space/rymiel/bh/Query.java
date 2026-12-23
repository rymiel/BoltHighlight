package space.rymiel.bh;

import org.bukkit.entity.Player;

import java.util.Set;
import java.util.UUID;

/**
 * What a player asked to highlight.
 *
 * @param owners whose protections to highlight, unused unless the scope is {@link Scope#PLAYERS}
 * @param live   whether it follows the player and stays until turned off
 */
record Query(Scope scope, Set<UUID> owners, int radius, boolean live) {
    static final String PERMISSION_ALL = "bolthighlight.all";
    static final String PERMISSION_LIVE = "bolthighlight.live";

    enum Scope {
        OWN, ALL, PLAYERS
    }

    boolean matches(Player viewer, UUID owner) {
        return switch (scope) {
            case OWN -> owner.equals(viewer.getUniqueId());
            case ALL -> true;
            case PLAYERS -> owners.contains(owner);
        };
    }

    boolean isAllowed(Player viewer) {
        return (scope == Scope.OWN || viewer.hasPermission(PERMISSION_ALL))
                && (!live || viewer.hasPermission(PERMISSION_LIVE));
    }
}
