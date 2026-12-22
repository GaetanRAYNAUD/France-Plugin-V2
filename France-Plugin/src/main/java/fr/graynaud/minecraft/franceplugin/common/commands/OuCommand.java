package fr.graynaud.minecraft.franceplugin.common.commands;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import fr.graynaud.minecraft.franceplugin.common.places.PlaceClient;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.MessageComponentSerializer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;

import java.io.IOException;

/**
 * {@code /ou} (roadmap 9.1): the named place, the lake and the park where the command runs.
 */
public class OuCommand {

    private static final SimpleCommandExceptionType SERVER_DOWN = new SimpleCommandExceptionType(
            MessageComponentSerializer.message().serialize(Component.text("Serveur de tuiles injoignable")));

    public static void register(Commands dispatcher) {
        dispatcher.register(Commands.literal("ou").executes(OuCommand::where).build());
    }

    private static int where(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        Location location = context.getSource().getLocation();
        Territory territory = Territory.at(location.getBlockX(), location.getBlockZ());
        if (territory == null || !territory.isReady()) {
            context.getSource().getSender().sendMessage(Component.text("Océan, hors des territoires de France", NamedTextColor.GRAY));
            return 1;
        }

        PlaceClient.Here here;
        try {
            here = PlaceClient.at(territory, territory.toProjectedX(location.getBlockX()), territory.toProjectedY(location.getBlockZ()));
        } catch (IOException e) {
            throw SERVER_DOWN.create();
        }

        Component message = Component.text("Lieu : ", NamedTextColor.GRAY).append(describe(here == null ? null : here.place()))
                                     .append(Component.text("\nLac : ", NamedTextColor.GRAY)).append(describe(here == null ? null : here.lake()))
                                     .append(Component.text("\nParc : ", NamedTextColor.GRAY)).append(describe(here == null ? null : here.park()));
        context.getSource().getSender().sendMessage(message);
        return 1;
    }

    private static Component describe(PlaceClient.Place place) {
        if (place == null) {
            return Component.text("aucun", NamedTextColor.DARK_GRAY);
        }
        String label = place.label();
        return Component.text(place.name(), NamedTextColor.WHITE).append(Component.text(label.isEmpty() ? "" : " (" + label + ")", NamedTextColor.GRAY));
    }
}
