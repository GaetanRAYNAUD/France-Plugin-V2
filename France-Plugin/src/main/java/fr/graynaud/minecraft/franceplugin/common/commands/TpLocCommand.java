package fr.graynaud.minecraft.franceplugin.common.commands;

import fr.graynaud.minecraft.franceplugin.common.Teleports;
import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.minecraft.commands.arguments.coordinates.Vec3Argument;
import net.minecraft.commands.arguments.coordinates.WorldCoordinate;
import net.minecraft.commands.arguments.coordinates.WorldCoordinates;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.bukkit.Location;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;

import java.lang.reflect.Field;

/**
 * {@code /tploc <x> <altitude> <y>}: teleports to Lambert 93 coordinates, metropolitan France only.
 */
public class TpLocCommand {

    private static final CommandException INVALID_POSITION = new CommandException(Component.translatable("commands.teleport.invalidPosition").toString());

    private static final Field X_FIELD;
    private static final Field Y_FIELD;
    private static final Field Z_FIELD;

    static {
        try {
            X_FIELD = WorldCoordinates.class.getDeclaredField("x");
            X_FIELD.setAccessible(true);
            Y_FIELD = WorldCoordinates.class.getDeclaredField("y");
            Y_FIELD.setAccessible(true);
            Z_FIELD = WorldCoordinates.class.getDeclaredField("z");
            Z_FIELD.setAccessible(true);
        } catch (NoSuchFieldException e) {
            throw new RuntimeException(e);
        }
    }

    public static void register(Commands dispatcher) {
        dispatcher.register(Commands.literal("tploc")
                                    .requires(stack -> stack.getSender().hasPermission("minecraft.command.teleport"))
                                    .then(Commands.argument("location", Vec3Argument.vec3()).executes(TpLocCommand::teleportToPos))
                                    .build());
    }

    private static int teleportToPos(CommandContext<CommandSourceStack> context) {
        try {
            WorldCoordinates coordinates = context.getArgument("location", WorldCoordinates.class);
            Location sourceLocation = context.getSource().getLocation();
            Location location = new Location(sourceLocation.getWorld(),
                                             Territory.FXX.toBlockX((int) ((WorldCoordinate) X_FIELD.get(coordinates)).get(sourceLocation.getX())),
                                             (int) ((WorldCoordinate) Y_FIELD.get(coordinates)).get(sourceLocation.getY()),
                                             Territory.FXX.toBlockZ((int) ((WorldCoordinate) Z_FIELD.get(coordinates)).get(sourceLocation.getZ())));

            BlockPos blockpos = BlockPos.containing(location.getX(), location.getY(), location.getZ());
            if (!Level.isInSpawnableBounds(blockpos)) {
                throw INVALID_POSITION;
            }

            Entity entity = context.getSource().getExecutor();
            CommandSender sender = context.getSource().getSender();
            Teleports.to(sender, entity, location, _ -> sender.sendMessage(
                    Component.translatable("commands.teleport.success.location.single", Component.text(entity.getName()),
                                           Component.text(location.getX()), Component.text(location.getY()), Component.text(location.getZ()))));
            return 1;
        } catch (IllegalAccessException e) {
            throw new RuntimeException(e);
        }
    }
}
