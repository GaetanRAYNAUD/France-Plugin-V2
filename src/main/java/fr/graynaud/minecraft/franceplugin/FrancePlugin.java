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
import java.nio.file.Files;
import java.nio.file.Path;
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
            properties.load(Files.newInputStream(propertiesPath));
            properties.setProperty("generate-structures", "false");

            properties.store(Files.newOutputStream(propertiesPath), "#Minecraft server properties");

            DedicatedServerProperties serverProperties = DedicatedServerProperties.fromFile(propertiesPath, new OptionParser().parse());
            Path datapackPath = getServer().getWorldContainer()
                                           .toPath()
                                           .resolve(serverProperties.levelName)
                                           .resolve("datapacks")
                                           .resolve(FrancePlugin.class.getSimpleName());
            FileUtils.forceMkdir(datapackPath.toFile());

            Path metaPath = datapackPath.resolve("pack.mcmeta");

            if (!Files.exists(metaPath)) {
                Files.copy(getResource("datapack/pack.mcmeta"), metaPath);
            }

            Path dimentionPath = datapackPath.resolve("data").resolve("minecraft").resolve("dimension_type").resolve("overworld.json");

            if (!Files.exists(dimentionPath)) {
                FileUtils.forceMkdirParent(dimentionPath.toFile());
                Files.copy(getResource("datapack/overworld.json"), dimentionPath);
            }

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

            if (datapack.isEmpty() || !datapack.get().isEnabled()) {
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
}
