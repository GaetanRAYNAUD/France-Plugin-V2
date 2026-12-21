import java.security.SecureRandom
import java.util.HexFormat
import java.util.Properties

plugins {
    id("java")
    id("io.papermc.paperweight.userdev") version "2.0.0-beta.24"
    id("xyz.jpenilla.run-paper") version "3.1.0"
}

group = "fr.graynaud.minecraft"
version = "1.0"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://api.modrinth.com/maven") {
        content { includeGroup("maven.modrinth") }
    }
}

dependencies {
    paperweight.paperDevBundle("26.4.1.build.+")

    // Distant Horizons Support (roadmap 10.11), the version of the dev server below: optional at run time
    compileOnly("maven.modrinth:distant-horizons-support:R1UjEyjz")

    implementation("org.apache.httpcomponents.client5:httpclient5:5.6.6")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

java {
    toolchain.languageVersion = JavaLanguageVersion.of(25)
}

tasks {
    compileJava {
        options.release = 25
        options.encoding = Charsets.UTF_8.name()
        options.compilerArgs.add("-Xlint:deprecation")
    }

    test {
        useJUnitPlatform()
    }

    runServer {
        minecraftVersion("26.4.1")

        // Third-party plugins for the dev server, downloaded from Modrinth into run/plugins:
        // Chunky pregenerates the world, EssentialsX brings /speed, /fly, /back..., BlueMap draws the web map
        // (roadmap 9.5, http://localhost:8123), Distant Horizons Support the far view
        downloadPlugins {
            modrinth("chunky", "IGu4woND") // 1.5.120 for Paper: the version number alone also matches the Sponge build
            modrinth("essentialsx", "2.22.0")
            modrinth("bluemap", "wTJt3v7t") // 5.31-paper
            // Distant Horizons Support 0.14.0, by the Distant Horizons team: computes the LODs and sends them to clients that
            // run the Distant Horizons mod (roadmap 9.6). Published for Paper up to 26.2 only.
            modrinth("distant-horizons-support", "R1UjEyjz")
        }

        // Dev server only: RCON lets tools/rcon.py (and Claude) send commands without a game client, creative mode to fly around.
        val properties = runDirectory.file("server.properties").map { it.asFile }
        val blueMap = runDirectory.dir("plugins/BlueMap").map { it.asFile }
        val distantHorizons = runDirectory.file("plugins/DHSupport/config.yml").map { it.asFile }
        doFirst {
            configureDevServer(properties.get())
            configureBlueMap(blueMap.get())
            configureDistantHorizons(distantHorizons.get())
        }
    }
}

/**
 * Dev server's server.properties: RCON on, with a random password generated once and kept in that git-ignored file,
 * and every player in creative mode (force-gamemode also switches players who joined before). Minecraft adds every
 * other key with its default value on first start.
 */
fun configureDevServer(file: File) {
    val properties = Properties()
    if (file.exists()) {
        file.inputStream().use<java.io.InputStream, Unit> { properties.load(it) }
    }

    properties["enable-rcon"] = "true"
    properties["broadcast-rcon-to-ops"] = "false"
    properties["gamemode"] = "creative"
    properties["force-gamemode"] = "true"
    properties.putIfAbsent("rcon.port", "25575")
    if (properties.getProperty("rcon.password").isNullOrBlank()) {
        val bytes = ByteArray(18).also { SecureRandom().nextBytes(it) }
        properties["rcon.password"] = HexFormat.of().formatHex(bytes)
    }

    file.parentFile.mkdirs()
    file.outputStream().use<java.io.OutputStream, Unit> { properties.store(it, "Minecraft server properties") }
}

/**
 * BlueMap on the dev server (roadmap 9.5): it may download the Minecraft client for the block textures (the user accepted
 * Mojang's EULA for this on 18/12/2026), and its web server only listens on this machine. BlueMap writes its config files
 * at its first start: until then there is nothing to change, and the next start (or `bluemap reload`) applies the change.
 * The map starts at the spawn, the Puy de Dôme.
 */
fun configureBlueMap(folder: File) {
    val core = File(folder, "core.conf")
    if (core.exists()) {
        // 8 render threads: with every block lit (see below), a 32-block tile of this 4,064-block-high world is slow to render
        core.writeText(core.readText()
                           .replace(Regex("accept-download:\\s*false"), "accept-download: true")
                           .replace(Regex("(?m)^render-thread-count:.*$"), "render-thread-count: 8"))
    }
    val webserver = File(folder, "webserver.conf")
    if (webserver.exists()) {
        val text = webserver.readText()
        webserver.writeText(if (Regex("(?m)^\\s*#?\\s*ip:").containsMatchIn(text))
                                text.replace(Regex("(?m)^(\\s*)#?\\s*ip:.*$"), "$1ip: \"127.0.0.1\"")
                            else
                                text + "\nip: \"127.0.0.1\"\n")
        // Port 8123: the 8100 of BlueMap's default is taken by another of the user's applications
        webserver.writeText(webserver.readText().replace(Regex("(?m)^port:.*$"), "port: 8123"))
    }
    // Overworld only: the plugin generates no nether nor end. The sea is at Y = -1936 (world from -2000): BlueMap's cave
    // removal below Y = 55 would drop all of France under about 2,000 m. Caves are removed everywhere instead, but only
    // from 5 blocks under the ground (the ocean floor heightmap), whatever the altitude.
    File(folder, "maps/world_the_nether.conf").delete()
    File(folder, "maps/world_the_end.conf").delete()
    val map = File(folder, "maps/world.conf")
    if (map.exists()) {
        map.writeText(map.readText()
                          .replace(Regex("(?m)^remove-caves-below-y:.*$"), "remove-caves-below-y: 10000")
                          .replace(Regex("(?m)^cave-detection-ocean-floor:.*$"), "cave-detection-ocean-floor: -5")
                          .replace(Regex("(?m)^start-pos:.*$"), "start-pos: { x: -2767, z: 80805 }")
                          .replace(Regex("(?m)^name:.*$"), "name: \"France\"")
                          // The chunks of the plugin's generator are saved without the light data BlueMap waits for: without
                          // this, it skipped them or drew them dark
                          .replace(Regex("(?m)^ignore-missing-light-data:.*$"), "ignore-missing-light-data: true"))
    }
}

/**
 * Distant Horizons Support on the dev server (roadmap 9.6): LODs only where chunks already exist (decided on 18/12/2026).
 * Generating the missing chunks for a 1,024-chunk view would take about 33 hours and 17 GB around each player in a new
 * area, at the 35 chunks per second of this generator then. The plugin draws the missing chunks from the tiles instead
 * ({@code DistantHorizonsLods}, roadmap 10.11). The plugin writes its config at its first start, like BlueMap.
 */
fun configureDistantHorizons(config: File) {
    if (config.exists()) {
        config.writeText(config.readText().replace(Regex("(?m)^#?generate_new_chunks:.*$"), "generate_new_chunks: false"))
    }
}
