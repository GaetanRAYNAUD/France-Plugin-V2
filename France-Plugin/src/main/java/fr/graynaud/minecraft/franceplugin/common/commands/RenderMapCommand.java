package fr.graynaud.minecraft.franceplugin.common.commands;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import fr.graynaud.minecraft.franceplugin.common.Lambert93Utils;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.Plugin;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /rendermap} — generates the chunks of a square area and writes a top-down PNG of it (1 pixel = 1 block, map
 * colour of the top block, shaded like a vanilla map), in {@code plugins/FrancePlugin/rendermap/}. Lets the generation
 * be checked without a game client, e.g. over RCON with {@code tools/rcon.py}.
 * <ul>
 *     <li>{@code /rendermap <radius>} — around the command source</li>
 *     <li>{@code /rendermap block <x> <z> <radius>} — Minecraft block coordinates</li>
 *     <li>{@code /rendermap lambert <x> <y> <radius>} — Lambert 93</li>
 *     <li>{@code /rendermap gps <latitude> <longitude> <radius>} — WGS84 decimal degrees</li>
 * </ul>
 */
public class RenderMapCommand {

    public static final int MAX_RADIUS = 512;

    private static final DateTimeFormatter FILE_DATE = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");

    private static final int MAX_WATER_DEPTH = 16;

    public static void register(Commands dispatcher, Plugin plugin) {
        dispatcher.register(Commands.literal("rendermap")
                                    .requires(stack -> stack.getSender().hasPermission("minecraft.command.teleport"))
                                    .then(radius().executes(context -> {
                                        Location location = context.getSource().getLocation();
                                        return render(context, plugin, location.getBlockX(), location.getBlockZ());
                                    }))
                                    .then(Commands.literal("block")
                                                  .then(Commands.argument("x", IntegerArgumentType.integer())
                                                                .then(Commands.argument("z", IntegerArgumentType.integer())
                                                                              .then(radius().executes(context -> render(
                                                                                      context, plugin,
                                                                                      IntegerArgumentType.getInteger(context, "x"),
                                                                                      IntegerArgumentType.getInteger(context, "z")))))))
                                    .then(Commands.literal("lambert")
                                                  .then(Commands.argument("x", IntegerArgumentType.integer())
                                                                .then(Commands.argument("y", IntegerArgumentType.integer())
                                                                              .then(radius().executes(context -> render(
                                                                                      context, plugin,
                                                                                      Lambert93Utils.lambertToBlockX(IntegerArgumentType.getInteger(context, "x")),
                                                                                      Lambert93Utils.lambertToBlockZ(IntegerArgumentType.getInteger(context, "y"))))))))
                                    .then(Commands.literal("gps")
                                                  .then(Commands.argument("latitude", DoubleArgumentType.doubleArg(-90, 90))
                                                                .then(Commands.argument("longitude", DoubleArgumentType.doubleArg(-180, 180))
                                                                              .then(radius().executes(context -> {
                                                                                  double[] lambert = Lambert93Utils.wgs84ToLambert(
                                                                                          DoubleArgumentType.getDouble(context, "latitude"),
                                                                                          DoubleArgumentType.getDouble(context, "longitude"));
                                                                                  return render(context, plugin,
                                                                                                Lambert93Utils.lambertToBlockX((int) Math.floor(lambert[0])),
                                                                                                Lambert93Utils.lambertToBlockZ((int) Math.floor(lambert[1])));
                                                                              })))))
                                    .build());
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> radius() {
        return Commands.argument("radius", IntegerArgumentType.integer(1, MAX_RADIUS));
    }

    private static int render(CommandContext<CommandSourceStack> context, Plugin plugin, int centerX, int centerZ) {
        CommandSender sender = context.getSource().getSender();
        World world = context.getSource().getLocation().getWorld();
        int radius = IntegerArgumentType.getInteger(context, "radius");
        int size = 2 * radius + 1;
        int minX = centerX - radius;
        int minZ = centerZ - radius;

        Path output = plugin.getDataPath()
                            .resolve("rendermap")
                            .resolve(LocalDateTime.now().format(FILE_DATE) + "_" + centerX + "_" + centerZ + "_r" + radius + ".png")
                            .toAbsolutePath();

        int[] colors = new int[size * size];
        int[] heights = new int[size * size];
        int[] waterDepths = new int[size * size];

        List<CompletableFuture<?>> chunks = new ArrayList<>();
        for (int chunkX = minX >> 4; chunkX <= (minX + size - 1) >> 4; chunkX++) {
            for (int chunkZ = minZ >> 4; chunkZ <= (minZ + size - 1) >> 4; chunkZ++) {
                int cx = chunkX;
                int cz = chunkZ;
                // Completes on the main thread once the chunk is generated: sample it right away, nothing is kept loaded.
                chunks.add(world.getChunkAtAsync(cx, cz, true)
                                .thenAccept(chunk -> sampleChunk(world, cx, cz, minX, minZ, size, colors, heights, waterDepths)));
            }
        }

        sender.sendMessage(Component.text("Rendu de " + size + "×" + size + " blocs autour de x=" + centerX + ", z=" + centerZ
                                          + " (" + chunks.size() + " chunks) vers " + output, NamedTextColor.GRAY));

        CompletableFuture.allOf(chunks.toArray(CompletableFuture[]::new)).whenComplete((ignored, error) -> {
            if (error != null) {
                report(plugin, sender, "Échec du rendu " + output.getFileName() + " : " + error.getMessage(), NamedTextColor.RED);
                return;
            }

            Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
                try {
                    Files.createDirectories(output.getParent());
                    ImageIO.write(shade(size, colors, heights, waterDepths), "png", output.toFile());
                    report(plugin, sender, "Rendu terminé : " + output, NamedTextColor.GREEN);
                } catch (IOException e) {
                    report(plugin, sender, "Échec de l'écriture de " + output + " : " + e.getMessage(), NamedTextColor.RED);
                }
            });
        });

