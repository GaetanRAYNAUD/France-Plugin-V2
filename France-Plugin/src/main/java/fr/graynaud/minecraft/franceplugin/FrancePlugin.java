package fr.graynaud.minecraft.franceplugin;

import fr.graynaud.minecraft.franceplugin.common.Territory;
import fr.graynaud.minecraft.franceplugin.common.commands.OuCommand;
import fr.graynaud.minecraft.franceplugin.common.commands.PosInfoCommand;
import fr.graynaud.minecraft.franceplugin.common.commands.RenderMapCommand;
import fr.graynaud.minecraft.franceplugin.common.commands.TpAddrCommand;
import fr.graynaud.minecraft.franceplugin.common.commands.TpGpsCommand;
import fr.graynaud.minecraft.franceplugin.common.commands.TpLieuCommand;
import fr.graynaud.minecraft.franceplugin.common.commands.TpLocCommand;
import fr.graynaud.minecraft.franceplugin.common.places.PlaceNotifier;
import fr.graynaud.minecraft.franceplugin.common.EnderEyeListener;
import fr.graynaud.minecraft.franceplugin.common.WaterAnimals;
import fr.graynaud.minecraft.franceplugin.generation.BiomeVariants;
import fr.graynaud.minecraft.franceplugin.generation.ClimateNoise;
import fr.graynaud.minecraft.franceplugin.generation.DistantHorizonsLods;
import fr.graynaud.minecraft.franceplugin.generation.OceanMonuments;
import fr.graynaud.minecraft.franceplugin.generation.TraderOffers;
import fr.graynaud.minecraft.franceplugin.generation.UndergroundStructures;
import fr.graynaud.minecraft.franceplugin.generation.FranceChunkGenerator;
import fr.graynaud.minecraft.franceplugin.generation.terrain.TileWait;
import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import joptsimple.OptionParser;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import org.apache.commons.io.FileUtils;
import org.bukkit.Bukkit;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Optional;
import java.util.Properties;

public class FrancePlugin extends JavaPlugin implements Listener {

    @Override
    public @Nullable ChunkGenerator getDefaultWorldGenerator(@NotNull String worldName, @Nullable String id) {
        return new FranceChunkGenerator(getConfig().getBoolean("wildlife", true), getConfig().getBoolean("underground-structures", true),
                                        getConfig().getBoolean("archaeology", true), getConfig().getBoolean("ocean-monuments", true));
    }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        Bukkit.getPluginManager().registerEvents(this, this);
        Bukkit.getPluginManager().registerEvents(new EnderEyeListener(this), this);
        if (getConfig().getBoolean("ocean-monuments", true)) {
            // Roadmap 11.9: the guardians of the monuments, every 10 seconds
            Bukkit.getScheduler().runTaskTimer(this, () -> Bukkit.getWorlds().stream()
                                                                .filter(world -> world.getGenerator() instanceof FranceChunkGenerator)
                                                                .forEach(world -> OceanMonuments.spawnGuardians(this, world)), 200, 200);
        }

