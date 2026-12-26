# Crew recipes

A crew recipe tells bots how a schematic works, so that people can fight against it or together with the bots.
The recipe only describes the machine: what to use before the fight, and how its cannons are loaded and fired.
The bots decide on their own who does what and when.

Recipes are recorded on a dev build server and are plain text files, which can also be edited by hand.

## Contents

- [Using a recipe](#using-a-recipe)
- [Files](#files)
- [Format](#format)
- [Commands](#commands)
- [What the bots do with it](#what-the-bots-do-with-it)
- [Recording](#recording)
- [When something does not work](#when-something-does-not-work)

## Using a recipe

1. Copy the directory of the recipe to `plugins/FightSystem/crews/<schematic id>`.
2. Restart the server. A new version of the plugin is not necessary.
3. Make sure that the accounts `SW.Bot1` to `SW.Bot16` exist. Every bot in the arena needs one of them.

On a dev server, `/gamemode` works in normal fights as well. In creative and spectator you see the inside of both machines
and can go everywhere, to watch the bots. In survival everything is as usual again, you are also put back to where you were
allowed to be. The next round starts in survival.

While watching, these commands show what the bots do and why. Nobody else sees that.

| Command | Meaning |
|---|---|
| `/crew view` | Shows a label above every bot with what it is doing, or hides everything again. |
| `/crew view <bot>` | Also shows the details of this bot, or hides them again. Right-clicking the bot does the same. |
| `/crew view all` | Shows the details of all bots, to see how they work together. Choosing a single bot afterwards only shows that one. |

The label looks like this. Without a cannon there is only the name and what the bot is doing:

```text
SW.Bot3
Main cannon
-> Far
TNT 14/40
```

The last line is green for work, yellow for settings, triggers and looking, blue for walking, orange for getting out of danger,
and gray with the reason if the bot really has to wait. The pauses which only depend on its difficulty are not shown, the
label keeps what it did last.

The details of every bot have their own color, the same as its name in the label:

- **Line:** The way of the bot, up to the plate where it will stand. Parts it has walked disappear at once. Small cubes are doors it opens and blocks it builds.
- **Large cube:** The block it wants to click or look at, with a thin line from where the bot does that.
- **Glass cubes with numbers:** What the bot is going to place and in which order, the lowest number is the next. The numbers
  only begin with one again when the plan changes, for example because another bot joins or something fails. After a failure
  all bots at a cannon follow the same order, then it is only shown once.
- **Red cube:** What did not work, visible for five seconds. The label tells whether there was no way to it.

Everything stays for about half a second longer than necessary, and so does the text of a bot which only waits for a moment.
Otherwise it would flicker with fast bots.

## Files

```text
crews/
└── 1234/                    id of the schematic
    ├── Setup                general information, and what to use during the setup
    ├── Starter              what to use in the countdown before the fight, like for the MG or SFA (optional)
    └── cannons/
        ├── Main cannon/     name of the cannon
        │   ├── Far          name of the mode
        │   └── Near
        └── Automatic/
            └── Normal
```

- Every way to load and fire a cannon is a mode with its own file.
- The names of cannons and modes can be chosen freely. They appear in the log and in the recorder.
- Files and directories in `cannons` beginning with a dot are ignored.

## Format

- One command per line, in capital letters. Empty lines and lines beginning with `#` are ignored. A comment cannot
  follow a command in the same line.
- Positions are `x,y,z` without spaces, counted from the corner of the schematic with the lowest coordinates, which is
  `0,0,0`. Bots rotate them to their side of the arena.
- All times are in ticks, 20 are one second.
- **Everything between two `WAIT`s is done in any order, also by several bots at once.** If something has to be done
  first, put a `WAIT` behind it.
- `WAIT` continues as soon as everything above is done, `WAIT 0` is the same. With `WAIT 10`, 10 more ticks have to pass
  after that.
- Only two other things separate. Everything below the last `REQUIRE` in a row waits for all of them. In a `VOLATILE` mode,
  the TNT waits until the settings above it are done.
- Settings are changed and triggers clicked while others already place the TNT, for example. If a cannon cannot handle
  something like that, it needs a `WAIT` there.

## Commands

### General information

Only in `Setup`.

| Command | Meaning |
|---|---|
| `REVISION 3` | Revision of the schematic this was recorded for. The recipe is not used with any other revision. |
| `DISABLED` | Bots do not use the schematic. Can be switched in the menu of the recorder, which works as usual. The arena has to be restarted, like after every change. |
| `BOTS 2` | How many bots can work here at most. Default: 1 |
| `CHEST 4,2,9` | Container to refill TNT from. Can be repeated, bots take the one with the shortest way. |
| `POST 5,2,9` | Where a bot waits when there is nothing to do. Can be repeated, every bot takes the free one closest to its next cannon. |

### Actions

| Command | Meaning | `Setup`, `Starter` | Mode |
|---|---|:---:|:---:|
| `TRIGGER 2,2,2` | Click the block once, or step on it if it is a pressure plate. | ✔ | ✔ |
| `TRIGGER 2,2,2 UNTIL 4,3,1 lit=true 20` | Click `2,2,2` until `4,3,1` is like this, and wait 20 ticks after every click before looking again. | ✔ | ✔ |
| `CHANGE 3,3,3 powered=true` | Click the block until it has this state. Nothing is done if it already has it. | ✔ | ✔ |
| `WAIT`, `WAIT 40` | Wait until everything above is done, and then for this time if there is one. | ✔ | ✔ |
| `PLACE TNT 5,1,1` | Place TNT. | | ✔ |
| `PLACE BLOCK 6,1,1` | Place any building block of the kit. | | ✔ |
| `PLACE AIR 6,1,1` | Break the block, which drops as usual. Nothing is done if there is only air or water. | | ✔ |

`PLACE` and `TRIGGER` can have a second corner, like `PLACE TNT 5,1,1 5,1,3`. They are then done for everything in between.
TNT and blocks can be placed in air and everything else a player could place a block into, like water or grass. TNT where the
machine has something like a string is left out, unless a `PLACE AIR` removes it first. The log tells which one it is.

`TRIGGER` clicks no matter what state the block has, `CHANGE` brings it to exactly one state. Use `CHANGE` for everything
which has a state from the table below and has to be right, like a repeater. Use `TRIGGER` for buttons, pressure plates and
note blocks which only have to be clicked.

**A `TRIGGER` does not wait on its own.** Put a `WAIT` above it, otherwise it can fire while somebody is still loading.
Several `TRIGGER`s without a `WAIT` between them are done at once.

`TRIGGER … UNTIL` is for everything which has to be clicked an unknown number of times, for example until a lamp is lit:

- The bot looks first and does not click if the other block already is as wanted. All states of `REQUIRE` are possible, also
  `AIR` and `BLOCK`.
- A single bot does all the clicks. It stands where it can reach the trigger and see the other block, from up to 16 blocks
  away and also through glass. If there is no such place, it fails.
- If the time is too short for the machine to react, the bot clicks once too often.
- It does not separate on its own: other bots change settings and place TNT in the meantime, and several `UNTIL`s are done at
  the same time. Put a `WAIT` below it if the rest has to wait, only the TNT of a `VOLATILE` mode does that on its own.
- After 32 clicks it has failed. In a mode this is like a `REQUIRE` which is not fulfilled: the bots choose the next best mode
  at once, and this one again after 10 seconds, or 2 seconds if the cannon has no other mode. Everywhere else it is skipped after three attempts.
- It does not work with pressure plates, and has no second corner.

`CHANGE` only works with states which a click changes:

| Block | State |
|---|---|
| Repeater | `delay=1` to `delay=4` |
| Comparator | `mode=compare` or `mode=subtract` |
| Lever | `powered=true` or `powered=false` |
| Daylight detector | `inverted=true` or `inverted=false` |
| Note block | `note=0` to `note=24` |
| Door, trapdoor, fence gate (not iron) | `open=true` or `open=false` |
| Lectern | `page=0` for the first page |

### Cannons

Only in the file of a mode.

| Command | Meaning |
|---|---|
| `PRIORITY SHOT 10` | The highest priority is done first, compared over the modes of all cannons. Can be negative. Default: 0 |
| `PRIORITY CHECK 9` | Priority of looking whether the TNT has left after the shot. Default: one less than `PRIORITY SHOT` |
| `SHOTS SOFT 3` | After this many shots in a row, the bots change to another mode of the cannon. This mode can be chosen again after a shot with another one. Default: unlimited |
| `SHOTS HARD 3` | After this many shots in total, this mode is not used anymore in this fight. Default: unlimited |
| `LINK heavy` | All modes with the same word share their shot limits, see [Linked modes](#linked-modes). |
| `FLIGHT 5,1,-3 5,0,-9` | Where the shot flies, the last position is the hit. Bots never use a mode which would miss the enemy machine. Written by the recorder. |
| `MARKER 9,2,1` | The block to click for the cannon in the recorder, if it fires on its own. Bots do not use it. Written by the recorder. |
| `MAY MISS` | Use the mode even if it would miss the enemy machine, for example to hit players. |
| `START 600` | Do not use the mode before this time since the beginning of the fight. |
| `END 1200` | Do not begin with the mode after this time since the beginning of the fight. |
| `REQUIRE 4,3,1 open=true` | Only use the mode if the block is like this: a state, `AIR` (also water) or `BLOCK` (anything else). Can be repeated. |
| `VOLATILE` | The cannon may explode if it is changed to or from this mode while it is loaded. Bots take out all TNT before they change the settings. The TNT waits for the settings above it, also without a `WAIT`. |
| `AFTER SHOT` | Everything below it is done once the TNT has left, for example to close a shield again. |
| `TIMEOUT SHOT 80` | Required. Time after which the TNT should have left the cannon. |
| `TIMEOUT CANNON 240` | Required. Time after which the cannon can be loaded again, in any mode. |
| `TIMEOUT CANNON NEVER` | The cannon is abandoned after this shot, in all modes. |

Both timeouts begin as soon as everything above them is done, usually a `TRIGGER`, or the last block if the cannon fires on
its own. The one of the cannon is longer if something has to move back first.

The end of the file has a fixed order: `AFTER SHOT` with its actions, then the two `TIMEOUT`s. Every mode has to place TNT.
After the shot, only `TRIGGER`, `CHANGE`, `PLACE BLOCK`, `PLACE AIR` and `WAIT` are possible.

### Conditions

- **`REQUIRE` at the beginning of the file** decides whether the mode can be used. A bot looks at the block before anything
  is changed or loaded. If the block is different or cannot be seen from anywhere, the bots choose the next best mode at once,
  and this one again after 10 seconds, or 2 seconds if the cannon has no other mode.
- **`REQUIRE` further down**, for example before the `TRIGGER`, prevents the rest in the same way. TNT which is already
  loaded stays, unless the next mode does not need it.
- Nothing below a `REQUIRE` is done before it is fulfilled. It does not need a `WAIT` below it, but one above it if
  something has to be finished before the bot looks.
- Bots only have to see the block, from up to 16 blocks away and also through glass. They walk until they can. Choose
  blocks which are not hidden behind others.
- Any state of a block can be required, also ones which cannot be changed by a click, like `extended=true` for a piston. Do
  not use directions like `facing=north`, because one of the two machines is rotated.

### Cannons which depend on each other

Cannons which depend on each other are **one cannon with several modes**, for example if they share a barrel or one of them
would set off the TNT of the other. Bots only use one mode of a cannon at a time, and wait for `TIMEOUT CANNON` before the
next one. All modes share this timeout, so `TIMEOUT CANNON NEVER` in one of them abandons all.

A salvo is one mode which loads several cannons. Every cannon has its own `TRIGGER`:

```text
PLACE TNT 5,1,2 5,1,6
PLACE TNT 9,1,2 9,1,6

WAIT
TRIGGER 7,1,1
TRIGGER 11,1,1
TIMEOUT SHOT 80
TIMEOUT CANNON 240
```

Two bots can click both at about the same time, a single one clicks them one after another. It is never certain that both
fire in the same tick. Put a `WAIT` between the `TRIGGER`s if the order matters. If one of the cannons should also be used
alone, add that as another mode of the same cannon.

`REQUIRE` with the TNT of another cannon is not reliable: two bots can begin at the same time, and the TNT is already gone
from its place while the shot still flies.

### Linked modes

Modes with the same `LINK` have `SHOTS HARD` and `SHOTS SOFT` together. They can belong to different cannons, and every
cannon can have several of them. Everything else belongs to each mode, like `START`, `END`, and both `TIMEOUT`s and
`PRIORITY`s.

- It is enough to write a limit into one of the modes. If they are different, the lowest one counts for all.
- Shots are counted together. With `SHOTS HARD 3`, two linked cannons shoot three times in total, not three times each.
- A shot which another cannon is loading, or which nobody has checked yet, already counts. If it fails, it is available again.
- With `SHOTS SOFT 3`, the bots use something else after three shots with any of the linked modes. They can be chosen again
  after one of these cannons was fired with a mode which is not linked. A cannon without another mode continues.

### Examples

A cannon with a trigger. The order of the first five blocks does not matter, the last two are placed one after another:

```text
# Hits the bridge of most machines
PRIORITY SHOT 10
FLIGHT 5,1,-3 5,0,-9

CHANGE 1,1,1 delay=3
CHANGE 1,1,2 mode=subtract
PLACE TNT 5,1,1 5,1,3
WAIT
PLACE TNT 5,2,1
WAIT 12
PLACE TNT 5,3,1

WAIT
TRIGGER 7,1,1
TIMEOUT SHOT 80
TIMEOUT CANNON 240
```

A cannon which fires on its own as soon as the last block is placed:

```text
PLACE TNT 9,1,1 9,1,4
WAIT
PLACE TNT 9,1,5

TIMEOUT SHOT 100
TIMEOUT CANNON 200
```

A big shot at the beginning of the fight. All free bots load it together, and abandon the cannon afterwards:

```text
PRIORITY SHOT 100

PLACE TNT 12,1,1 14,3,6

WAIT
TRIGGER 12,1,8
TIMEOUT SHOT 60
TIMEOUT CANNON NEVER
```

A mode for the first three shots of the fight, which is never used again afterwards. It needs a higher priority than the
other modes of the cannon to be used first:

```text
PRIORITY SHOT 20
SHOTS HARD 3

CHANGE 1,1,1 delay=1
PLACE TNT 6,1,1

WAIT
TRIGGER 7,1,1
TIMEOUT SHOT 80
TIMEOUT CANNON 240
```

A cannon behind a shield, which is closed again after the shot. The bots only load it while the barrel is free:

```text
REQUIRE 5,1,0 AIR

CHANGE 4,1,1 powered=true
PLACE TNT 5,1,2 5,1,6
WAIT
REQUIRE 4,3,1 open=true

TRIGGER 7,1,1
AFTER SHOT
CHANGE 4,1,1 powered=false
TIMEOUT SHOT 80
TIMEOUT CANNON 240
```

A mode against players near the end of the fight, which does not need to hit the machine:

```text
START 12000
MAY MISS

PLACE TNT 5,1,2 5,1,4

WAIT
TRIGGER 7,1,1
TIMEOUT SHOT 80
TIMEOUT CANNON 240
```

For a fixed order like three times far, twice near and then only far, record far as two modes:

| Mode | Commands |
|---|---|
| `Far first` | `PRIORITY SHOT 30`, `SHOTS HARD 3` |
| `Near` | `PRIORITY SHOT 20`, `SHOTS HARD 2` |
| `Far` | `PRIORITY SHOT 10` |

`SHOTS SOFT` is meant for variety during the whole fight. It only forces the change: after one shot with another mode, the
bots choose freely again by priority and changes.

## What the bots do with it

When the bots begin to load a cannon, they forget the TNT of the shots which have already left.

### Difficulty

All bots play by the same rules and know equally little. The difficulty only changes how fast and attentive they are:

| Bot | About one TNT every | Walks | Looks around |
|---|---|---|---|
| Easy | 52 ticks | 3.3 blocks/s | 12 directions |
| Normal | 22 ticks | 4 blocks/s | 24 directions |
| Hard | 11 ticks | 5 blocks/s | 48 directions |
| Very Hard | 8 ticks | 5 blocks/s | 72 directions |
| Insane | 6 ticks | 6.7 blocks/s | 96 directions |
| Perfectionist | tick, which no player can do | 6.7 blocks/s | 128 directions |

Where the way bends, bots walk diagonally if there is enough space on both sides of the corner. They are not faster than on a
straight way. At walls, doors, ladders and in water they go around the corner.

Bots leave after the fight. For another round they have to be added again.

### Before the fight

`Setup` is done during the setup, and the bots are ready afterwards. `Starter` is done in the countdown before the fight.
A block which does not work is skipped after three attempts.

Afterwards every bot goes to the cannon where it will begin and stays there until the fight starts. With the same priority,
every team begins with a random one. With a `POST` the bot waits there instead.

The bot also chooses a random mode for the first shot of this cannon, one with the highest priority, and already makes its
settings: every `CHANGE` and `UNTIL` up to the first block or `TRIGGER` in the file. It continues with that during the
countdown if necessary. All other cannons are set in the fight. TNT is not placed before the fight.

### Choosing a cannon and mode

1. A bot which is the only one working at a cannon finishes the shot first, even if something else is more urgent.
   If several bots load it, the one who was there first stays, and those who came later leave.
2. The highest priority is next. With the same priority, the bots spread over the cannons. If several bots load the
   same one, a bot which cannot help at the moment goes to the next cannon, and the others finish it. After a shot, a
   bot changes to the nearest other cannon, and only uses the same one again if there is no other. What counts
   is how far it has to walk to the trigger, as far as it knows the damage.
3. If several modes of a cannon have the same priority, the one with the fewest changes is used. Every block to place, to
   remove or to set counts as one change, clicks do not. If that is equal as well, it is random. The first shot uses the
   mode which was chosen before the fight.

Modes are never used if they would miss the enemy machine, unless they have `MAY MISS`. The recorded `FLIGHT` has to pass
through the box around the enemy machine. Whether there is still something to hit in it does not matter. Modes without a
recorded flight are always used. If a cannon has no other mode at the moment, its mode is used beyond the soft limit.

> **Note:** Bots remember the settings of the last shot. With the same priority they therefore often stay with the same
> mode, because switching to another one needs more changes. `SHOTS SOFT` makes them change it.

### Loading

- Before a bot changes or loads anything, it looks at the trigger. If it is gone, the mode is given up until something is
  repaired. If the trigger cannot be seen from anywhere, or was not there at the beginning, the mode is used anyway.
- TNT is only placed against another block, or instead of something like tall grass, like a player has to do it.
- Between two `WAIT`s, the bots place the TNT in an order in which nothing blocks the way to the rest and every TNT has
  something to hold on to.
- Bots place the TNT from the height where they stand at the trigger, or from above, as long as they can reach it from there.
  They reach over the edge like a sneaking player, so TNT directly next to them can be up to four blocks below their feet.
  If the trigger can be reached from several heights, the place nearest to it counts. That is worked out once per cannon at
  the beginning, there is nothing to set in the recipe.
- They only go down into the cannon if there is no other way, and rather take a longer way than jumping down somewhere. They
  never jump down if they could not get back to the trigger, not even by loading their way up.
- A bot never places TNT if it could not get to the trigger afterwards. In a ditch it is enough if it can load its way up.
  If there is no such place for a TNT, the bot tries the others first, and gives up the mode after three attempts.
- All TNT touching each other is one chamber. A chamber is loaded completely before the next one begins, the nearest one first.
- Within a chamber the bots walk along its longer side. On the way in they place everything below their feet, column by column
  and each from the bottom to the top, so that they always walk on it and never fall down. On the way back they place
  everything above, the furthest column first and each from the top to the bottom. The space they stood in comes last.
- If the ceiling is too low to walk on a layer, it counts as above their feet, no matter from which height the bots trigger the
  cannon. Otherwise the front of it would be in the way of the back, like in a static with a note block in the floor.
- A chamber which is two blocks wide is loaded in one go. A single bot loads wider ones in strips of two blocks, and a last
  one of one block if there is something left. If all TNT is above or below the bot, it goes there in one strip and comes
  back in the next one.
- The space above can be narrower than the floor. It is divided into its own strips, and loaded as soon as the whole floor
  below it is there.
- If all TNT hangs above the bots, or a chamber is entered from the side, several bots load its strips side by side with the back
  one first, because nobody could reach past a finished strip.
- If a chamber closes the way to another one, the one behind is loaded first, no matter how many bots are there. Whoever has
  nothing else to do meanwhile helps there or goes to another cannon.
- If the way to a chamber leads over the TNT of another one, like in an SMS with a door between its two chambers, nobody begins
  with the one behind before the floor of the front one is there. Everything above that floor waits for the one behind.
- If TNT cannot be reached because something was loaded too early, for example after a bot had to leave its half or by a mode
  which was given up, the bots take that out once and load it again in the right order, before they give up the mode. That
  can also be TNT of another chamber.
- If loaded TNT is in the way of a setting, the bots take out as little of it as possible, change all settings, and only then
  load again. They try that once per shot.
- TNT of another mode which is already where it should be is skipped, also if it cannot be reached anymore.
- Bots reach through the open part of stairs, slabs and similar blocks, like a player.
- If a full chamber would be in the way of another one, the bots only load what is below their feet there, then the other
  chamber, and then come back for the rest.
- A bot which is in a ditch loads its way out: it jumps and places the TNT below it. If the top can only be reached by standing
  on other TNT, they load that first.
- If a setting cannot be reached, like a repeater high above the floor of a static, the bots load the TNT below the height of
  the trigger in the chamber next to it, change the setting while standing on it, and load the rest of that chamber
  afterwards. All other chambers are still completed one after another. The next shot begins with the usual order again. This
  only works if there is no `WAIT` between the setting and that TNT, and not for `VOLATILE` modes.
- A cannon without a trigger has no place to come from. There the last TNT, which fires the cannon, counts instead.
- If some TNT can only be reached while standing on other TNT, like in a second chamber behind the first one, the bots load
  what they need to stand on first, then this TNT, and then the rest.
- Bots leave the place if they stand where another one has to place something. They go on with their own next block from
  somewhere else, and leave that TNT to the other one. If a player stands there, they ask the player
  to make way and continue with the rest first. Players who only watch are never in the way.
- Settings are changed before the TNT is placed if the same bot can do both.

### After the shot

Bots get away from ignited TNT they see. It hurts up to 8 blocks away, and they want to be at least 13 blocks away because it
gets pushed around.

If another cannon which needs something is at least that far away, they go on there at once instead of waiting for the
explosion. The way there has to lead them out of the blast before the TNT explodes, and must not come back into it. The same
goes for the way to a TNT chest. A bot which is the only one at a cannon with TNT in it does not leave it for another one.

Otherwise they run to a safe place and wait there until the TNT is gone, or until there is something to do elsewhere. If there is no way to such a place, 9 blocks have to be enough, then a
place behind something, and otherwise they at least get further away. For those two they never go further down, for example
onto a ladder into the cannon. Before they take cover, and before they give up on finding a way, they no longer rely on
obstacles they have seen earlier, like pistons, and go there to look again. A bot which has to trigger the same cannon again first
stays until about two seconds before the TNT explodes. TNT behind a wall does not hurt anybody, so they ignore it.

A bot which sees the TNT of the cannon ignite knows that it has fired, no matter who triggered it. It has to be within 16
blocks, without anything but glass in between.

If no bot saw that, one has to look whether the cannon is empty. As soon as `TIMEOUT SHOT` is over and nothing with a higher
priority than `PRIORITY CHECK` is left to do, it looks at the places of the TNT. Seeing
them from up to 16 blocks away is enough, and the bot only counts those it can see from the place where it sees the first one:

- **Most of it is gone:** The actions below `AFTER SHOT` are done, and the cannon is loaded again when `TIMEOUT CANNON` is over.
- **Half of it or more is still there:** The bots try to fire again without waiting for `TIMEOUT CANNON`. If that happens with
  two shots in a row, they give up the mode. The second try always uses the same mode, so nothing is changed in between. Only
  if a `REQUIRE` of it is not fulfilled anymore, another one is used.

A few TNT which stay in the cannon are therefore no problem. The next shot uses them again, and a mode which does not need
them removes them first.

The cannon is not loaded again before somebody has seen the shot or has looked. As soon as `TIMEOUT CANNON` is over,
looking is therefore at least as important as the next shot of the cannon. `PRIORITY CHECK` only matters until then.

Only shots of the bots whose TNT has left count for `SHOTS`. If all modes of a cannon have reached their hard limit, it is
abandoned.

### Changing the mode of a loaded cannon

A mode is given up if the TNT does not leave, or if something in it does not work three times. For TNT and blocks, attempts only
count while nobody else at the cannon gets on. The bots then use another
mode of the cannon, until something is repaired:

- TNT needed by the next mode stays in the cannon, only the rest is taken out.
- If one of the two modes is `VOLATILE` and they have different settings, all TNT is taken out before anything is changed.
  If that is not possible, the bots leave the cannon alone until it is fired or emptied by a player.
- If no mode can be used anymore in this fight, the cannon is unloaded.

The whole cannon is given up as soon as a bot sees that a solid block directly next to the TNT of one of its modes was
destroyed and cannot be repaired. If a trigger is gone, only the modes using it are given up.

Every bot checks that four times per second for everything it sees from up to 16 blocks away, also while it is loading. It stops
at once if its own mode cannot be used anymore.

### Repairing cannons

Bots put back blocks which were shot out of a cannon, before they continue to use it. They only do what is quickly done:

- The hole is at most 3 blocks away from something the recipe uses for the cannon, and a bot sees it from up to 16 blocks away.
- The kit still has the same block, like a repeater or redstone. Building blocks can be replaced by any other building
  block. Everything else stays broken.
- With more than 10 such holes in sight, the cannon is not repaired. A hole which cannot be reached is skipped.
- Only explosions count as damage. Blocks which were not at this place at the beginning, like an extended shield, are not
  put back.

Modes which were given up are tried again after a repair. TNT is not part of it, the bots load that anyway.

### Playing together with people

- Bots notice when players of their team place or remove TNT. They only notice a shot if they see the TNT ignite. Otherwise
  they find out when they work at the cannon again.
- A cannon which a player begins to load belongs to them until they have not done anything to it for 30 seconds.
- Players are given some time to leave before a bot fires.
- Bots leave the cannon before it is triggered, so that no piston gets them stuck: they trigger it from outside if they can
  touch the trigger from there, and wait up to 10 seconds for bots still between or on the TNT. Whoever fires checks that
  again right before the click.

### Several bots at one cannon

- Bots spread over the cannons first. They only share one if there are more bots than cannons to load, or if it has a higher
  priority than the others.
- Another bot only comes to help if there is enough left to do when it arrives, at least about a second of work. Otherwise it
  goes to another cannon or stays where it is.
- Every bot loads its own chamber. If there are more bots than chambers, the one with the most TNT left per bot is cut in two
  along the axis with the bigger slices, so that the bots work next to each other. Whoever is already there keeps its side, and they move back at about
  the same speed, so nobody closes the way of the other.
- Chambers which are only one block wide or almost done are left to one bot, somebody else would only be in the way.
- A mode is never loaded by more bots than there are chambers and slices to cut them into. All others go to other cannons. A slice
  has at least 4 TNT, and bots which get new TNT leave their place to somebody else after a few seconds.
- If nothing can be split, they load together: while one places a TNT, the others already go to where the next ones belong and place them as soon as it
  is their turn. The order stays the same as for a single bot, so nobody blocks the way of the others. If there is no way to that
  place yet, they already go to the trigger instead of waiting where they are.
- As soon as a TNT cannot be placed, they go back to the order for a single bot, and everybody may try it.
- The same is done over a `WAIT`, or while the last setting of a `VOLATILE` mode is changed. Nobody gets ready for the trigger or
  the last TNT of an automatic cannon, that would be too dangerous.
- Every TNT is placed by one bot. The others do not stand where it belongs, and choose other places to stand than their
  teammates if there are any nearby.
- What a waiting bot can do from where it stands, it takes from a bot which would still have to walk there. A bot at the
  cannon also takes over from one which is only on the way, so nobody waits for somebody to arrive.
- The bot at the trigger fires. The others get away from the TNT, it waits for them for at most 2 seconds, or 10 if they
  stand on the TNT.

### Water

Bots can swim, but avoid it if there is a short way around. They leave the water if they have nothing to do there, and get
out first if they know no way to their next task from there.

### Locked up in a cannon

If a bot knows no way to the trigger anymore, for example in water between the TNT, it breaks the TNT which is in its way, one
after another until it gets out. The TNT is placed again before the shot. Other blocks of the machine are never broken.

A bot which fell into a pit builds its way up with TNT, like a player would do it, and breaks loaded TNT above it on the way.
It does that before anything else, also if another cannon would be next. Afterwards it removes this TNT again from
outside, except for what belongs into the cannon anyway. As long as it is down there, what it cannot reach does not count as
a failure of the cannon, others can still use it.

Bots only use the building blocks of their kit outside of the cannons: not in or next to the chamber, not next to anything
the recipe uses, and not where the recorded shot flies. The only exceptions are `PLACE BLOCK` and the repair of holes in the walls.

To not fall in the first place:

- Bots never walk to where they would not get away from anymore, also not into deep water. If a block can only be reached from
  there, they leave it alone.
- Bots do not push each other, and flowing water does not push them away while they stand somewhere. Explosions still do.
- Whatever they do at a cannon, bots look for a place at the height of the trigger or above first, also for settings.
- If several bots are at the cannon, they do not go down to load their way up, because the others would place that TNT. They
  only do it if it does not work in any other way.
- Nobody clicks the trigger while standing on the loaded TNT if there is any other place for it.
- Before a shot, the bot at the trigger waits up to 10 seconds for bots which still stand on the TNT.
- Bots only take TNT out of a cannon from where they still get back to the trigger afterwards, and never the one they stand on.

### Knowledge

Bots only know what a player could know as well. They have to see or touch a block to notice that it has changed, and know
nothing about the interior of the enemy machine.

## Recording

The recorder is part of the BauSystem and only available on dev servers.

1. `/crew` opens a selection of schematics, `/crew open <schematic>` opens one directly. **This replaces everything on the
   test block.** The first time, all containers with TNT are added as `CHEST`. Dispensers, droppers, hoppers and crafters are
   left out, because they are part of the machine. Use `/crew chest` to add or remove single ones. The search can be repeated
   in the menu, which also brings back those which were removed.
2. Swap hands to open the menu. The stage there decides what a click on a block does.
3. **Setup:** Click on everything to use once. Click it again to set how long to wait before it, to remove it, or to have it
   clicked until another block has a state. Bring that block into the state first, in the stage **Use normally**.
4. **Starters:** Click on the block which starts the MG or SFA. It has the same menu.
5. **Cannons:** Click on the trigger of a cannon and choose **New mode**. Your hotbar is replaced by these tools until the mode
   is saved or discarded:

   | Tool | A right click |
   |---|---|
   | Hand | Uses blocks normally. Every changed repeater, comparator, lever, trapdoor, fence gate, lectern and daylight detector becomes a setting of the mode. If you change it back, it is none anymore, unless another mode needs it. |
   | TNT | Places TNT, which is recorded. Break it to remove it. |
   | Order | Has the clicked TNT placed last, one after another. Click it again to set the wait before. |
   | Click until | First on the block to click, then on the one which has to be like now in the end. Bring the machine into that state with the hand first. Every mode can have its own block, like one lamp for each. If you choose none in a new mode, the recorder takes the known one which is lit now. Click on the first block twice for its menu, which removes it from all modes. |
   | Condition | The clicked block has to be like now to use the mode, as a `REQUIRE` at the beginning. Sneak for the space in front of it, for example for `AIR`. Click again to remove it. |
   | Wait | Adds a `WAIT` at the current point: before the TNT if there is none yet, otherwise it sets the one before the trigger. Click on TNT, a trigger or a block of **Click until** to change the time there. |
   | Save and fire | Saves the mode and fires it, which records the flight and `TIMEOUT SHOT`. |
   | Discard | Removes the TNT and changes all settings back. What the machine did in the meantime stays, use `/crew reset` for that. |

   The line above the hotbar shows what you are working on. All other modes get the state of the untouched schematic for new
   settings. The recorder only writes the `WAIT` before the trigger and those between TNT with an order on its own.
   Doors are no settings, because players open them to walk around. Close a fence gate again if you only walked through it,
   otherwise it becomes a setting. While no mode is recorded, fence gates only open and close.
6. Click on the trigger again for the menu of the cannon: `TIMEOUT CANNON`, the `WAIT` before the
   trigger, its name and its modes. The `WAIT` is changed for the current shot, otherwise for the shown mode, or for all
   modes if none is chosen. `SHOTS HARD`, `SHOTS SOFT` and both `PRIORITY`s can be set for all recorded modes at once, different
   values are shown as a range like `0 .. 3`. Every mode still counts its own shots, unless they are linked. Click on a mode to show it and to change it:
    - **Edit:** Puts its settings and TNT back into the machine, with the same tools as above. Saving replaces the mode, lines
      written by hand stay. It is only fired again if its settings or TNT are different.
    - **New mode based on this one:** Also puts everything back, but saves it as a new mode and leaves this one as it is. Change
      the settings, everything else is taken over: TNT, waits, conditions, priorities, limits, `LINK` and lines written by hand.
      It is always fired to record its own flight. Without any change to settings or TNT, no second mode is created.
    - **Rename:** Names of cannons and modes are shown in the world, and are also the names of the directories and files.
    - **Order and waits:** Shows everything the mode does. Click on a line to add a `WAIT` above it. Click on a `WAIT` to set its
      time, right click to remove it. Red triggers have none and could fire too early. Blocks of the setup and starters have
      the same entry.
    - **Link with other modes:** Choose the modes of any cannon which have the same `SHOTS HARD` and `SHOTS SOFT`. From then on,
      both are changed in all of them. Linking uses the lowest limits. A mode has one `LINK`, a new one replaces it.
    - Both `PRIORITY`s, `START`, `END`, `SHOTS HARD`, `SHOTS SOFT`, `MAY MISS` and `VOLATILE` can be changed there as well.
   After every change the menu opens again, ESC closes it.

   Cannons which fire on their own are recorded with `/crew auto` instead of a trigger. The first time, click on any block near
   the cannon, or sneak for the space in front of it. It is marked in cyan and opens the menu of the cannon like a trigger, where
   you can also choose another one. Bots do not use it. Then the recording begins. Load the cannon like in a fight: as soon as TNT
   ignites, the loading is done. The mode is saved with the TNT placed last at its end, and the shot is recorded. While you edit
   such a mode nothing ignites, use **Save and fire** there, and **Order** if other TNT starts the cannon now.
7. `/crew close` shows where the recipe was saved.

Triggers are not used by clicks while recording, and settings can only be changed within a mode. Use the stage **Use normally**
to try something out, nothing is recorded there.

| Command | Meaning |
|---|---|
| `/crew` | Opens the menu |
| `/crew open <schematic>` | Pastes a schematic, and continues its recipe if there is one |
| `/crew auto` | Begins or saves a mode of a cannon which fires on its own |
| `/crew wait [ticks]` | Adds or removes a `WAIT` before the TNT, or sets the one before the trigger once there is TNT |
| `/crew chest` | Adds or removes the container you look at |
| `/crew post` | Adds or removes a waiting place at your position |
| `/crew maxbots <amount>` | Sets `BOTS` |
| `/crew show`, `/crew hide` | Shows or hides the markers. TNT is combined to the same boxes as in `PLACE TNT` |
| `/crew reset` | Pastes the untouched schematic again |
| `/crew close` | Closes the recipe |

### Recording together

Different schematics can be recorded at the same time, each in its own region. If somebody opens a schematic which is already
open on the same server, both work on the same recipe:

- Everybody has their own stage, selected cannon and markers, and sees the changes of the others at once.
- Several cannons can be recorded and fired at the same time. Every ignited TNT counts for the cannon it was placed for, and
  TNT ignited by the machine itself for the nearest one. Only the next mode of the same cannon has to wait until its last
  shot has exploded.
- Several people can load the same cannon: whoever joins selects it by clicking on its trigger or marker, and gets the tools as well. Only TNT placed by somebody who
  has selected the cannon is recorded. One of them saves the shot for all.
- `/crew reset` resets the schematic for everybody, and discards all shots which are not saved.
- `/crew close` only ends it for yourself. The unsaved shot of a cannon is discarded once nobody has it selected anymore.

### Editing by hand

Everybody has to close the recipe before its files are edited. The recorder only changes the lines it has to, so comments and commands written
by hand stay. There are three exceptions:

- `PLACE TNT` lines directly below each other are combined to as few boxes as possible whenever the recipe is opened or
  saved. Lines with something in between, like a comment or a `WAIT`, are not combined with each other.
- Recording a mode again with the same settings and TNT, but another order or other waits, replaces its `PLACE TNT` lines
  and the `WAIT`s between them.
- `TIMEOUT SHOT` and `FLIGHT` are measured again whenever the mode is recorded again.

These have to be added by hand: `REQUIRE` further down,
`AFTER SHOT`, `TIMEOUT CANNON NEVER`, `PLACE BLOCK`, `PLACE AIR`, and any `TRIGGER` in a mode besides the selected
one.

## When something does not work

A recipe with a mistake is not loaded. The log names the file and line, for example
`crews/1234/cannons/Main cannon/Far:9: PALCE TNT 5,2,1`.

| Problem | Reason |
|---|---|
| `Crew recipe … is disabled` | There is a `DISABLED` in its `Setup`. |
| No bots can be selected | No recipe was loaded, or all bot accounts are in use. |
| `Crew recipe … is for revision …` | The schematic was changed. Open the recipe in the recorder, check it, and copy it again. |
| `… has no TIMEOUT SHOT` or `… has no TIMEOUT CANNON` | Both are required in every mode. |
| `Bots do not use …` | The recorded flight misses the enemy machine of this fight. |
| `… knows no way from … to … in …` | The bot cannot get from where it is to this cannon, it is probably cut off there. It continues with the others and tries again every 10 seconds. The cannon stays available for everybody else. |
| `Bots gave up …` | A mode did not work in this fight, the reason is in the same line. |
| `Bots skipped …` | A block of the setup or starters did not work, or TNT could not be taken out. |
