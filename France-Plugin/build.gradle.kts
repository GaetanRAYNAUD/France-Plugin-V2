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

    runServer {
        minecraftVersion("26.3")

        // Third-party plugins for the dev server, downloaded from Modrinth into run/plugins:
        // Chunky pregenerates the world, EssentialsX brings /speed, /fly, /back...
        downloadPlugins {
            modrinth("chunky", "IGu4woND") // 1.5.120 for Paper: the version number alone also matches the Sponge build
            modrinth("essentialsx", "2.22.0")
        }

        // Dev server only: RCON lets tools/rcon.py (and Claude) send commands without a game client.
        val properties = runDirectory.file("server.properties").map { it.asFile }
        doFirst { enableDevRcon(properties.get()) }
    }
}

/**
 * Turns RCON on in the dev server's server.properties, with a random password generated once and kept in that
 * git-ignored file. Minecraft adds every other key with its default value on first start.
 */
fun enableDevRcon(file: File) {
    val properties = Properties()
    if (file.exists()) {
        file.inputStream().use<java.io.InputStream, Unit> { properties.load(it) }
    }

    properties["enable-rcon"] = "true"
    properties["broadcast-rcon-to-ops"] = "false"
    properties.putIfAbsent("rcon.port", "25575")
    if (properties.getProperty("rcon.password").isNullOrBlank()) {
        val bytes = ByteArray(18).also { SecureRandom().nextBytes(it) }
        properties["rcon.password"] = HexFormat.of().formatHex(bytes)
    }

    file.parentFile.mkdirs()
    file.outputStream().use<java.io.OutputStream, Unit> { properties.store(it, "Minecraft server properties") }
}
