# Three in a Row: developer notes

How the project fits together, so changes can be made quickly and safely. Read this before changing anything; update
it when something here stops being true.

**Standing rule from the owner: no sounds.** Don't add beeps or other sounds unless the owner asks; use visual notices
instead (e.g. `DuelScreen.banner`, a highlighted box).

## Running

```
javac -d out src/*.java          # Java 8 or newer
java -cp out GameGUI             # the game (Main is an old command-line entry point)
```

The game looks for its data files in the folder it's run from, in `solver/`, and in folders above the compiled
classes:

| File | What | Size | In git |
|---|---|---|---|
| `boards900900.dat` | 4x4 solved table (written by `Boards` if missing; takes about a second) | 0.5 MB | yes |
| `solved_5x5_6_wins4.bin` | 5x5 solved game, compact format (see below) | 0.48 MB | yes |
| `solver/solved_5x5_6.bin` | 5x5 full table (one byte per position); only needed to re-check things | 610 MB | no (`.gitignore`) |

Without the 5x5 file, the 5x5 screens explain how to build it, and duels refuse lists with 5x5 (`#`) entries.

## Rules (4x4 and 5x5)

- 4x4: 4 pieces each; 5x5: 6 pieces each. A move is one piece one square up, down, left or right into an empty
  square. Three in a row (across, down, diagonally) wins.
- **No legal move = draw** (changed from "loses" in Dec 2026; the save format version was bumped then).
- Whose turn it is follows from the position: **X moves when the sum of (row + column) over all pieces is even**.
  Every move changes that parity, so there is no separate turn bit. Swapping X and O doesn't change the parity, so
  "the same pieces with the other side to move" is the colour-swapped position (`Rules.swapColors`). That is how the
  Analyzer lets you choose who moves without storing anything extra.
- Squares are numbered 1..n*n from the top left, row by row; labels are column letter + row counted from the bottom
  (`A4` is square 1 on 4x4, `A5` on 5x5).

## Source files (`src/`)

