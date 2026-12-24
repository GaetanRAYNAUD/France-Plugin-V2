package fr.graynaud.minecraft.franceplugin.common;

import fr.graynaud.minecraft.franceplugin.FrancePlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Teleportations that never hold the main thread: the chunk may take long to generate, or wait for its tiles.
 */
public final class Teleports {

    /**
     * Time after which the sender is told that the place is being generated, in ticks.
     */
    private static final long PATIENCE = 30;

    /**
     * The last place each entity asked for, until it gets there.
     */
    private static final Map<UUID, CompletableFuture<Location>> LAST = new ConcurrentHashMap<>();

    private Teleports() {
    }

    /**
     * Teleports onto the ground of a column, at {@code x + offset}, {@code z + offset}.
     *
     * @param arrived called on the main thread with the place reached
     */
    public static void toGround(CommandSender sender, Entity entity, World world, int x, int z, double offset, Consumer<Location> arrived) {
        CompletableFuture<Location> place = world.getChunkAtAsync(x >> 4, z >> 4, true)
                                                 .thenApply(_ -> new Location(world, x + offset, world.getHighestBlockYAt(x, z) + 1, z + offset));
        follow(sender, entity, place, arrived);
    }

    /**
     * Teleports to a place whose height is known.
     */
    public static void to(CommandSender sender, Entity entity, Location location, Consumer<Location> arrived) {
        follow(sender, entity, CompletableFuture.completedFuture(location), arrived);
    }

    private static void follow(CommandSender sender, Entity entity, CompletableFuture<Location> place, Consumer<Location> arrived) {
        Plugin plugin = JavaPlugin.getPlugin(FrancePlugin.class);
        UUID id = entity.getUniqueId();
        LAST.put(id, place);
        // A place asked for before the last one would take the entity away from it, once its chunk is generated
        CompletableFuture<Void> done = place.thenCompose(location -> LAST.get(id) != place ? CompletableFuture.completedFuture(null)
                                                                                          : entity.teleportAsync(location).thenAccept(moved -> {
            if (moved) {
                arrived.accept(location);
            } else {
                sender.sendMessage(Component.text("Téléportation impossible", NamedTextColor.RED));
            }
        }));
        done.whenComplete((_, _) -> LAST.remove(id, place));
        done.exceptionally(e -> {
            plugin.getLogger().warning("Teleportation failed: " + e);
            sender.sendMessage(Component.text("Téléportation impossible", NamedTextColor.RED));
            return null;
        });
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!done.isDone()) {
                sender.sendMessage(Component.text("Génération du lieu en cours…", NamedTextColor.GRAY));
            }
        }, PATIENCE);
    }
}
