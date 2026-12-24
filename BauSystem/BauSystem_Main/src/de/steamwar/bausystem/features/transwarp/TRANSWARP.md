# Transwarp

`/tick transwarp <ticks>` advances a region in SlopStone instead of on the server. BauSystem snapshots the region's
tick state, submits it to the SlopStone service over a Unix domain socket, polls until done, and replaces the region's
state when the result is loaded.

The snapshot format, its refusals and loading are in `SlopStone/SNAPSHOT.md`, the service protocol in
`SlopStone/PROTOCOL.md`.

## Region flags

The region's flags become the snapshot's rules, as the region listeners apply them on the server:

- **TNT** `DENY`: explosions break no blocks in the region. `ONLY_TB`: explosions break no blocks in the build area
  (with extension). `ALLOW` protects nothing; the TNT listener's own block clearing is not simulated.
- **Protect** on: explosions break no blocks below the lower of build area and testblock (with extension).
- **Items** off: no items spawn in the simulation.

Server settings that change the simulation (headless pistons, explosion optimisation, item merging, TNT per tick)
are sent with every snapshot.

## Unsupported behaviour

If the service reports behaviour it could not reproduce exactly, or capture left out arrows (`SlopStone/SNAPSHOT.md`),
one line below the done message names the kinds; its hover lists count, first position and ticks after the start. The
result can still be loaded.
