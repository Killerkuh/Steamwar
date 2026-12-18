# Transwarp

`/tick transwarp <ticks>` advances a region in SlopStone instead of on the server. BauSystem snapshots the region's
tick state, submits it to the SlopStone service over a Unix domain socket, polls until done, and replaces the region's
state when the result is loaded.

The snapshot format, its refusals and loading are in `SlopStone/SNAPSHOT.md`, the service protocol in
`SlopStone/PROTOCOL.md`.
