package fr.graynaud.minecraft.franceplugin.common;

import fr.graynaud.minecraft.franceplugin.generation.CaveEntrances;
import fr.graynaud.minecraft.franceplugin.generation.FranceChunkGenerator;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileUnavailableException;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileWait;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.EnderSignal;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Roadmap 11.2: this world has no strongholds, so a thrown eye of ender would find nothing (vanilla does not even throw
 * it). It flies instead towards the nearest End portal at the bottom of a pothole ({@link CaveEntrances}), found from
 * the data like {@code /locate} finds a structure, without anything built. As in vanilla, the eye is used up, and
 * breaks one time in five.
 */
public final class EnderEyeListener implements Listener {

    private final Plugin plugin;

    public EnderEyeListener(Plugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        ItemStack item = event.getItem();
        EquipmentSlot hand = event.getHand();
        if (item == null || item.getType() != Material.ENDER_EYE || hand == null) {
            return;
        }
        Block block = event.getClickedBlock();
        if (block != null && block.getType() == Material.END_PORTAL_FRAME) {
            // Into a frame: vanilla
            return;
        }
        Player player = event.getPlayer();
        World world = player.getWorld();
        if (!(world.getGenerator() instanceof FranceChunkGenerator) || player.hasCooldown(Material.ENDER_EYE)) {
            return;
        }

        event.setUseItemInHand(Event.Result.DENY);
        event.setUseInteractedBlock(Event.Result.DENY);
        player.setCooldown(Material.ENDER_EYE, 20);
        long seed = world.getSeed();
        int minHeight = world.getMinHeight();
        int x = player.getLocation().getBlockX();
        int z = player.getLocation().getBlockZ();

        Bukkit.getScheduler().runTaskAsynchronously(this.plugin, () -> {
            BlockPos portal;
            try {
                portal = TileWait.withoutWaiting(() -> CaveEntrances.nearestPortal(seed, minHeight, x, z));
            } catch (TileUnavailableException e) {
                Bukkit.getScheduler().runTask(this.plugin, () -> player.sendActionBar(Component.text("Données du terrain indisponibles", NamedTextColor.RED)));
                return;
            }
            Bukkit.getScheduler().runTask(this.plugin, () -> launch(player, hand, portal));
        });
    }

    private static void launch(Player player, EquipmentSlot hand, BlockPos portal) {
        if (!player.isOnline()) {
            return;
        }
        if (portal == null) {
            player.sendActionBar(Component.text("L'œil de l'Ender ne trouve aucun portail"));
            return;
        }
        ItemStack held = player.getInventory().getItem(hand);
        if (held.getType() != Material.ENDER_EYE) {
            return;
        }

        World world = player.getWorld();
        Location from = player.getEyeLocation().subtract(0, 0.5, 0);
        Location target = new Location(world, portal.getX() + 0.5, portal.getY(), portal.getZ() + 0.5);
        world.spawn(from, EnderSignal.class, signal -> {
            signal.setItem(new ItemStack(Material.ENDER_EYE));
            signal.setTargetLocation(target);
            signal.setDropItem(ThreadLocalRandom.current().nextInt(5) > 0);
        });
        world.playSound(from, Sound.ENTITY_ENDER_EYE_LAUNCH, SoundCategory.NEUTRAL, 0.5f, 0.4f / (ThreadLocalRandom.current().nextFloat() * 0.4f + 0.8f));
        player.swingHand(hand);
        if (player.getGameMode() != GameMode.CREATIVE) {
            held.subtract();
        }
    }
}
