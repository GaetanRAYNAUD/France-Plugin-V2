package fr.graynaud.minecraft.franceplugin.common.commands;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.graynaud.minecraft.franceplugin.FrancePlugin;
import fr.graynaud.minecraft.franceplugin.generation.CaveEntrances;
import fr.graynaud.minecraft.franceplugin.generation.FranceChunkGenerator;
import fr.graynaud.minecraft.franceplugin.generation.OceanMonuments;
import fr.graynaud.minecraft.franceplugin.generation.terrain.BiomeService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GeologyService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileUnavailableException;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileWait;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import io.papermc.paper.math.BlockPosition;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.minecraft.core.BlockPos;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.awt.Color;

import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

public class PosInfoCommand {

    private static final String UNAVAILABLE = "Données du terrain indisponibles (serveur de tuiles)";

    public static void register(Commands dispatcher) {
        dispatcher.register(Commands.literal("posinfo")
                                    .requires(stack -> stack.getSender().hasPermission("minecraft.command.teleport"))
                                    .executes(PosInfoCommand::inspectCurrentPos)
                                    .then(Commands.argument("location", ArgumentTypes.blockPosition())
                                                  .executes(PosInfoCommand::inspectGivenPos))
                                    .build());
    }

    private static int inspectCurrentPos(CommandContext<CommandSourceStack> context) {
        Location loc = context.getSource().getLocation();
        return sendInfo(context, loc.getBlockX(), loc.getBlockY(), loc.getBlockZ(), loc.getWorld().getMinHeight());
    }

    /**
     * The End portal the eyes of ender fly to from here (roadmap 11.2), and how far it is.
     */
    private static String portal(long seed, int x, int z, int minHeight) {
        BlockPos portal = CaveEntrances.nearestPortal(seed, minHeight, x, z);
        if (portal == null) {
            return "aucun trouvé";
        }
        return String.format(Locale.ROOT, "%d %d %d%s, à %d m", portal.getX(), portal.getY(), portal.getZ(), gps(portal),
                             Math.round(Math.hypot(portal.getX() - x, portal.getZ() - z)));
    }

    private static int inspectGivenPos(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        BlockPositionResolver resolver = context.getArgument("location", BlockPositionResolver.class);
        BlockPosition pos = resolver.resolve(context.getSource());
        int minHeight = context.getSource().getLocation().getWorld().getMinHeight();
        return sendInfo(context, pos.blockX(), pos.blockY(), pos.blockZ(), minHeight);
    }

    private static int sendInfo(CommandContext<CommandSourceStack> context, int x, int y, int z, int minHeight) {
        try {
            return TileWait.withoutWaiting(() -> describe(context, x, y, z, minHeight));
        } catch (TileUnavailableException e) {
            context.getSource().getSender().sendMessage(Component.text(UNAVAILABLE, NamedTextColor.RED));
            return 0;
        }
    }

    private static int describe(CommandContext<CommandSourceStack> context, int x, int y, int z, int minHeight) {
        BlockPos blockPos = new BlockPos(x, 0, z);
        float elevation = ElevationService.getInstance().getData(blockPos);
        int generatedY = FranceChunkGenerator.surfaceY(blockPos, minHeight);
        Color ground = GroundService.getInstance().getData(blockPos);

        Component message = Component.text()
                                     .append(Component.text("=== Infos position ===", NamedTextColor.GOLD))
                                     .appendNewline()
                                     .append(copyableLine("Minecraft", x + " " + y + " " + z, "Copier les coordonnées Minecraft"))
                                     .appendNewline()
                                     .append(describeTerritory(x, z))
                                     .appendNewline()
                                     .append(line("Élévation", String.format("%.1f m (Y=%d%s)", elevation, generatedY, FranceChunkGenerator.isHalf(blockPos) ? ", +½ : demi-dalle si le bloc en a une" : "")))
                                     .appendNewline()
                                     .append(line("Terrain", describeGround(ground) + " " + formatRgb(ground)))
                                     .appendNewline()
                                     .append(line("Biome", BiomeService.getInstance().getData(blockPos).getKey().getKey()))
                                     .appendNewline()
                                     .append(line("Géologie", describeGeology(GeologyService.getInstance().getData(blockPos))))
                                     .build();

        CommandSender sender = context.getSource().getSender();
        sender.sendMessage(message);
        // The search reads the tiles of many potholes and caverns (seconds): off the main thread, its own message
        long seed = context.getSource().getLocation().getWorld().getSeed();
        later(sender, "Portail de l'End", x, z, () -> portal(seed, x, z, minHeight));
        if (JavaPlugin.getPlugin(FrancePlugin.class).getConfig().getBoolean("ocean-monuments", true)) {
            later(sender, "Monument océanique", x, z, () -> monument(seed, x, z, minHeight));
        }
        return 1;
    }

