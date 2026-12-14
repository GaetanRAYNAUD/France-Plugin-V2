package fr.graynaud.minecraft.franceplugin;

import fr.graynaud.minecraft.franceplugin.common.commands.TpAddrCommand;
import fr.graynaud.minecraft.franceplugin.common.commands.TpLocCommand;
import fr.graynaud.minecraft.franceplugin.generation.FranceChunkGenerator;
import io.papermc.paper.datapack.Datapack;
import io.papermc.paper.plugin.lifecycle.event.LifecycleEventManager;
import io.papermc.paper.plugin.lifecycle.event.types.LifecycleEvents;
import joptsimple.OptionParser;
import net.minecraft.server.dedicated.DedicatedServerProperties;
import org.apache.commons.io.FileUtils;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.Listener;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.spigotmc.RestartCommand;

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
        return new FranceChunkGenerator();
    }

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);

        try {
            Path propertiesPath = Path.of("server.properties");
            Properties properties = new Properties();
            try (InputStream in = Files.newInputStream(propertiesPath)) {
                properties.load(in);
            }

            properties.setProperty("generate-structures", "false");

            try (OutputStream out = Files.newOutputStream(propertiesPath)) {
                properties.store(out, "#Minecraft server properties");
            }

            DedicatedServerProperties serverProperties = DedicatedServerProperties.fromFile(propertiesPath, new OptionParser().parse());
            Path datapackPath = getServer().getWorldContainer()
                                           .toPath()
                                           .resolve(serverProperties.levelName)
                                           .resolve("datapacks")
                                           .resolve(FrancePlugin.class.getSimpleName());
            FileUtils.forceMkdir(datapackPath.toFile());

            Path metaPath = datapackPath.resolve("pack.mcmeta");
            Path dimensionPath = datapackPath.resolve("data").resolve("minecraft").resolve("dimension_type").resolve("overworld.json");

            // Keep the installed datapack in sync with the plugin: a world created by an older version
            // would otherwise keep an incompatible pack format and dimension type.
            boolean datapackChanged = syncResource("datapack/pack.mcmeta", metaPath);
            datapackChanged |= syncResource("datapack/overworld.json", dimensionPath);

            Path bukkitYml = getServer().getWorldContainer().toPath().resolve("bukkit.yml");

            if (Files.exists(bukkitYml)) {
                YamlConfiguration bukkitConfig = YamlConfiguration.loadConfiguration(bukkitYml.toFile());
                Object worlds = bukkitConfig.get("worlds");

                if (worlds == null) {
                    ConfigurationSection worldsSection = bukkitConfig.createSection("worlds");
                    ConfigurationSection worldSection = worldsSection.createSection(serverProperties.levelName);
                    worldSection.set("generator", FrancePlugin.class.getSimpleName());
                    bukkitConfig.save(bukkitYml.toFile());
                    RestartCommand.restart();
                }
            }

            Optional<Datapack> datapack = getServer().getDatapackManager().getPacks().stream().filter(d -> "file/FrancePlugin".equals(d.getName())).findFirst();

            if (datapackChanged || datapack.isEmpty() || !datapack.get().isEnabled()) {
                getLogger().info("FrancePlugin datapack installed or updated, restarting to load it");
                RestartCommand.restart();
            }
        } catch (IOException e) {
            getLogger().warning("Could not create datapack: " + e.getMessage());
        }

        LifecycleEventManager<Plugin> manager = getLifecycleManager();
        manager.registerEventHandler(LifecycleEvents.COMMANDS, event -> {
            TpLocCommand.register(event.registrar());
            TpAddrCommand.register(event.registrar());
        });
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
