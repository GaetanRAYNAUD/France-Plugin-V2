package fr.graynaud.minecraft.franceplugin.common.commands;

import java.util.ArrayList;
import java.util.Comparator;
import fr.graynaud.minecraft.franceplugin.common.Teleports;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import fr.graynaud.minecraft.franceplugin.common.places.PlaceClient;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.MessageComponentSerializer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.command.CommandSender;

import java.io.IOException;
import java.util.List;

/**
 * {@code /tplieu <name>} (roadmap 9.3): teleports onto the ground at the best match among the named places of the BD
 * TOPO (summits, passes, lakes, parks, lieux-dits...), accents and case ignored. The other matches are listed below,
 * each a click away. The territory where the command runs is searched first, the others when it has no match. A park or a lake is reached at the centre of its box.
 */
public class TpLieuCommand {

    private static final SimpleCommandExceptionType NOT_FOUND = new SimpleCommandExceptionType(
            MessageComponentSerializer.message().serialize(Component.text("Aucun lieu de ce nom")));

    private static final SimpleCommandExceptionType SERVER_DOWN = new SimpleCommandExceptionType(
            MessageComponentSerializer.message().serialize(Component.text("Serveur de tuiles injoignable")));

    private static final SimpleCommandExceptionType NO_ENTITY = new SimpleCommandExceptionType(
            MessageComponentSerializer.message().serialize(Component.text("Seule une entité peut être téléportée (utiliser execute as depuis la console)")));

    public static void register(Commands dispatcher) {
        dispatcher.register(Commands.literal("tplieu")
                                    .requires(stack -> stack.getSender().hasPermission("minecraft.command.teleport"))
                                    .then(Commands.argument("name", StringArgumentType.greedyString()).executes(TpLieuCommand::teleport))
                                    .build());
    }

    private static int teleport(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (context.getSource().getExecutor() == null) {
            throw NO_ENTITY.create();
        }

        // The territory the command runs in first, then the others
        Location from = context.getSource().getLocation();
        Territory current = Territory.at(from.getBlockX(), from.getBlockZ());
        List<Territory> territories = new ArrayList<>(Territory.ready());
        territories.sort(Comparator.comparing(candidate -> candidate != current));

        Territory territory = null;
        List<PlaceClient.Place> places = List.of();
        try {
            for (Territory candidate : territories) {
                places = PlaceClient.search(candidate, context.getArgument("name", String.class));
                if (!places.isEmpty()) {
                    territory = candidate;
                    break;
                }
            }
        } catch (IOException e) {
            throw SERVER_DOWN.create();
        }

        if (territory == null) {
            throw NOT_FOUND.create();
        }

        PlaceClient.Place place = places.getFirst();
        int x = territory.toBlockX(place.x());
        int z = territory.toBlockZ(place.y());
        Component message = Component.text("Téléporté : ", NamedTextColor.GRAY).append(describe(place));
        if (places.size() > 1) {
            message = message.append(Component.text("\nAutres lieux :", NamedTextColor.GRAY));
            for (PlaceClient.Place other : places.subList(1, places.size())) {
                double[] gps = territory.toGps(territory.toBlockX(other.x()), territory.toBlockZ(other.y()));
                String command = String.format(java.util.Locale.ROOT, "/tpgps %.6f, %.6f", gps[0], gps[1]);
                message = message.append(Component.newline())
                                 .append(Component.text(" - ", NamedTextColor.GRAY))
                                 .append(describe(other).clickEvent(ClickEvent.runCommand(command))
                                                        .hoverEvent(HoverEvent.showText(Component.text("Cliquer pour s'y téléporter"))));
            }
        }
        Component arrival = message;
        CommandSender sender = context.getSource().getSender();
        Teleports.toGround(sender, context.getSource().getExecutor(), from.getWorld(), x, z, 0.5, _ -> sender.sendMessage(arrival));
        return 1;
    }

    private static Component describe(PlaceClient.Place place) {
        String label = place.label();
        return Component.text(place.name(), NamedTextColor.WHITE)
                        .append(Component.text(label.isEmpty() ? "" : " (" + label + ")", NamedTextColor.GRAY));
    }
}
