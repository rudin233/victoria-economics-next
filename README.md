# Victoria Economics

Victoria Economics is a Minecraft 1.21.1 mod built with NeoForge and Java 21.
Import the repository root as a Gradle project in IntelliJ IDEA.

## Commercial gameplay prototype 0.22

[0.22 综合试玩](docs/testing/Prototype-022.md) · [0.20 独立冻结](docs/testing/Prototype-020.md) · [设计索引](docs/design/README.md)

Use the finance profile on loopback with a fresh `ve-prototype-022` overworld, the expedition data pack and `-Dve.prototype=0.22`. Open V → 商业 for expeditions, project procurement, freight, industry and city lots. The frozen 0.20 and earlier worlds require their matching builds. Gameplay and YAWP integration await manual testing.

## Multiplayer prototype 0.17 (archived build only)

[谈判与研发](docs/design/VE-Multiplayer-017.md) · [双人试玩与验证](docs/testing/Prototype-017.md)

Use the finance profile, a new server with `-Dve.prototype=0.17` and world `ve-prototype-017`. After an operator runs `/vep init`, press V or use `/vep ui` to negotiate or join shared bread research. Keep previous worlds on their matching JARs.

## Economic foundation 0.16 (archived build only)

[专项设计](docs/design/VE-Economic-Foundation-016.md) · [集中试玩](docs/testing/Prototype-016.md) · [实验与对账](docs/testing/prototype-016/README.md)

Use a new finance server with `-Dve.prototype=0.16` and world `ve-prototype-016`. Keep archived instances on their original builds.

## Integrated prototype 0.12 (archived build only)

[试玩指南](docs/testing/Prototype-012.md) · [经济实验与 CSV](docs/testing/prototype-012/README.md) · [开发进度](docs/development/Prototype-Progress.md)

Use a fresh finance instance with `-Dve.prototype=0.12` and world `ve-prototype-012`. Keep older worlds with their original builds. Open V or `/vep ui` after the operator initializes the scenario.

## Integrated prototype 0.6 (archived build only)

[Playtest guide](docs/testing/Prototype-Integrated.md) · [Progress](docs/development/Prototype-Progress.md) · [Experimental settings](docs/development/Prototype-Temporary-Decisions.md)

Use the isolated finance client and dedicated loopback server. The integrated build uses `-Dve.prototype=0.6` and a fresh `ve-prototype-integrated` world. Open the LDLib2 menu with V or `/vep ui`. Refresh the selected firm before confirming actions. Real game acceptance remains pending.

## Prototype 0.1 (archived build only)

[试玩指南 · Minecraft command walkthrough](docs/testing/Prototype-0.1.md) · [Isolation and accounting](docs/decisions/0008-prototype-economic-loop.md)

The local two-company prototype uses the M1 ledger on a dedicated loopback test server with the whitelist enabled.
It requires `-Dve.prototype=0.1`, a fresh `ve-prototype-01` world and an operator running `/vep init`.
Use `/vep` for commands. The project owner confirmed in-game acceptance on 2026-12-18.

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

## Automated tests

Gradle runs the three modules' tests on JUnit Platform. JUnit Jupiter runs
unit tests, AssertJ provides assertions, jqwik runs generated property tests
in `ve-core`, and ArchUnit checks bytecode dependencies from `ve-neoforge`.
The Gradle `verifyModuleDependencies` tasks also check production compile
and runtime dependency graphs as part of `check`.

```powershell
.\gradlew.bat :ve-core:test
.\gradlew.bat :ve-persistence:test
.\gradlew.bat :ve-neoforge:test
.\gradlew.bat jacocoTestReport
```

For each module, Gradle writes HTML test reports to
`build/reports/tests/test/index.html` and JUnit XML to `build/test-results/test/`.
JaCoCo writes production-code coverage to `build/reports/jacoco/test/html/index.html`
and `build/reports/jacoco/test/jacocoTestReport.xml`. Empty production modules
have no classes to report, and there is no minimum coverage threshold.

The architecture fixtures exercise both permitted and forbidden dependencies.
The production bytecode check skips while both internal modules have no
production classes. Once either module has classes, the check scans its
compiled output. The Gradle dependency checks run even for empty modules.

GitHub Actions runs the Wrapper's `clean build` on Linux and Windows for pushes
to `main` and pull requests targeting `main`, using Java 21 and the Gradle
action's cache. Each runner uploads available test and coverage reports. The
Linux runner uploads the deployable Mod JAR on success.

The automated tests use ordinary JVMs. Client, dedicated server, GameTest,
and standalone installation checks are separate from the default build.

## Development runs