| File | What |
|---|---|
| `Boards.java` | 4x4 table: 900,900 positions, slots 0-7 piece squares, 8 turn, 9 result, 10 distance (plies). `solve()` is a retrograde solver. Used directly by the Play screen. |
| `Rules.java` | Board-neutral game layer. Positions are `long`s. `Rules.Four` wraps `Boards` (position = board number). `Rules.Five` reads the compact 5x5 file (position = X bits + O bits << 25) and works values out (see below). Also random puzzles by length and side. |
| `GameGUI.java` | Window, home screen, navigation. `View` = every display helper for one board (result text, move scoring, best line...). `BoardPanel` draws any board size; also a "placing" mode. `PuzzleScreen` and `AnalyzerScreen` take a `View`, so 4x4 and 5x5 share one implementation. `PlayScreen` (4x4 games). Export/import plumbing (`saveText`, `importFile`, `openDoc`). |
| `Exports.java` | Text format for export/import (documented at the top of the file) and its parser. |
| `Duel.java` | Puzzle duel rules: settings, `State` (sent over the network), `Match` (the referee, runs on the host), networking (TCP 47474, UDP discovery 47475). |
| `DuelScreen.java` | Duel UI: start screen, lobby, advanced settings, My defaults (list + editor), play screen, between-puzzles screen, review sidebar, robot test mode. |
| `Humanlike.java` | The computer's humanlike pick among its best moves (Play, Puzzles; explained in the Analyzer's "Why this move" tab). |
| `DuelLog.java` | Saves duels between people to `duel-logs/` (only where that folder exists; it's in .gitignore). |
| `DuelDefaults.java` | A player's saved duel settings ("My defaults"): the file on their device and the me/opponent mapping. |
| `Game3D.java`, `Play3DScreen.java` | The 7x7 game (four in a row, 14 pieces each), played with a look-ahead search, not a table. The names are left over from removed 3D cube games. |
| `Main.java` | Old command-line entry point (prints puzzles). |

## 5x5 storage (compact format)

`solver/solve.c` solves any board up to 5x5 by retrograde analysis. Positions are stored once per symmetry class
(the 8 rotations/reflections all keep the turn parity on 5x5; on 4x4 only 4 do):
`index = class(X's pieces) * C(n*n - p, p) + rank(O's pieces among the free squares, in standard orientation)`.
`Rules.Five` reproduces this indexing exactly (checked against the C code on 200,000 positions).

`solved_5x5_6_wins4.bin` stores only **wins of 4 or more moves** (323,506 positions, sorted per length, delta +
varint, then the whole body deflated with zlib; the 20-byte header "TWW2", N, P, minStored, maxLen stays plain).
Everything else is worked out on the fly:

- win in 1: some move makes three in a row;
- win in 2: some move leaves the opponent lost in 2 plies (no immediate win for them, they have a move, and every
  move they have lets us make three);
- win in 3: some move leaves the opponent lost in at most 4 plies (no immediate win for them, they have a move, and
  every move they have lets us win in 1 or 2);
- loss: every move gives the opponent a win; the length is the longest of those plus one;
- draw: anything else (including no legal move).

`solve 5 6 - wins=FILE checkderived` re-solves (about 5 minutes on 2 cores, 1.2 GB of memory), writes the compact
file and checks the worked-out value against the full table for all 610 million positions. `min=3` also stores
3-move wins (the old 2.5 MB file, `solved_5x5_6_wins.bin`, which was checked that way with 0 differences); the
default `min=4` file was checked against that one with `tests/FiveCompare` (all 255 million positions without a
line: 0 differences, 1,566,059 worked-out 3-move wins) and on 4x4 against the full table. Puzzles of 1-3 moves are
found by trying random positions (about 1 in 3 is a win in 1, 1 in 50 a win in 2, 1 in 400 a win in 3; a 3-move
puzzle takes a few ms), so they aren't indexed; counts for every length are in the file header. Timings against
the old file: loading 64 ms instead of 255 ms; a position plus all its moves' values about 0.04 ms instead of 0.02.
The reader also accepts uncompressed ("TWW1") and `min=3` files.

Building the solver: `clang -O3 -o solver/solve solver/solve.c -lz` (add `-fopenmp` where available for all
cores).
Other modes: `solve N P table.bin` writes the full table; `solve verify N P table.bin` re-checks a full table;
`solve 4 4 - check.txt` compares with the Java 4x4 table exported as `xmask omask turn result dist` lines.

## Duel

The host runs `Duel.Match` (the referee: puzzles, clocks, move checking) and sends the whole `State` after every
change (`STATE\t` + URL-encoded `key=value&...`). The guest only sends what its player does. Messages are
tab-separated lines: `HELLO\tPROTOCOL\tname`, `STATE\t...`, `ERR\t...`, `BYE`, and the intents below. **Bump
`Duel.PROTOCOL` whenever messages or State keys change**, so mismatched versions are refused at join.

Intents (`Match.handle`): `SET key value` (lobby only; any change cancels both agreements), `AGREE 1|0`,
`MOVE from to`, `NAME name` (the only thing that doesn't need agreement), `NEXT` (between puzzles), `LOBBY`
(rematch, from the end screen), `HERE` (left the end screen after the other player went to the lobby).

Phases: `LOBBY -> COUNTDOWN -> PLAY -> RESULT -> ... -> OVER`. Each list entry is played twice, once with each
player attacking; who attacks first is random. X/O is drawn per minigame (if only one side has puzzles of that
length, the attacker gets it: 11 moves on 4x4, 12 on 5x5). The match ends early when the trailing player can't
catch up (by points).

List syntax: `1, 2, #3` (a plain number is a 4x4 length 1-11, `#n` a 5x5 one 1-12). Internally an entry is the
length, plus `Duel.FIVE` (100) for 5x5; use `isFive`, `lengthOf`, `sizeOf`, `entryText`.

### Adding a duel setting (checklist)

1. `Duel.State`: a field with a sensible default; add it to `encode()` and `decode()`.
2. `Match.settingsKey()`: include it (so changing it cancels agreements).
3. `Match.set()`: a `case` that validates and stores it.
4. Use it in the rules (`nextMinigame`, `move`, `tick`, `endMinigame`...).
5. `DuelScreen`: a control on the lobby or `buildAdvanced()` that sends `intent("SET", key, value)` unless
   `updating`; set the control from `st` in `showLobby()` (inside `updating = true`); mention it in
   `advancedSummaryText()` if it isn't the default.
6. Add it to `DuelDefaults.Preset` (field, `fromState`, `toSettings`, `describe`, the file's `format`/`parse`) and
   to the default editor in `DuelScreen.buildDefaultEditor()` / `openEditor()` / `editedPreset()`.
7. Bump `Duel.PROTOCOL`. Update this file and `tests/OptCheck.java`.

Current settings: time and increment per player, puzzle list, points per entry, penalty per player, between-minigames
mode and timer, how a minigame ends, attacker/defender bonus time and increment, defender engine, symbols display,
skip puzzles with only one safe first move (`noForced`: `pickPuzzle` redraws a puzzle when
`Rules.safeFirstMoves` < 2; the Puzzles screens have the same checkbox, `PuzzleScreen.skipForcedBox`, i.e. every first move but one lets the defender make three at once; at every length,
4x4 and 5x5, at least 9 puzzles qualify, 30-60% are redrawn), play every minigame (`playAll`: no early finish once the match is decided; normally `Match.decided()` ends it as
soon as the player behind can't win or draw, counting the points of each minigame they still attack).
"How a minigame ends" is one dropdown covering two State flags, `toEnd` (played to the end) and `noLimit` (no move
limit): its index is `(toEnd ? 2 : 0) + (noLimit ? 1 : 0)`, sent as the `endmode` intent. The older `toend` and
`nolimit` intents still work (the tests use them).

### Humanlike computer

`Humanlike.choose(rules, pos, rnd)` only ever picks among the best moves with perfect play (fastest win, else
draw, else slowest loss), so the result never changes. Losing: lowest score, where score = 2 per attacker reply that
keeps their fastest win and makes a visible threat + 1 per quiet one, minus 1 if our move makes our own threat;
ties: block their two in a row, then nearest to their pieces, then random. Winning: fewest "safe" replies (after
which we can't make three at once), ties: most fastest-winning moves left against their best defence, then random.
Drawn: random. The "Computer plays like a person" box (Play and both Puzzles screens, one shared setting,
`GameGUI.humanlike`, default on; the duel's test robot follows it too) switches it; off = any best move at random (the old behaviour). The Analyzer's
"Why this move" tab shows the numbers (`AnalyzerScreen.whyText`); "Show the rules" explains them in words.

### Saving duels (for studying how people play)

`DuelLog` writes `duel-logs/<date>_<host>-vs-<guest>.jsonl` when the project folder has a `duel-logs` folder (the
system property `threeinarow.duellogs` points elsewhere). The folder is in .gitignore, so only the owner's computer
saves. Robot matches aren't saved. Each player's client tells the host whether it saves (`SAVING` intent,
`State.saving`), and the lobby says who does. A minigame is written when it ends, from its `Result`, which carries
every move with its think time and clock (`Result.times` / `clocks`, `State.lastMoveMs` / `moveCount`). Lines:
`match` (settings), `minigame`, `move` (position before, move, role, player, think time, clock, moves left, whether
the defender saw the engine, its value and the best value), `result`, `end`.

### Playing over the internet

Duels connect directly (TCP 47474), so players on different networks use Tailscale: the start screen's "How to play
online..." button shows the steps (`DuelScreen.ONLINE_HELP`), and the host's lobby shows its Tailscale address
(100.64.0.0/10, `Duel.isTailscale`) as the one to type in "Join by address". UDP discovery doesn't cross Tailscale.
The host's address line is looked up again every 2 seconds while in the lobby (`recheckAddresses`, off the Swing
thread), so it says when the host is offline and fills itself in when they're back online or Tailscale connects.

### My defaults

`DuelDefaults.java` keeps a player's saved settings in `~/.three-in-a-row/duel-defaults.txt` (plain text, one
`[name]` block per default; the system property `threeinarow.defaults` points it elsewhere, which the tests use).
Per-player settings are stored as **my** (the player who made the default) and **opp** (their opponent), never
host/guest; `Preset.toSettings(me)` maps them onto the seat the owner is in, and "symbols" is stored as
drawn / me X / me O. The screens (`DuelScreen`: `buildDefaults`, `buildDefaultEditor`) open from the start screen or
the lobby; from a lobby each default has "Use in this lobby", which sends one `LOAD` intent with every setting.
The host applies it all-or-nothing (`Match.load`) and always resets both agreements, even if nothing changed.


All screens use the same text format (`Exports.java`). Positions are written **as shown** (after any symbol
display swap), with the side to move as shown; import swaps X and O underneath if the parity disagrees. Puzzle
exports can include the moves and wrong tries; Analyzer exports the whole move tree (`(` = alternative move,
`*` = position on screen); games and duel minigames are straight lines; a duel match holds one block per minigame
("Minigame N ...") and import asks which one to open in the Analyzer.

## Tests (`tests/`)

Run from the project folder after compiling the game into `out`:

```
javac -cp out -d out tests/*.java
solver/solve 4 4 - wins=/tmp/w44.bin                         # compact 4x4 file used by GuiTest
xvfb-run -a java -cp out GuiTest /tmp/w44.bin                 # on Linux; on a Mac, just: java -cp out GuiTest ...
java -cp out ExportTest
java -cp out DuelCheck solved_5x5_6_wins4.bin
java -cp out OptCheck solved_5x5_6_wins4.bin
java -cp out Compact44Check /tmp/w44.bin                     # compact reader vs the 4x4 table, every position
xvfb-run -a java -cp out DefaultsCheck                     # on a Mac: java -cp out DefaultsCheck
```

- `GuiTest`: builds the real screens off-screen and drives them: puzzles of every length solved with best moves,
  Previous/Next, hidden length, Open in Analyzer, placing pieces with the side to move against the parity,
  impossible positions, Practice as puzzle; on 4x4 and through the 5x5 reader on the 4x4 compact file. Saves
  screenshots in /tmp/gt.
- `ExportTest`: export -> import round trips for puzzles (incl. swapped display), Analyzer trees, 4x4 games; bad
  files are refused.
- `Compact44Check`: the compact reader (`Rules.Five`) on a 4x4 file from `solve.c` agrees with the 4x4 table on all
  900,900 positions (works for `min=3` and `min=4` files).
- `FiveCompare old.bin new.bin`: two 5x5 compact files give the same value for every position (used to check the
  `min=4` file against the old `min=3` one; about 2 minutes, needs `-Xmx2g`).
- `AddressCheck`: the host's address line (opens a real host): addresses shown, offline notice, and the address
  coming back by itself.
- `SkipForcedCheck`: the Puzzles screens' "Skip puzzles with only one safe first move" box, 4x4 and 5x5, every length.
- `HumanCheck`: the humanlike pick is always a best move (thousands of 4x4 and 5x5 positions), with timings and
  printed examples of losing and winning choices.
- `DuelLogCheck`: duel saving: a match fed through the logger; one line per move, think times, values, results.
- `DuelCheck`: duel referee with mixed 4x4/5x5 lists (every length, puzzle validity, state encoding, missing 5x5
  file).
- `DefaultsCheck`: My defaults: the file round trip; loading from the host's and the guest's seat (your/opponent
  settings land on the right player, symbols too); agreement reset; a bad default changes nothing; the screens
  (make, duplicate name refused, points checked, Use in this lobby, save the lobby's settings, delete). Uses a
  temporary defaults file, never your real one. Screenshots in /tmp/gt.
- `OptCheck`: bonus time/increment, no move limit, played to the end, rematch "still on the end screen" tracking
  (shown as highlighted notices on both screens, not sounds).

The owner asked that duels not be playtested by having two processes play full matches; these are unit checks of
the referee in one process.