        try {
            Path propertiesPath = Path.of("server.properties");
            Properties properties = new Properties();
            try (InputStream in = Files.newInputStream(propertiesPath)) {
                properties.load(in);
            }

            // Read by the server before the plugin is enabled, and stored in the world when it is created
            String structures = String.valueOf(getConfig().getBoolean("underground-structures", true));
            boolean structuresChanged = !structures.equals(properties.getProperty("generate-structures"));
            properties.setProperty("generate-structures", structures);

            try (OutputStream out = Files.newOutputStream(propertiesPath)) {
                properties.store(out, "#Minecraft server properties");
            }

            DedicatedServerProperties serverProperties = DedicatedServerProperties.fromFile(propertiesPath, new OptionParser().parse());
            Path worldPath = getServer().getWorldContainer().toPath().resolve(serverProperties.levelName);
            Path resetMarker = getDataPath().resolve("reset-world");

            // The plugin is enabled (load: STARTUP) before the world is loaded, but after datapacks: chunks generated during
            // the setup run have the vanilla height. Now that the datapack is loaded, drop them so they are generated again.
            if (Files.exists(resetMarker)) {
                getLogger().info("Deleting the chunks generated before the FrancePlugin datapack was loaded");
                FileUtils.deleteDirectory(worldPath.resolve("dimensions").toFile());
                Files.delete(resetMarker);
            }

            boolean newWorld = !Files.exists(worldPath.resolve("level.dat"));
            Path datapackPath = worldPath.resolve("datapacks")
                                           .resolve(FrancePlugin.class.getSimpleName());
            FileUtils.forceMkdir(datapackPath.toFile());

            Path metaPath = datapackPath.resolve("pack.mcmeta");
            Path dimensionPath = datapackPath.resolve("data").resolve("minecraft").resolve("dimension_type").resolve("overworld.json");

            // Keep the installed datapack in sync with the plugin: a world created by an older version
            // would otherwise keep an incompatible pack format and dimension type.
            boolean datapackChanged = syncResource("datapack/pack.mcmeta", metaPath);
            datapackChanged |= syncResource("datapack/overworld.json", dimensionPath);
            datapackChanged |= BiomeVariants.write(datapackPath, getConfig().getBoolean("wildlife", true));
            datapackChanged |= TraderOffers.write(datapackPath, getConfig().getBoolean("trader-offers", true));
            datapackChanged |= ClimateNoise.write(datapackPath);
            datapackChanged |= UndergroundStructures.write(datapackPath, getConfig().getBoolean("underground-structures", true),
                                                           getConfig().getBoolean("sea-structures", true));
            datapackChanged |= structuresChanged;

            boolean generatorDeclared = declareGenerator(serverProperties.levelName);

            Optional<Datapack> datapack = getServer().getDatapackManager().getPacks().stream().filter(d -> "file/FrancePlugin".equals(d.getName())).findFirst();

            if (generatorDeclared || datapackChanged || datapack.isEmpty() || !datapack.get().isEnabled()) {
                // Paper only restarts through a start script, which run-paper does not have: stop and let the user start again.
                getLogger().warning("FrancePlugin setup changed (world generator: " + generatorDeclared + ", datapack: " + datapackChanged + "). "
                                    + "Stopping: start the server again to load it.");

                if (newWorld) {
                    Files.createDirectories(resetMarker.getParent());
                    Files.createFile(resetMarker);
                } else {
                    getLogger().warning("World '" + serverProperties.levelName + "' already existed: delete it if it was generated "
                                        + "without FrancePlugin, its chunks will not be generated again.");
                }

                Bukkit.shutdown();
            }
        } catch (IOException e) {
            getLogger().warning("Could not create datapack: " + e.getMessage());
        }

        LifecycleEventManager<Plugin> manager = getLifecycleManager();
        manager.registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            TpLocCommand.register(event.registrar());
            TpAddrCommand.register(event.registrar());
            TpGpsCommand.register(event.registrar());
            PosInfoCommand.register(event.registrar());
            RenderMapCommand.register(event.registrar(), this);

