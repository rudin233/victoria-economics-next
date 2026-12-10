# Victoria Economics

Victoria Economics is a Minecraft 1.21.1 mod built with NeoForge and Java 21.
Import the repository root as a Gradle project in IntelliJ IDEA.

## Projects

| Project | Responsibility | Project dependencies |
| --- | --- | --- |
| `ve-core` | Pure Java domain model, application services, and ports | None |
| `ve-persistence` | Persistence adapters | `ve-core` |
| `ve-neoforge` | Mod entry point, runtime assembly, and game adapters | `ve-core`, `ve-persistence` |

The root build shares the Java toolchain and aggregates the three builds.
Toolchain and ModDevGradle versions are defined in `gradle/libs.versions.toml`.

## Build

From the repository root, use the checked-in Gradle Wrapper. On Linux and macOS,
use `./gradlew` in place of `.\gradlew.bat`.

```powershell
.\gradlew.bat clean build
.\gradlew.bat :ve-core:build
.\gradlew.bat :ve-persistence:build
.\gradlew.bat :ve-neoforge:build
```

Deploy `ve-neoforge/build/libs/victoria_economics-0.1.0.jar`. ModDevGradle embeds
both internal Java libraries in this mod JAR with Jar-in-Jar. The development
runs receive the same libraries through `additionalRuntimeClasspath`.

## Development runs

After importing or reloading the Gradle project in IntelliJ IDEA, use the
shared configurations prefixed with `VE` from the Run/Debug selector. In IDEA's Gradle
settings, select the Gradle Wrapper and a Java 21 Gradle JVM. `VE Client` and
`VE Server` run the same Gradle tasks as the commands below. The other
configurations cover build, clean build, DataGen, GameTest, and each Java
library's test task. The `VE` prefix distinguishes the shared Gradle entries
from ModDevGradle's generated application configurations.

```powershell
.\gradlew.bat :ve-neoforge:runClient
.\gradlew.bat :ve-neoforge:runServer
```

The development working directory is `ve-neoforge/run/`. On the client, verify
that the main menu opens and the Mods list shows Victoria Economics 0.1.0. On the
dedicated server, look for the mod initialization message and the server's
`Done` message.

The `:ve-neoforge:runGameTestServer` and `:ve-neoforge:runData` tasks remain available.
The GameTest server requires registered game tests. DataGen writes to
`ve-neoforge/src/generated/resources/`.

## INIT-04 manual verification

- Development client and dedicated server startup passed.
- The packaged mod JAR loaded in a standalone NeoForge 21.1.268 client.
- **Pending in INIT-08** — load the packaged mod JAR in a standalone NeoForge
  21.1.268 dedicated server and verify the mod initialization and server `Done`
  messages.

## References

- [Project design](docs/design/VE-Server-Design-v1.1.md)
- [NeoForge documentation](https://docs.neoforged.net/)
- [Mojang mapping license](https://github.com/NeoForged/NeoForm/blob/main/Mojang.md)
