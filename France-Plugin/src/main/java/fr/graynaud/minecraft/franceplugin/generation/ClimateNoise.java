package fr.graynaud.minecraft.franceplugin.generation;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

/**
 * Roadmap 10.10: Paper samples the vanilla climate noises (temperature, vegetation, continents, erosion, depth,
 * ridges) for every biome it asks a plugin's biome provider, even when the provider ignores them, as
 * {@link FranceBiomeProvider} does: a seventh of the generation time. The datapack's overworld noise settings are the
 * vanilla ones of the running server with these six router entries set to 0. Nothing else reads them: the terrain is
 * the plugin's, and the vanilla density used for the heights of the structures ({@code final_density}) refers to the
 * named noises, not to the router entries.
 * <p>
 * Since 26.4 Paper also computes the whole vanilla terrain noise of each chunk before it calls the plugin, which draws
 * nothing from it. The noise settings are cut to one section ({@value #NOISE_HEIGHT} blocks): the plugin's terrain is not
 * bound by them, and the kept structures have an absolute height or look for the ground themselves.
 */
public final class ClimateNoise {

    private static final String RESOURCE = "data/minecraft/worldgen/noise_settings/overworld.json";

    private static final List<String> CLIMATE = List.of("temperature", "vegetation", "continents", "erosion", "depth", "ridges");

    /**
     * Height of the vanilla noise volume: the lowest the game accepts.
     */
    private static final int NOISE_HEIGHT = 16;

    private ClimateNoise() {
    }

    /**
     * @return whether the file changed: the datapack is read only at startup
     */
    public static boolean write(Path datapack) throws IOException {
        JsonObject settings;
        try (InputStream in = MinecraftServer.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IOException("Vanilla noise settings not found in the server jar: " + RESOURCE);
            }
            settings = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        JsonObject router = settings.getAsJsonObject("noise_router");
        for (String entry : CLIMATE) {
            router.add(entry, new JsonPrimitive(0.0));
        }

        settings.getAsJsonObject("noise").addProperty("height", NOISE_HEIGHT);

        Path file = datapack.resolve(RESOURCE);
        byte[] content = new GsonBuilder().setPrettyPrinting().create().toJson(settings).getBytes(StandardCharsets.UTF_8);
        if (Files.exists(file) && Arrays.equals(content, Files.readAllBytes(file))) {
            return false;
        }
        Files.createDirectories(file.getParent());
        Files.write(file, content);
        return true;
    }
}