            if (getConfig().getBoolean("place-names", true)) {
                OuCommand.register(event.registrar());
            }
            if (getConfig().getBoolean("tplieu", true)) {
                TpLieuCommand.register(event.registrar());
            }
        });

        boolean names = getConfig().getBoolean("place-names", true);
        boolean parks = getConfig().getBoolean("park-messages", true);
        if (names || parks) {
            new PlaceNotifier(this, names, parks).start();
        }
    }

    /**
     * Before the server stops its chunk system: the threads that wait for a tile would hold it for minutes.
     */
    @Override
    public void onDisable() {
        TileWait.stop();
    }

    /**
     * Once the worlds are loaded: lets the water animals spawn (roadmap 11.11), draws the distant view from the tiles
     * (roadmap 10.11) and sets the world spawn from the configuration (roadmap 9.3).
     */
    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        if (getConfig().getBoolean("water-animals", true)) {
            Bukkit.getWorlds().stream().filter(world -> world.getGenerator() instanceof FranceChunkGenerator).forEach(WaterAnimals::allowEverywhere);
        }
        // The class needs the ones of Distant Horizons Support: only touched when that plugin runs
        if (getConfig().getBoolean("distant-horizons-lods", true) && Bukkit.getPluginManager().isPluginEnabled("DHSupport")) {
            try {
                Bukkit.getWorlds().stream().filter(world -> world.getGenerator() instanceof FranceChunkGenerator).forEach(DistantHorizonsLods::install);
            } catch (LinkageError e) {
                getLogger().warning("This version of Distant Horizons Support is not supported, no distant view from the tiles: " + e);
            }
        }

        if (!getConfig().getBoolean("spawn.enabled", true)) {
            return;
        }

        World world = Bukkit.getWorlds().getFirst();
        if (!(world.getGenerator() instanceof FranceChunkGenerator)) {
            return;
        }

        double latitude = getConfig().getDouble("spawn.latitude");
        double longitude = getConfig().getDouble("spawn.longitude");
        Territory territory = Territory.atGps(latitude, longitude);
        if (territory == null || !territory.isReady()) {
            getLogger().warning("World spawn " + latitude + ", " + longitude + " is outside the generated territories: left as it is");
            return;
        }
        int[] block = territory.toBlock(latitude, longitude);
        int x = block[0];
        int z = block[1];
        // Not waited for: the chunk may have to be generated, and its tiles to be waited for
        world.getChunkAtAsync(x >> 4, z >> 4, true).thenAccept(_ -> setSpawn(world, x, world.getHighestBlockYAt(x, z) + 1, z)).exceptionally(e -> {
            getLogger().warning("World spawn left as it is: " + e);
            return null;
        });
    }

    private void setSpawn(World world, int x, int y, int z) {
        if (world.getSpawnLocation().getBlockX() != x || world.getSpawnLocation().getBlockZ() != z || world.getSpawnLocation().getBlockY() != y) {
            world.setSpawnLocation(x, y, z);
            getLogger().info("World spawn set to " + x + " " + y + " " + z);
        }
    }

    /**
     * Declares this plugin as the generator of the main world: in {@code bukkit.yml} ({@code worlds.<name>.generator})
     * when it exists (Paper <= 26.3), or in {@code config/paper-global.yml} ({@code world-generators.<name>.generator},
     * Paper 26.4+).
     *
     * @return true if the configuration was written
     */
    private boolean declareGenerator(String levelName) throws IOException {
        Path bukkitYml = getServer().getWorldContainer().toPath().resolve("bukkit.yml");
        if (Files.exists(bukkitYml)) {
            return setGeneratorKey(bukkitYml, "worlds." + levelName + ".generator");
        }

        Path paperGlobal = Path.of("config", "paper-global.yml");
        if (!Files.exists(paperGlobal)) {
            getLogger().warning(paperGlobal + " not found: declare 'world-generators: {" + levelName + ": {generator: "
                                + FrancePlugin.class.getSimpleName() + "}}' in the Paper global configuration");
            return false;
        }

        return setGeneratorKey(paperGlobal, "world-generators." + levelName + ".generator");
    }

    private boolean setGeneratorKey(Path configPath, String key) throws IOException {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(configPath.toFile());
        if (FrancePlugin.class.getSimpleName().equals(config.getString(key))) {
            return false;
        }

        config.set(key, FrancePlugin.class.getSimpleName());
        config.save(configPath.toFile());
        return true;
    }

    /**
     * Writes the bundled resource to the target file when it is missing or its content differs.
     *
     * @return true if the file was written
     */
    private boolean syncResource(String resource, Path target) throws IOException {
        byte[] expected;
        try (InputStream in = getResource(resource)) {
            if (in == null) {
                throw new IOException("Missing plugin resource " + resource);
            }

            expected = in.readAllBytes();
        }

        if (Files.exists(target) && Arrays.equals(expected, Files.readAllBytes(target))) {
            return false;
        }

        Files.createDirectories(target.getParent());
        Files.write(target, expected);
        return true;
    }
}
