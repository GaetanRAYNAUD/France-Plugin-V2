package fr.graynaud.minecraft.franceplugin.common.places;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.generation.FranceChunkGenerator;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shows where the players are (roadmap 9.1 and 9.2): every 2 s, for each player who moved at least
 * {@value #MOVE} blocks, asks the tile server what is there (off the main thread), then shows the name of a new place in
 * the action bar (9.1) and a title on entering a park or a reserve (9.2, entry only).
 */
public final class PlaceNotifier implements Listener {

    private static final int PERIOD = 40;

    private static final int MOVE = 8;

    private static final Title.Times PARK_TIMES = Title.Times.times(Duration.ofMillis(500), Duration.ofSeconds(3), Duration.ofSeconds(1));

    /**
     * The kind at the head of a park name, then the article: {@code Parc Naturel Régional des Volcans d'Auvergne}.
     */
    private static final Pattern PARK_NAME = Pattern.compile(
            "^(Parc national|Parc naturel régional|Parc naturel marin|Réserve naturelle(?: nationale| régionale)?)\\s+(?:des |du |de la |de l'|d'|de )?(.+)$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private final Plugin plugin;

    private final boolean names;

    private final boolean parks;

    private final Map<UUID, State> states = new ConcurrentHashMap<>();

    private static final class State {

        private Location asked;

        private volatile boolean busy;

        private String place;

        private String park;

        private String lake;
    }

    public PlaceNotifier(Plugin plugin, boolean names, boolean parks) {
        this.plugin = plugin;
        this.names = names;
        this.parks = parks;
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(this, this.plugin);
        Bukkit.getScheduler().runTaskTimer(this.plugin, this::tick, PERIOD, PERIOD);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        this.states.remove(event.getPlayer().getUniqueId());
    }

    private void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Location location = player.getLocation();
            if (!(location.getWorld().getGenerator() instanceof FranceChunkGenerator)) {
                continue;
            }

            State state = this.states.computeIfAbsent(player.getUniqueId(), _ -> new State());
            if (state.busy || (state.asked != null && state.asked.getWorld() == location.getWorld() && state.asked.distanceSquared(location) < MOVE * MOVE)) {
                continue;
            }

            Territory territory = Territory.at(location.getBlockX(), location.getBlockZ());
            if (territory == null || !territory.isReady()) {
                continue; // the ocean between the territories
            }

            state.asked = location;
            state.busy = true;
            int x = territory.toProjectedX(location.getBlockX());
            int y = territory.toProjectedY(location.getBlockZ());
            Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
                try {
                    PlaceClient.Here here = PlaceClient.at(territory, x, y);
                    Bukkit.getScheduler().runTask(this.plugin, () -> show(player, state, here));
                } catch (Exception e) {
                    this.plugin.getLogger().log(Level.FINE, "Place lookup failed", e);
                } finally {
                    state.busy = false;
                }
            });
        }
    }

    private void show(Player player, State state, PlaceClient.Here here) {
        if (!player.isOnline() || here == null) {
            return;
        }

        if (this.names) {
            String place = here.place() == null ? null : here.place().name();
            String lake = here.lake() == null ? null : here.lake().name();
            Component text = Component.empty();
            boolean changed = false;

            if (place != null && !place.equals(state.place)) {
                text = text.append(name(here.place()));
                changed = true;
            }
            if (lake != null && !lake.equals(state.lake)) {
                text = (changed ? text.append(Component.text("  ·  ", NamedTextColor.GRAY)) : text).append(name(here.lake()));
                changed = true;
            }
            if (changed) {
                player.sendActionBar(text);
            }
            state.place = place;
            state.lake = lake;
        }

        if (this.parks) {
            String park = here.park() == null ? null : here.park().name();
            if (park != null && !Objects.equals(park, state.park)) {
                player.showTitle(parkTitle(park, here.park().nature()));
            }
            state.park = park;
        }
    }

    /**
     * A title does not wrap: the kind of park goes into the subtitle and only the proper name stays in the title,
     * {@code Volcans d'Auvergne} over {@code Parc Naturel Régional}.
     */
    static Title parkTitle(String park, String nature) {
        Matcher matcher = PARK_NAME.matcher(park);
        String title = park;
        String subtitle = nature;
        if (matcher.matches()) {
            subtitle = matcher.group(1);
            title = Character.toUpperCase(matcher.group(2).charAt(0)) + matcher.group(2).substring(1);
        }
        return Title.title(Component.text(title, NamedTextColor.GREEN), Component.text(subtitle, NamedTextColor.GRAY), PARK_TIMES);
    }

    static Component name(PlaceClient.Place place) {
        Component name = Component.text(place.name(), NamedTextColor.WHITE);
        String label = place.label();
        return label.isEmpty() ? name : name.append(Component.text(" (" + label + ")", NamedTextColor.GRAY));
    }
}