        return 1;
    }

    private static void sampleChunk(World world, int chunkX, int chunkZ, int minX, int minZ, int size, int[] colors, int[] heights,
                                    int[] waterDepths) {
        for (int x = Math.max(chunkX << 4, minX); x < Math.min((chunkX << 4) + 16, minX + size); x++) {
            for (int z = Math.max(chunkZ << 4, minZ); z < Math.min((chunkZ << 4) + 16, minZ + size); z++) {
                int index = (z - minZ) * size + (x - minX);
                Block block = world.getHighestBlockAt(x, z, HeightMap.WORLD_SURFACE);

                heights[index] = block.getY();
                colors[index] = block.getType().isAir() ? 0 : block.getBlockData().getMapColor().asRGB();

                if (block.getType() == Material.WATER) {
                    int depth = 0;
                    while (depth < MAX_WATER_DEPTH && block.getRelative(0, -depth - 1, 0).getType() == Material.WATER) {
                        depth++;
                    }
                    waterDepths[index] = depth + 1;
                }
            }
        }
    }

    /**
     * Vanilla map shading: land is brighter where it rises towards the south, darker where it falls; water is darker
     * where it is deeper.
     */
    private static BufferedImage shade(int size, int[] colors, int[] heights, int[] waterDepths) {
        BufferedImage image = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);

        for (int z = 0; z < size; z++) {
            for (int x = 0; x < size; x++) {
                int index = z * size + x;
                int brightness;

                if (waterDepths[index] > 0) {
                    brightness = waterDepths[index] <= 2 ? 255 : waterDepths[index] <= 6 ? 220 : 180;
                } else if (z == 0) {
                    brightness = 220;
                } else {
                    int north = heights[index - size];
                    brightness = heights[index] > north ? 255 : heights[index] < north ? 180 : 220;
                }

                int color = colors[index];
                int red = ((color >> 16) & 0xFF) * brightness / 255;
                int green = ((color >> 8) & 0xFF) * brightness / 255;
                int blue = (color & 0xFF) * brightness / 255;
                image.setRGB(x, z, (red << 16) | (green << 8) | blue);
            }
        }

        return image;
    }

    private static void report(Plugin plugin, CommandSender sender, String message, NamedTextColor color) {
        plugin.getLogger().info(message);
        if (plugin.isEnabled()) { // the server may be stopping while a render is still running
            Bukkit.getScheduler().runTask(plugin, () -> sender.sendMessage(Component.text(message, color)));
        }
    }
}
