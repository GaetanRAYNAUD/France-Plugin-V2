package fr.graynaud.minecraft.franceplugin.common.commands;

import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import fr.graynaud.minecraft.franceplugin.common.Teleports;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.command.brigadier.MessageComponentSerializer;
import net.kyori.adventure.text.Component;
import org.bukkit.World;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code /tpgps <latitude>, <longitude>}: teleports onto the ground at a WGS84 point, as copied from Google Maps
 * ({@code 48.94299418792617, 2.157406220198982}). A space alone between both numbers works too.
 */
public class TpGpsCommand {

    private static final Pattern COORDINATES = Pattern.compile("\\s*(-?\\d+(?:\\.\\d+)?)\\s*[,;\\s]\\s*(-?\\d+(?:\\.\\d+)?)\\s*");

    private static final SimpleCommandExceptionType INVALID_FORMAT = new SimpleCommandExceptionType(
            MessageComponentSerializer.message().serialize(Component.text("Format attendu : latitude, longitude (ex. 48.942994, 2.157406)")));

    private static final SimpleCommandExceptionType OUTSIDE_FRANCE = new SimpleCommandExceptionType(
            MessageComponentSerializer.message().serialize(Component.text("Ce point est en dehors du monde (France et outre-mer)")));

    private static final DynamicCommandExceptionType NOT_READY = new DynamicCommandExceptionType(
            territory -> MessageComponentSerializer.message().serialize(Component.text(((Territory) territory).label() + " : territoire pas encore généré")));

    private static final SimpleCommandExceptionType NO_ENTITY = new SimpleCommandExceptionType(
            MessageComponentSerializer.message().serialize(Component.text("Seule une entité peut être téléportée (utiliser execute as depuis la console)")));

    public static void register(Commands dispatcher) {
        dispatcher.register(Commands.literal("tpgps")
                                    .requires(stack -> stack.getSender().hasPermission("minecraft.command.teleport"))
                                    .then(Commands.argument("coordinates", StringArgumentType.greedyString()).executes(TpGpsCommand::teleportToPos))
                                    .build());
    }

    private static int teleportToPos(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        if (context.getSource().getExecutor() == null) {
            throw NO_ENTITY.create();
        }

        Matcher matcher = COORDINATES.matcher(context.getArgument("coordinates", String.class));

        if (!matcher.matches()) {
            throw INVALID_FORMAT.create();
        }

        double latitude = Double.parseDouble(matcher.group(1));
        double longitude = Double.parseDouble(matcher.group(2));
        Territory territory = Territory.atGps(latitude, longitude);

        if (territory == null) {
            throw OUTSIDE_FRANCE.create();
        }
        if (!territory.isReady()) {
            throw NOT_READY.create(territory);
        }

        int[] block = territory.toBlock(latitude, longitude);
        int x = block[0];
        int z = block[1];
        World world = context.getSource().getLocation().getWorld();
        Entity entity = context.getSource().getExecutor();
        CommandSender sender = context.getSource().getSender();
        Teleports.toGround(sender, entity, world, x, z, 0.5, location -> sender.sendMessage(
                Component.translatable("commands.teleport.success.location.single", Component.text(entity.getName()),
                                       Component.text(x), Component.text(location.getBlockY()), Component.text(z))));
        return 1;
    }
}
