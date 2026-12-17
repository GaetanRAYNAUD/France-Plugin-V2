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
}

dependencies {
    paperweight.paperDevBundle("26.3.build.+")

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
        minecraftVersion("26.3")

        // Third-party plugins for the dev server, downloaded from Modrinth into run/plugins:
        // Chunky pregenerates the world, EssentialsX brings /speed, /fly, /back...
        downloadPlugins {
            modrinth("chunky", "IGu4woND") // 1.5.120 for Paper: the version number alone also matches the Sponge build
            modrinth("essentialsx", "2.22.0")
        }

        // Dev server only: RCON lets tools/rcon.py (and Claude) send commands without a game client, creative mode to fly around.
        val properties = runDirectory.file("server.properties").map { it.asFile }
        doFirst { configureDevServer(properties.get()) }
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