All local development, prototype and manual acceptance servers use
`online-mode=false` and `enforce-secure-profile=false`. Preserve both when
creating, updating or redeploying a [local instance](modpack/README.md#本地测试服务端).
Keep it private. Public production servers have a separate authentication policy.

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
- The project owner confirmed release JAR loading on a standalone NeoForge dedicated server during INIT-08.

## SQLite persistence

From the repository root, run `.\gradlew.bat :ve-persistence:test :ve-neoforge:test`
for the file-backed SQLite and packaged-driver tests. Neither task starts a game.

The project owner confirmed SQLite initialization, clean shutdown and same-world
state preservation after restart during INIT-08. See the [acceptance record](docs/testing/INIT-08-acceptance.md)
for the scope of this verification.

Development worlds use the current SQL schema. For a confirmed schema change,
stop the server and preserve the existing database and related files before
rebuilding intentionally at an unused path. Keep damaged or inaccessible files
for diagnosis. The persistence API exposes a verified snapshot and offline
restore to a new path. If a `ve-economy.sqlite.quarantined` marker exists, keep
the server stopped and verify the persisted state before removing the marker.
If writing the marker failed, the original error contains the marker failure
and the same offline verification is required. [Persistence design](docs/architecture/VE-Persistence-Design-v1.0.md)

## Finance redesign

Capital management and financial investment drive the approved [gameplay design](docs/design/VE-Core-Gameplay-Design-v2.0.md).
The [roadmap](docs/development/VE-Development-Roadmap-v2.0.md) targets F1 and F2 together for the first financial prototype.
F0 closed with `finance` as the default development profile with LDLib2 on both sides and YAWP,
Forge Config API Port and squaremap on the server. The owner deferred in-game acceptance. Operational adoption requires joint testing and owner confirmation. [F0 closeout](docs/testing/F0-closeout.md) [Manual guide](docs/testing/F0-finance-acceptance.md)

## INIT-08 mod integration (historical)

The repository pins the Minecraft 1.21.1 / NeoForge 21.1.268 mod files by SHA-512
and stages client and server packs separately. Sable, Create: Aeronautics, and
OpenMap have isolated experiment profiles. See the [modpack installation guide](modpack/README.md)
and the [INIT-08 acceptance record](docs/testing/INIT-08-acceptance.md) for
verification commands and the owner's checks. The standalone release server,
SQLite restart persistence and stable pack client/server baseline passed.
Specialized behavior remains assigned to the relevant work areas.

## INIT-09 economic time

The server provides a single ledger clock and durable scheduler shared by
future economic domains. INIT-09 precedes M1. The default clock advances one
economic tick per second of valid server runtime. Downtime does not generate
economic time. Operators can inspect time positions with `/ve_time_status`.

The new clock tables change the current development schema. Existing
incompatible databases are preserved. The owner passed ET-15 on a dedicated
server, including an empty server, daylight changes, normal TPS changes and
clean restart. [Manual evidence](docs/testing/INIT-09-acceptance.md).

## M1 economic foundation

M1 development is complete. Automated tests cover the internal trading loop,
which uses calendar version 2 under TIME V1.2 and one SQLite transaction for funds,
goods and the settlement record. The owner verified online account opening,
stock queries, a real iron ingot deposit and replay after a clean restart.
The remaining manual checks are deferred with the owner's approval.

Item deposits and withdrawals are disabled by default. The opt-in is scoped
to a dedicated acceptance world. Operational enablement requires separate
approval. [Closeout](docs/testing/M1-closeout.md)
[Progress](docs/development/M1-progress.md) · [Acceptance and commands](docs/testing/M1-acceptance.md)
· [Item integration design V1.1](docs/design/VE-Item-Integration-Design-v1.1.md)

## References

- [Repository instructions for coding agents](AGENTS.md)
- [Current project design V2.0](docs/design/VE-Server-Design-v2.0.md)
- [Design index and F0 decisions](docs/design/README.md)
- [Architecture overview](docs/architecture/architecture-overview.md)
- [Third-party mod integration design](docs/architecture/VE-Mod-Integration-Design-v1.0.md)
- [Economic time design V1.2](docs/architecture/VE-Economic-Time-Design-v1.0.md)
- [Architecture decision records](docs/decisions/README.md)
- [Java coding conventions](docs/development/coding-conventions.md)
- [Development workflow](docs/development/development-workflow.md)
- [Testing and verification strategy](docs/testing/testing-strategy.md)
- [NeoForge documentation](https://docs.neoforged.net/)
- [Mojang mapping license](https://github.com/NeoForged/NeoForm/blob/main/Mojang.md)
