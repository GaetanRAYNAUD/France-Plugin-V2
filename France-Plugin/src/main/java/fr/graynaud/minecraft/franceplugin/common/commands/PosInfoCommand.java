package fr.graynaud.minecraft.franceplugin.common.commands;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import fr.graynaud.minecraft.franceplugin.common.Lambert93Utils;
import fr.graynaud.minecraft.franceplugin.generation.terrain.ElevationService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.GroundService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.RoadsService;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TrainsService;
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
import org.bukkit.Location;

import java.awt.Color;
import java.util.Locale;

public class PosInfoCommand {

    private static final int NEGATIVE_MARGIN = 64;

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

    private static int inspectGivenPos(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        BlockPositionResolver resolver = context.getArgument("location", BlockPositionResolver.class);
        BlockPosition pos = resolver.resolve(context.getSource());
        int minHeight = context.getSource().getLocation().getWorld().getMinHeight();
        return sendInfo(context, pos.blockX(), pos.blockY(), pos.blockZ(), minHeight);
    }

    private static int sendInfo(CommandContext<CommandSourceStack> context, int x, int y, int z, int minHeight) {
        BlockPos blockPos = new BlockPos(x, 0, z);
        float elevation = ElevationService.getInstance().getData(blockPos);
        int generatedY = (int) (elevation + minHeight + NEGATIVE_MARGIN);
        Color ground = GroundService.getInstance().getData(blockPos);
        Color road = RoadsService.getInstance().getData(blockPos);
        int train = TrainsService.getInstance().getData(blockPos);

        int lambertX = Lambert93Utils.blockToLambertX(x);
        int lambertZ = Lambert93Utils.blockToLambertZ(z);
        double[] gps = Lambert93Utils.lambertToWgs84(lambertX, lambertZ);
        String gpsText = String.format(Locale.ROOT, "%.6f, %.6f", gps[0], gps[1]);

        Component message = Component.text()
                                     .append(Component.text("=== Infos position ===", NamedTextColor.GOLD))
                                     .appendNewline()
                                     .append(line("Minecraft", x + ", " + y + ", " + z))
                                     .appendNewline()
                                     .append(line("Lambert 93", lambertX + ", " + lambertZ))
                                     .appendNewline()
                                     .append(line("GPS", gpsText)
                                                     .clickEvent(ClickEvent.copyToClipboard(gpsText))
                                                     .hoverEvent(HoverEvent.showText(Component.text("Copier la latitude, longitude"))))
                                     .appendNewline()
                                     .append(line("Élévation", String.format("%.1f m (Y=%d)", elevation, generatedY)))
                                     .appendNewline()
                                     .append(line("Terrain", describeGround(ground) + " " + formatRgb(ground)))
                                     .appendNewline()
                                     .append(line("Route", describeRoad(road) + " " + formatRgb(road)))
                                     .appendNewline()
                                     .append(line("Voie ferrée", train > 0
                                                                 ? train + " m (Y=" + (train + minHeight + NEGATIVE_MARGIN) + ")"
                                                                 : "Aucune"))
                                     .build();

        context.getSource().getSender().sendMessage(message);
        return 1;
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
            return "Forêt ouverte (feuillus clairsemés)";
        } else if (GroundService.PINE_TREE_COLOR.equals(ground)) {
            return "Forêt fermée de conifères";
        } else if (GroundService.MIXED_FOREST_COLOR.equals(ground)) {
            return "Forêt fermée mixte";
        } else if (GroundService.POPLAR_COLOR.equals(ground)) {
            return "Peupleraie";
        } else if (GroundService.MANGROVE_TREE_COLOR.equals(ground)) {
            return "Mangrove";
        } else if (GroundService.HEDGE_COLOR.equals(ground)) {
            return "Haie";
        } else if (GroundService.BUSH_COLOR.equals(ground)) {
            return "Lande ligneuse (buissons)";
        } else if (GroundService.SUGAR_COLOR.equals(ground)) {
            return "Canne à sucre";
        } else if (ground.getBlue() > 0 && ground.getRed() == 0 && ground.getGreen() == 0) {
            return "Eau (profondeur : " + Math.max(ground.getBlue() - 1, 1) + " bloc(s))";
        } else if (ground.getBlue() == 0 && ground.getRed() == 0 && ground.getGreen() == 0) {
            return "Herbe / Prairie (sans donnée BD TOPO)";
        }
        return "Inconnu";
    }

    private static String describeRoad(Color road) {
        if (RoadsService.ROAD_COLOR.equals(road)) {
            return "Route";
        } else if (RoadsService.PATH_COLOR.equals(road)) {
            return "Chemin / Sentier";
        } else if (Color.BLACK.equals(road)) {
            return "Aucune";
        }
        return "Autre";
    }

    private static String formatRgb(Color color) {
        return "(" + color.getRed() + ", " + color.getGreen() + ", " + color.getBlue() + ")";
    }
}