    /**
     * The territory of a block, with its projected and GPS coordinates.
     */
    private static Component describeTerritory(int x, int z) {
        Territory territory = Territory.at(x, z);
        if (territory == null) {
            return line("Territoire", "aucun (océan)");
        }
        String projected = territory.toProjectedX(x) + ", " + territory.toProjectedY(z);
        double[] gps = territory.toGps(x, z);
        return Component.text()
                        .append(line("Territoire", territory.label() + (territory.isReady() ? "" : " (pas encore généré)")))
                        .appendNewline()
                        .append(copyableLine(territory.projectionLabel(), projected, "Copier X, Y " + territory.projectionLabel()))
                        .appendNewline()
                        .append(copyableLine("GPS", String.format(Locale.ROOT, "%.6f, %.6f", gps[0], gps[1]), "Copier la latitude, longitude"))
                        .build();
    }

    /**
     * Sends a line computed off the main thread, as its own message.
     */
    private static void later(CommandSender sender, String label, int x, int z, Supplier<String> text) {
        CompletableFuture.supplyAsync(() -> {
            try {
                return TileWait.withoutWaiting(text);
            } catch (TileUnavailableException e) {
                return UNAVAILABLE;
            }
        }).thenAccept(value -> {
            sender.sendMessage(line(label, value));
            if (!(sender instanceof Player)) {
                // An RCON reply is already sent: the server log keeps the answer
                Bukkit.getConsoleSender().sendMessage(line(label + " depuis " + x + " " + z, value));
            }
        });
    }

    /**
     * The nearest ocean monument (roadmap 11.9), within 32 km.
     */
    private static String monument(long seed, int x, int z, int minHeight) {
        OceanMonuments.Site site = OceanMonuments.nearest(seed, minHeight, x, z, 8);
        if (site == null) {
            return "aucun à moins de 32 km";
        }
        BlockPos top = site.centre();
        return String.format(Locale.ROOT, "toit %d %d %d%s, à %d m", top.getX(), top.getY(), top.getZ(), gps(top),
                             Math.round(Math.hypot(top.getX() - x, top.getZ() - z)));
    }

    /**
     * GPS coordinates of a block in brackets, nothing in the ocean between the territories.
     */
    private static String gps(BlockPos pos) {
        Territory territory = Territory.at(pos.getX(), pos.getZ());
        if (territory == null) {
            return "";
        }
        double[] gps = territory.toGps(pos.getX(), pos.getZ());
        return String.format(Locale.ROOT, " (GPS %.5f, %.5f)", gps[0], gps[1]);
    }

    private static Component copyableLine(String label, String value, String hover) {
        return line(label, value).clickEvent(ClickEvent.copyToClipboard(value)).hoverEvent(HoverEvent.showText(Component.text(hover)));
    }

    private static Component line(String label, String value) {
        return Component.text(label + " : ", NamedTextColor.GRAY)
                        .append(Component.text(value, NamedTextColor.WHITE));
    }

    private static String describeGround(Color ground) {
        if (GroundService.GRAVEL_COLOR.equals(ground)) {
            return "Graviers / galets";
        } else if (GroundService.ROCHER_COLOR.equals(ground)) {
            return "Rocher";
        } else if (GroundService.SAND_COLOR.equals(ground)) {
            return "Sable";
        } else if (Color.GREEN.equals(ground)) {
            return "Forêt fermée de feuillus / Bois";
        } else if (GroundService.OPEN_FOREST_COLOR.equals(ground)) {
            return "Forêt ouverte / Peupleraie (feuillus clairsemés)";
        } else if (GroundService.PINE_TREE_COLOR.equals(ground)) {
            return "Forêt fermée de conifères";
        } else if (GroundService.MIXED_FOREST_COLOR.equals(ground)) {
            return "Forêt fermée mixte";
        } else if (GroundService.BUSH_COLOR.equals(ground)) {
            return "Lande ligneuse (buissons)";
        } else if (GroundService.MANGROVE_COLOR.equals(ground)) {
            return "Mangrove";
        } else if (GroundService.SOURCE_COLOR.equals(ground)) {
            return "Source";
        } else if (GroundService.GLACIER_COLOR.equals(ground)) {
            return "Glacier, névé";
        } else if (GroundService.isSea(ground)) {
            return "Mer (profondeur : " + GroundService.waterDepth(ground) + " bloc(s))";
        } else if (GroundService.isMarsh(ground)) {
            return "Marais (profondeur : " + GroundService.waterDepth(ground) + " bloc(s))";
        } else if (GroundService.isWater(ground)) {
            return "Eau (profondeur : " + GroundService.waterDepth(ground) + " bloc(s))";
        } else if (ground.getBlue() == 0 && ground.getRed() == 0 && ground.getGreen() == 0) {
            return "Herbe / Prairie (sans donnée BD TOPO)";
        }
        return "Inconnu";
    }

    private static String formatRgb(Color color) {
        return "(" + color.getRed() + ", " + color.getGreen() + ", " + color.getBlue() + ")";
    }

    private static String describeGeology(int geology) {
        String deposit = switch (GeologyService.deposit(geology)) {
            case 1 -> ", gisement de charbon";
            case 2 -> ", gisement de fer";
            case 3 -> ", gisement de cuivre";
            case 4 -> ", gisement d'or";
            default -> "";
        };
        return GeologyService.rockName(geology) + " (" + GeologyService.rock(geology).getKey().getKey() + "), sol : " +
               GeologyService.soil(geology).label() + deposit;
    }
}
