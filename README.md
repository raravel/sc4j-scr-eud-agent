# SC:R for eud-agent

[한국어](README.ko.md)

A variant of the [SC4J SC:R mod](https://github.com/fogofwarlabs/sc4j-scr) for the map tests of [eud-agent](https://github.com/raravel/eud-agent), in which an AI controls the clients. It plays as the SC:R mod does and adds:

- `game`: script functions that read and change the units, players and switches, read the messages on the screen, give orders and report events.
- `profile`: the number of triggers and actions, also for each epScript statement.
- `expect`: checks values and records the results for the program that controls the client.
- Short waits: a LAN game starts without the countdown of the lobby, and in a LAN game, a player that does not respond can be dropped after about 4.5 seconds.

Its LAN games are open only to clients of this mod.

## Use

Start the mod with `--control <port>` and run scripts in the client over the control connection. The [README of the SC:R mod](https://github.com/fogofwarlabs/sc4j-scr#control-the-client-with-an-external-program) describes the start options and LAN games, and [Client control](https://github.com/fogofwarlabs/sc4j/blob/main/docs/client-control.md) the connection.

[scr-eud-agent.d.ts](src/mod/resources/io/github/raravel/screudagent/scr-eud-agent.d.ts) is the manual of `game`, `profile` and `expect`, with rules and examples. It is written to be given to an AI as a prompt, together with the declarations of the other script objects: `control.d.ts` in the engine jar and `scr-control.d.ts` in the mod jar.

## Build

Requires JDK 25.

```
git clone --recurse-submodules https://github.com/raravel/sc4j-scr-eud-agent
cd sc4j-scr-eud-agent
./gradlew test :jar
```

The mod jar is `build/libs/scr-eud-agent.jar`.

The integration tests play maps and need the StarCraft: Remastered installation:

```
./gradlew integrationTest "-Psc4j.data=C:/Program Files (x86)/StarCraft"
```

With an engine checkout (`-Psc4j.engine.dir=<folder>`), the tests also need `-Psc4j.wasmtime.dir=<folder of the wasmtime C API release>`.

| Folder | Content |
|---|---|
| `scr` | the SC:R mod, a git submodule |
| `overlay` | the manifest and LAN host setup that chooses Random for UMS computer slots still waiting for a race |
| `src/mod` | the functions and their declarations |
| `src/test` | the tests |

## Move to a new SC:R mod version

1. Check out the release tag in `scr`.
2. Run `./gradlew test :jar`. If the build reports a changed overlay file, run `./gradlew overlayDiff`, copy the change into `overlay`, and run `./gradlew acceptOverlay`. If SC:R changed a class that `src/mod` uses, the compiler reports the place.
3. Run `./gradlew integrationTest`.

## Release

Set a new `version` in `gradle.properties` on `main`. The release workflow tests the mod, creates the tag `v<version>` and publishes the jar and its checksum. A commit whose version already has a tag makes no release. The release notes name the SC4J version with which the jar was built and tested.

## License

Apache License 2.0 ([LICENSE](LICENSE), [NOTICE](NOTICE)). StarCraft is a trademark of Blizzard Entertainment, Inc. This project is not affiliated with or endorsed by Blizzard Entertainment.
