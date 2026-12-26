# Plener

Plener is my test site for designing and testing Minecraft block setups outside the actual game world.
It runs next to your modpacks, not inside them: you pick one of your installed packs and Plener starts
a local test server with that pack's mods.

How it works:

- a local NeoForge server with the pack's mods runs a flat, empty test world,
- the `plener-bridge` mod exposes an HTTP API on that server, reachable from `127.0.0.1` only,
- a browser panel controls the site, and a Minecraft client connected to the server is the 3D view.

I use the game client as the view because it is the only thing that renders every modded block
faithfully: dynamic models, Create animations and formed multiblocks.

## Status

Stage 1 (done): bridge mod, flat test site, placing, rotating, reading and removing blocks from the panel.

Planned:

1. Launcher: detect installed packs (CurseForge, Modrinth App, FTB App, Prism) and build a test server for the selected one.
2. Multiblocks: inserting structure templates.
3. Test energy source and sink with FE/t measurement.
4. Stress (SU) measurement in Create kinetic networks.
5. Speeding up time (`/tick rate`, `/tick sprint`).
6. Saving and loading setups.

## Requirements

- Java 21
- NeoForge 21.1.x server (Minecraft 1.21.1)

## Building

```
cd bridge
gradlew build
```

The mod jar ends up in `bridge/build/libs/plener-<version>.jar`. I drop it into the server's `mods` folder.

If an antivirus scans HTTPS traffic, Java does not trust its certificate and downloading dependencies
fails with `PKIX path building failed`. In that case I set this before building:

```
set JAVA_OPTS=-Djavax.net.ssl.trustStoreType=Windows-ROOT
```

## Running

1. Start the server with the mod. The log shows `Plener: panel at http://127.0.0.1:25580/`.
2. Open that address in a browser.
3. Connect to the server with a Minecraft client to see the site.

The port can be changed with the JVM property `-Dplener.port=<port>`.

On startup the mod disables mob spawning, the day cycle and weather on the server.

## API

Every command is `POST /api/<command>` with a JSON body and an `X-Plener-Token` header.
The token is generated randomly on every server start and embedded in the panel page.

| Command | Arguments | Result |
|---|---|---|
| `blocks` | none | every registered block with the possible values of its properties |
| `block` | `x, y, z` | block state at the position |
| `place` | `x, y, z, id, props?` | places a block, e.g. `{"id":"create:shaft","props":{"axis":"x"}}` |
| `rotate` | `x, y, z` | rotates the block 90 degrees around the vertical axis |
| `remove` | `x, y, z` | removes the block |
| `look` | none | the block the first player is looking at and the position next to the hit face |
| `clear` | `x, y, z, r?, h?` | clears the box x±r, z±r, from y to y+h−1 (r ≤ 64, h ≤ 64) |

Invalid input returns status 400 with an `error` field.

## Security

The HTTP server listens on `127.0.0.1` only. Requests with any other `Host` header are rejected, which
protects against DNS rebinding. Requests without the token are rejected too, so a foreign web page open
in the browser cannot send commands to the site.

## License

MIT, see [LICENSE](LICENSE). Use it, change it and send fixes.
