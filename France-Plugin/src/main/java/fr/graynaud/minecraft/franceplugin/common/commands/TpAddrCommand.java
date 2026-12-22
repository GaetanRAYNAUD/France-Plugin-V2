package fr.graynaud.minecraft.franceplugin.common.commands;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import com.google.gson.Gson;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClientBuilder;
import org.apache.hc.client5.http.impl.io.BasicHttpClientConnectionManager;
import org.bukkit.Location;
import org.bukkit.command.CommandException;

import java.io.InputStreamReader;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

public class TpAddrCommand {

    private static final CommandException INVALID_POSITION = new CommandException(Component.translatable("commands.teleport.invalidPosition").toString());

    private static final String ROOT_URL = "https://data.geopf.fr/geocodage/search?limit=1&autocomplete=0&q=";

    private static final CloseableHttpClient HTTP_CLIENT = HttpClientBuilder.create()
                                                                            .setConnectionManager(new BasicHttpClientConnectionManager())
                                                                            .build();

    private static final Gson GSON = new Gson();

    public static void register(Commands dispatcher) {
        dispatcher.register(Commands.literal("tpaddr")
                                    .requires(stack -> stack.getSender().hasPermission("minecraft.command.teleport"))
                                    .then(Commands.argument("address", StringArgumentType.greedyString()).executes(TpAddrCommand::teleportToPos))
                                    .build());
    }

    private static int teleportToPos(CommandContext<CommandSourceStack> context) {
        try {
            String address = context.getArgument("address", String.class);
            Location sourceLocation = context.getSource().getLocation();

            return HTTP_CLIENT.execute(new HttpGet(ROOT_URL + URLEncoder.encode(address, StandardCharsets.UTF_8)), response -> {
                AddressResponse addressResponse = GSON.fromJson(new InputStreamReader(response.getEntity().getContent(), StandardCharsets.UTF_8), AddressResponse.class);

                if (addressResponse.getFeatures() == null || addressResponse.getFeatures().isEmpty()) {
                    throw INVALID_POSITION;
                }

                // The x and y of the answer are in the projection of each territory: the GPS coordinates tell which one
                double[] coordinates = addressResponse.getFeatures().getFirst().getGeometry().getCoordinates();
                Territory territory = Territory.atGps(coordinates[1], coordinates[0]);
                if (territory == null || !territory.isReady()) {
                    throw INVALID_POSITION;
                }
                int[] block = territory.toBlock(coordinates[1], coordinates[0]);
                int x = block[0];
                int z = block[1];

                Location location = new Location(sourceLocation.getWorld(), x, sourceLocation.getWorld().getHighestBlockYAt(x, z) + 1, z);

                BlockPos blockpos = BlockPos.containing(location.getX(), location.getY(), location.getZ());
                if (!Level.isInSpawnableBounds(blockpos)) {
                    throw INVALID_POSITION;
                } else {
                    context.getSource().getExecutor().teleport(location);
                }

                context.getSource()
                       .getSender()
                       .sendMessage(
                               Component.translatable("commands.teleport.success.location.single", Component.text(context.getSource().getExecutor().getName()),
                                                      Component.text(location.getX()), Component.text(location.getY()), Component.text(location.getZ())));

                return 1;
            });
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
