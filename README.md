# Plener

Plener is my test site for designing and testing Minecraft block setups outside the actual game world.
It runs next to your modpacks, not inside them: you pick one of your installed packs and Plener builds
a local test server with that pack's mods. Nothing in the pack itself is changed.

## How it works

1. The launcher finds packs installed by CurseForge, Modrinth App, FTB App and Prism Launcher.
2. For the selected pack it downloads the matching loader server from the official source, hard-links
   the pack's mods into a site folder (no copying), skips client-only mods and adds the Plener bridge mod.
3. The server runs a flat, empty creative world. The bridge exposes an HTTP API on `127.0.0.1`.
4. A browser panel controls the site, and your own game client, connected to `localhost`, is the 3D view.

I use the game client as the view because it is the only thing that renders every modded block
faithfully: dynamic models, Create animations and formed multiblocks.

## Supported packs

| Loader | Minecraft |
|---|---|
| NeoForge | 1.21.1 |
| Forge | 1.20.1 |
| Fabric (and Quilt packs running Fabric mods) | 1.20.1, 1.21.1 |

Other versions from 1.20 up show in the launcher as "not supported yet". Each new version needs its own
bridge build, see [Adding a version](#adding-a-version).

## Running

Requires Java 21.

```
java -jar plener-<version>.jar
```

The launcher opens `http://127.0.0.1:25579/` in the browser. There I accept the Minecraft EULA, pick a pack
and start the site. When the log shows the panel link, I open it and connect the game to `localhost`.

Sites live in `%LOCALAPPDATA%\Plener\sites` (`~/.plener/sites` outside Windows).

The launcher page also has a console field that sends commands to the site server, e.g. `tick rate 40`.

If a mod crashes the server, I put its file name in the "Exclude mod" field and start the site again.
Exclusions are kept per site in `excluded-mods.txt`.

The site server runs without authentication (`online-mode=false`) so that any launcher can join, and for that
reason it only accepts connections from this computer (`server-ip=127.0.0.1`).

## Building

```
gradlew build
```

The launcher with all bridges inside ends up in `launcher/build/libs/plener-<version>.jar`.

If an antivirus scans HTTPS traffic, Java does not trust its certificate and downloads fail with
`PKIX path building failed`. In that case I set this before building:

```
set JAVA_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT
```

The launcher sets this itself at runtime on Windows.

## Project layout

| Folder | Content |
|---|---|
| `common` | Bridge code shared by all loaders: HTTP server, API commands, panel page. Uses only vanilla Minecraft classes. |
| `neoforge-1.21.1`, `forge-1.20.1` | Loader entry point and mod metadata for one game version. |
| `fabric` | Fabric entry point and metadata, shared by all Fabric versions. |
| `fabric-1.20.1`, `fabric-1.21.1` | Version settings (`gradle.properties`) and the version-specific item data class. |
| `launcher` | Pack detection, server installation, site management and the launcher page. |

### Adding a version

1. Add a folder named `<loader>-<minecraft version>` with a `gradle.properties` (copy a neighbour) and,
   for Forge and NeoForge, the entry class and mod metadata.
2. Add it to `settings.gradle` and to the `bridges` list in `launcher/build.gradle`.
3. Run `gradlew :<folder>:runServer` and check the API (see below) on the dev server.

If vanilla classes changed in that version, the shared code in `common` needs a version-specific variant.

## Bridge API

Every command is `POST /api/<command>` on `http://127.0.0.1:25580` with a JSON body and an `X-Plener-Token`
header. The token is generated on every server start and embedded in the panel page.

| Command | Arguments | Result |
|---|---|---|
| `blocks` | none | every registered block with the possible values (`props`) and the default state (`defaults`) of its properties |
| `block` | `x, y, z` | block state at the position (400 when the chunk is not loaded) |
| `place` | `x, y, z, id, props?` | places a block, e.g. `{"id":"create:shaft","props":{"axis":"x"}}` |
| `stress` | `x, y, z` | Create only: the block `speed` (RPM) and its network `stress`, `capacity` (SU) and `overStressed` |
| `rotate` | `x, y, z` | rotates the block 90 degrees around the vertical axis |
| `remove` | `x, y, z` | removes the block |
| `look` | none | the block the first player is looking at and the position next to the hit face |
| `clear` | `x, y, z, r?, h?` | clears the box x±r, z±r, from y to y+h−1 (r ≤ 64, h ≤ 64) |
| `template/save` | `name, from{x,y,z}, to{x,y,z}` | saves the box (at most 64 per axis) as a template, including block data |
| `template/place` | `name, x, y, z, rotation?, keepData?` | places a template with its corner at x, y, z, rotated 0, 90, 180 or 270 degrees clockwise around that corner |
| `template/list` | none | saved templates with their sizes |
| `tick` | `rate` or `sprint` or `reset` | speeds time up by running the vanilla `tick` command: `rate` is ticks per second, `sprint` a number of ticks to run as fast as possible, `reset` goes back to 20 and stops a sprint. Minecraft 1.20.1 has no such command and returns 400 |
| `probe/add` | `kind, x, y, z, side?, rate?` | attaches an energy probe: `source` pushes energy into the block, `sink` pulls it out; `side` is `auto` (default) or a direction, `rate` the maximum per tick |
| `probe/list` | none | probes with the amount moved in the last 20 ticks (`perTick`), since start (`average`) and in total |
| `probe/remove`, `probe/reset` | `id` | removes a probe or clears its statistics |

Blocks placed by `place` and `template/place` run the same placement hook as when a player places them, so mods
that only start working from there (Mekanism multiblocks, beds, doors) behave as in game. On 1.21 the block also gets
the item's default data, which is where Mekanism keeps its default side configuration.

Commands that change or read blocks reject positions in unloaded chunks. Invalid input and invalid JSON return status 400 with an `error` field, a command that does not finish in 30 seconds returns 504 and is cancelled if it has not started. On startup the bridge disables mob spawning,
the day cycle and weather. It does nothing in singleplayer worlds.

## Energy measurement

Plener measures energy with virtual probes instead of its own blocks, so the game client needs no extra mod.
A source probe feeds a block every tick and counts what it accepts: attached to a running machine it shows the
machine's draw. A sink probe drains a block every tick and counts what it gives: attached to a generator it
shows the generator's output. Generators that only push energy into neighbours are measured through a battery
placed next to them, with the sink on the battery.

Ticks while the chunk is not loaded are not counted, so they do not dilute the average. A mod that throws while a probe works does not stop the server: the probe shows `error: ...` as its status.

Probes count in FE on NeoForge and Forge, and in E (Team Reborn Energy) on Fabric.

The site keeps the 5 x 5 chunks around the origin loaded (x and z from -32 to 47), so machines there run
without a player nearby.

"Read stress" shows the speed of a Create block and the stress and capacity of its whole kinetic network in SU.

## Templates

A template is any saved region: a multiblock, a machine line or a whole setup. I build it once in game, mark
two corners in the panel (aim at a block and press "Aim") and save it. Templates are stored as vanilla structure
files in the site world (`world/generated/plener/structures`).

By default a template is placed without its block data: every block starts fresh and multiblocks form again
around their new position. Copied data keeps absolute controller positions and structure ids, so a copied
Create tank would still point at the original controller. "Keep block data" copies inventories and settings
too, for setups without formed multiblocks.

Multiblocks that need a tool to form (for example the Immersive Engineering hammer) are formed by hand in game.

## Security

Both the launcher and the bridge listen on `127.0.0.1` only, reject requests with a foreign `Host` header
(DNS rebinding) and require a per-start token in a request header, so a web page open in the browser
cannot send them commands. If the panel cannot start (for example the port is busy), the bridge logs the error and leaves the world untouched.

## Roadmap

1. More game versions, starting with NeoForge 26.1.

## License

MIT, see [LICENSE](LICENSE). Use it, change it and send fixes.
