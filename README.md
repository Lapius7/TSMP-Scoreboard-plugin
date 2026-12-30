<div align="center">

<p align="center"><b>English</b> | <a href="README.ja.md">日本語</a></p>

<h1 align="center">TSMP-Scoreboard</h1>

<h3 align="center">Rankings, zones, projects and an undo log for building and mining servers.</h3>

<p align="center">A Paper 26.3 plugin that counts blocks placed, mined and levelled in its own SQLite database. It shows rankings, per-zone progress, and can roll back changes. Built for the Tech SMP.</p>

<p align="center">
  <a href="https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases"><img alt="Release" src="https://img.shields.io/github/v/release/Lapius7/TSMP-Scoreboard-plugin?label=release&style=flat-square&color=e8833a&logo=github"></a>
  <img alt="Paper 26.3" src="https://img.shields.io/badge/Paper-26.3-62b47a?style=flat-square">
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-ed8b00?style=flat-square&logo=openjdk&logoColor=white">
  <a href="https://github.com/Lapius7/TSMP-Scoreboard-plugin/stargazers"><img alt="Stars" src="https://img.shields.io/github/stars/Lapius7/TSMP-Scoreboard-plugin?style=flat-square&color=e3b341&logo=github"></a>
  <a href="https://github.com/Lapius7/TSMP-Scoreboard-plugin/commits/main"><img alt="Last commit" src="https://img.shields.io/github/last-commit/Lapius7/TSMP-Scoreboard-plugin?style=flat-square&color=3b82f6"></a>
</p>

<p align="center">
  <a href="#quick-start">Quick start</a> ·
  <a href="#commands">Commands</a> ·
  <a href="#placeholders">Placeholders</a> ·
  <a href="#configuration">Configuration</a> ·
  <a href="#testing">Testing</a> ·
  <a href="#notes">Notes</a>
</p>

</div>

---

TSMP-Scoreboard counts the blocks players place, break and level, per player, per block type, per zone and per project. Everything is stored in the plugin's own SQLite file; it does not read any other plugin's data. Commands, messages and display all live in this plugin, and every message can be edited in `lang.yml` (Japanese by default).

## Features

- **Rankings**: totals for placed, mined and levelled blocks, and per block type (`/tsmp top`, `/tsmp block`).
- **Zones**: named box-shaped regions made with a wand (a stick) or coordinates. Each zone counts placed, broken and levelled blocks. A zone has a type (all, build, level, mine) that decides which actions count.
- **Progress**: the sidebar and HUD show a zone's progress in % and the blocks left. A sidebar item follows its own kind: `project.<name>.break` counts broken blocks against the range volume.
- **Projects**: timed periods (start, end, reset) that own their ranges. Add one or more boxes to a project with `/tsmp project area` (they are managed together as numbered ranges, not as separate named areas), and only blocks inside those ranges count (a block inside several ranges still counts once). Each player's contribution is kept as blocks placed, blocks broken and active time. A project with no range counts nothing, so a forgotten setup never counts the whole server by accident; whole-server counting needs `--all`.
- **Undo log**: who changed which block, when and where, recorded to SQLite asynchronously. Search by zone, player and time, then roll back with confirmation (admins only, with a per-run limit).
- **Broadcast sidebar**: an admin can put one ranking on everyone's sidebar, including players who join later (`/tsmp sidebar all`). Personal settings are never overwritten, and they come back when the broadcast ends.
- **Personal views**: a session summary by block type, a private sidebar, and a boss bar or action bar that shows the block in your hand and how much is left in the zone. Each is a per-player toggle.
- **Multi-item displays**: the sidebar, boards and HUD can show several items at once (`level,mined,block.STONE`), with your own labels (`iron=block.IRON_ORE`) and block filters such as `project.<name>.break.IRON_ORE`. Change them in place with `edit`; no need to recreate anything.
- **Ranking boards**: `TextDisplay` boards placed in the world, with per-board title, rows, layout, refresh interval, size and background. They update only while their chunk is loaded.
- **Chat UI**: usage errors show one clickable line per available subcommand with live examples, `/tsmp help` is grouped, paged and hides what you may not use, lists are tables with clickable names, and dangerous steps show `[confirm]` / `[cancel]` buttons. Colors and text come from `lang.yml`; the console gets plain text.
- **PlaceholderAPI**: `%tsmp_...%` placeholders (optional dependency).
- **Tab completion** that follows the command position: it offers existing projects, range numbers, zones, boards, every placeable block (after `block.`, `placed.` and `project|zone.<name>.break|place.`, even blocks with no record yet), item numbers for `edit remove|move|label`, specs and players, checks permissions per position, and matches prefixes first, then substrings. Nothing is cached.
- **Helpful errors**: a spec that points at a missing project or zone says so and how to create it; a bad kind lists the valid ones; examples use specs that exist right now.
- **CSV export** of rankings.
- **Anti-abuse**: place-then-break and break-then-place on the same block within a short window is removed from the count. Pistons, TNT, creative mode and `/fill` can each be counted or not.
- **Wand preview**: while you hold the wand, your selection is outlined with particles that only you can see. The wand is only for selecting: it vanishes when dropped and cannot be crafted with, stored in containers or put in item frames.
- **Light on the server**: no database access on the main thread. Counts are buffered in memory and written in batches; zones are looked up through a chunk index of AABBs.

## Quick start

You need Paper 26.3 and Java 25. PlaceholderAPI is optional and only needed for the placeholders.

1. Download `tsmp-scoreboard-0.9.0.jar` from the [Releases](https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases) page and put it in `plugins/`.
2. Restart the server. `config.yml`, `lang.yml` and `tsmp.db` are created in `plugins/TSMP-Scoreboard/`.
3. Create a project: `/tsmp project create <name>`.
4. Give it a range: select two corners with `/tsmp wand` (left-click one corner, right-click the opposite one) (the selection is outlined with particles that only you can see) and run `/tsmp project area <name> add`, or pass coordinates: `/tsmp project area <name> add <world|all> x1 y1 z1 x2 y2 z2`.
5. Start counting: `/tsmp project start <name>`. `start` only works on a created project that has a range (`--all` counts everywhere).
6. Show it: `/tsmp board create <id> project.<name>.place,project.<name>.break`, or `/tsmp sidebar project.<name>.place` for yourself.

Upgrading from 0.7.0: the database is migrated automatically (schema 5, which adds a table for `/tsmp import`). 0.7.0 cannot open a migrated database, so copy `tsmp.db` first if you want to be able to go back. `lang.yml` is replaced by the new defaults and the old file is kept as `lang.yml.old`; copy your edits back by hand. The `time` item is now shown as `12h 34m`.

Upgrading from 0.4.0 needs nothing: there is no schema change, and the board `table` layout only changes how it is drawn. Counts per block inside a project or zone (`project.<name>.break.IRON_ORE`) are recorded from 0.4.0 on; anything played before 0.4.0 counts from 0 for those items.

Upgrading from 0.4.x: no database change. `lang.yml` is replaced by the 0.5.0 defaults (it gains the `vars` texts) and the old file is kept as `lang.yml.old`; copy your edits back by hand.

Upgrading from 0.3.0: the database is migrated automatically (schema 4: boards get title, layout, interval, size and background columns; existing boards and projects keep working, and running projects keep counting). `project start <name>` no longer creates a missing project; use `project create` first. `lang.yml` is replaced by the 0.4.0 defaults and the old file is kept as `lang.yml.old`.

Upgrading from 0.1.0 is automatic. A project that was tied to an area keeps that zone as its range, and a project that covered everything keeps counting everything. From 0.3.0 the `area` command and `area.<name>.<kind>` specs are now `zone`, and `a:` in `log` filters and `area:` in `sidebar all` are now `z:` and `zone:`; the old names are gone. The permission `tsmp.area` is unchanged. An older `lang.yml` is renamed to `lang.yml.old` and replaced by the new defaults, so copy your edits back by hand. Take a copy of `tsmp.db` first if you want to be able to go back.

> [!NOTE]
> Everything was tested on a Paper 26.3 server with a test plugin that fires real block events through simulated players (see [Testing](#testing)). The sidebar and item completion of 0.9.0 were also checked on the official 26.3 client. The HUD was checked as text only.

## Commands

`/tsmp` (alias `/tsmpscore`). `/tsmp help [page]` lists the commands you may use, `/tsmp help <command>` shows one in detail, and a wrong or missing argument prints the usage for the subcommands you may use, with clickable lines. Dangerous operations need `confirm` (chat shows `[confirm]` / `[cancel]` buttons). `<>` is required and `[]` is optional.

| Command | Permission | What it does |
|---|---|---|
| `/tsmp me [player]` | `tsmp.use` (everyone) | Your totals, or another player's |
| `/tsmp top <metric> [page]` | `tsmp.use` | Ranking by item (`mined`, `placed`, `level`, `move`, `time`, `playtime`, `ping`, `kills`, `deaths`, `health`, `block.STONE`, `placed.STONE`, `zone.<name>.<kind>`, `project.<name>.<kind>`) |
| `/tsmp block <block>` | `tsmp.use` | Ranking for one block type |
| `/tsmp session [reset]` | `tsmp.use` | This session's work by block type (shown only to you) |
| `/tsmp sidebar [off\|session\|<metric,metric...>]` | `tsmp.use` | Toggle your private sidebar; `<metric,metric...>` is comma-separated (`level,mined`, `playtime,ping`) |
| `/tsmp sidebar edit <op> [value]` | `tsmp.use` | Change your sidebar in place: `items`, `add`, `remove`, `move`, `label`, `title`, `rows`, `mode` (`self` = my value and rank per item, `rank` = a top list per item) |
| `/tsmp sidebar all <metric,metric...> [title] [world:<name>] [zone:<name>] [rows:<n>] [mode:<mode>]` / `sidebar all edit <op>` / `sidebar all off` | `tsmp.sidebar.all` (OP) | Show rankings on everyone's sidebar, change them in place, or stop |
| `/tsmp hud [off\|actionbar\|bossbar]` | `tsmp.use` | Held block count and remaining amount in the zone |
| `/tsmp hud edit <op>` / `hud edit reset` | `tsmp.use` | Show several items on the HUD (`items`, `add`, `remove`, `move`, `label`) |
| `/tsmp zone list\|types\|info\|progress\|stats\|top\|inside <name>` | `tsmp.use` | Look at zones |
| `/tsmp zone create\|redefine\|type\|tp\|reset\|delete <name>` | `tsmp.area` (OP) | Manage zones (`pos1` / `pos2` / `wand` for selection) |
| `/tsmp project list\|info\|top\|report [name]` | `tsmp.use` | Look at projects |
| `/tsmp project create <name>` | `tsmp.project` (OP) | Create a project. It does not count yet |
| `/tsmp project start <name> [zone\|--all]` | `tsmp.project` (OP) | Start counting a created project that has a range, or restart an ended one. A missing project is an error with a hint; `zone` links an existing zone, `--all` counts everywhere |
| `/tsmp project area <name> list\|add\|link\|remove\|all` | `tsmp.project` (OP) | Manage a project's ranges: `add` a box (wand or coordinates), `link` a zone, `remove <number> confirm`, `all on\|off` |
| `/tsmp project end\|reset\|delete <name>` | `tsmp.project` (OP) | End, reset or delete a project (`reset`, `delete` need `confirm`) |
| `/tsmp log lookup [p:<name>] [z:<zone>] [t:<1h>] [r:<radius>]` | `tsmp.log` (OP) | Search the block log |
| `/tsmp log rollback <same filters>` then `/tsmp log confirm` | `tsmp.rollback` (OP) | Roll back changes (30 second confirmation, `/tsmp log cancel` to abort) |
| `/tsmp board list\|info <name>` | `tsmp.use` | List boards, or show one board's settings |
| `/tsmp board create <name> <metric,metric...> [rows]` | `tsmp.board` (OP) | Create a board at your position; `<metric,metric...>` is comma-separated |
| `/tsmp board edit <name> <op> [value]` | `tsmp.board` (OP) | Change a board in place: `items`, `add`, `remove`, `move`, `label`, `title`, `rows`, `mode` (`rank` / `table`), `interval`, `scale`, `bg`, `here` |
| `/tsmp board clone <name> <new>` / `remove <name>` / `move <name>` / `refresh` | `tsmp.board` (OP) | Duplicate, delete (with confirmation), move to you, redraw |
| `/tsmp vars [player] [filter] [page]` (alias `placeholders`) | `tsmp.use`; other players: `tsmp.vars.others` (OP) | List the `%tsmp_…%` variables with description and current value, grouped (basic, per block, zones, projects, rank, totals, session). The filter is a group name, a partial name, a zone or project name, or a `*` pattern such as `block.*` (which also shows zero-valued blocks). Click a name to put it in the chat box; hover shows where it works. `vars <name>` shows one variable (description, top 3, PAPI form, command examples) |
| `/tsmp vars export [player]` | `tsmp.export` (OP) | Write the variable list as CSV |
| `/tsmp export [item\|all]` | `tsmp.export` (OP) | Write CSV files to `plugins/TSMP-Scoreboard/exports/` |
| `/tsmp import <plan\|vanilla\|confirm\|cancel\|undo\|status>` | `tsmp.import` (OP) | Import past data (preview, backup, undo) |
| `/tsmp reload` / `/tsmp status` | `tsmp.reload` (OP) | Reload config and lang; show internal status |

`tsmp.admin` is a parent permission that includes all the OP-level nodes above. Tab completion only offers what the sender may use.

### Menu and plain names

`/tsmp` with no arguments opens a clickable menu that reaches every feature (admin entries only if you may use them). `/tsmp sidebar`, `top`, `hud`, `zone`, `board` and `project` with no arguments open their own menu or step-by-step guide instead of an error; `/tsmp admin` lists the admin tools. An unknown subcommand suggests the closest one. Every command name from 0.6.x still works.

Items accept plain names as well as the old words: `掘った数`/`mined`, `置いた数`/`placed`, `整地数`/`level`, `移動距離`/`move`, `活動時間`/`time`, `ピストン`/`piston`, `プレイ時間`/`playtime`, `キル数`/`kills`, `死亡数`/`deaths`, `体力`/`health`; `sidebar 消す`/`今回` equal `off`/`session`. `top <block>` (for example `top STONE`) ranks one block type.

### What is recorded

Global records (`mined`, `placed`, `level`, `move`, `time`, `piston`) accumulate from the moment 0.7.0 starts and are not restarted when a sidebar is shown. Projects and zones record from their own start.

- **`time` (active time)**: one second is added for each second a player is online and active. Active means a block placed or broken, a block-to-block move, or a chat message within `project.idle-seconds` (default 120); standing still or AFK stops it. It is also added to the zones and running projects the player is in.
- **`playtime`**: total time online, AFK included. `playtime:today` is today's share, `playtime:active` is the same as `time`, and `playtime:session` is the time since joining.
- **`kills`, `deaths`**: mobs and players killed, and times died.
- **`ping`, `health`**: the current latency and health. They are not stored, and only online players are ranked. Ping is sorted from the lowest and colored as low, medium or high.
- Totals for `playtime`, `kills` and `deaths` start from the game's own statistics on the first run. `playtime:today` counts from installation.
- These five items (`playtime`, `ping`, `kills`, `deaths`, `health`) are server-wide only, not per zone or project.
- **`move` (distance)**: blocks walked, run, swum or flown, summed by the horizontal and vertical distance of each move. Vehicles (boats, minecarts, horses), teleports, world changes, creative mode (unless `count.creative`) and jumps over 10 blocks per event are not counted. Fractions are carried over, so slow walking is not lost.
- **`piston`**: blocks moved by pistons, kept as its own item (needs `count.piston`). It used to be called `move`.
- A sidebar item with no value yet shows `You 0 (starts now)`; "no record" appears only when there really is no target (project not started, ended, no range, deleted).

### Projects and ranges

A project is the parent; its **ranges** are the boxes it counts in. Ranges have no names: `project area <name> list` shows them as `1.`, `2.`, … with their sizes, and `add` reports the count and total size ("2 ranges, 18,000 blocks"). `remove <number> confirm` deletes one, and the numbers after it move up. Ranges are not zones, so they never appear in `/tsmp zone` or in `zone.<name>.<kind>` specs; use `project.<name>.<kind>` for a project's totals. `project area link <zone>` adds an existing zone as one of the ranges; deleting that zone detaches it.

- Ranges inside one project must not overlap, and a block in several ranges counts once.
- An ended project cannot be edited; start it again to resume.
- `project start`, `project area`, `reset`, `delete` and range removal print the usage with an example when an argument is wrong or missing, and complete project names, range numbers and zone names.
- Specs keep their form: `project.<name>.place`, `zone.<name>.break`, and so on.

### Multiple items and `edit`

Separate items with a comma: `/tsmp board create hall level,mined,block.IRON_ORE`, `/tsmp sidebar level,mined`, `/tsmp sidebar all level,mined`. The limit is `display.max-items` (default 5, at most 8). A label goes before `=`: `iron=block.IRON_ORE`. A block filter adds the block name as the last part: `project.<name>.break.IRON_ORE`, `zone.<name>.place.STONE`.

- **Boards**: `rank` stacks one ranking per item; `table` shows one row per player with the items side by side, sorted by the first item. One item behaves as before.
- **Sidebar**: `self` (default for several items) shows your value and rank for each item; `rank` shows a top list per item. A single item is a plain ranking, as before.
- **HUD**: shows your value for each item.
- `edit` operations: `items <a,b>`, `add <metric>`, `remove <number|label|metric>`, `move <metric> <position>`, `label <number> <label|reset>`, `title <text|reset>`, `rows <n>`, `mode <mode>`; boards also take `interval <seconds>`, `scale <n>`, `bg <0-255>` and `here`. Changes apply at once and are saved. The last item cannot be removed.

### Broadcast sidebar

`/tsmp sidebar all <metric,metric...> [title] [world:<name>] [zone:<name>] [rows:<n>] [mode:<mode>]` shows rankings on every player's sidebar, and players who join later get it too. `/tsmp sidebar all off` ends it. A second `sidebar all` replaces the first.

- A player's own setting is not changed. While the broadcast is on, `/tsmp sidebar off` hides only the broadcast for that player; when it ends, their own sidebar returns.
- `sidebar.all.persist` (default on) keeps it across restarts, `sidebar.all.allow-personal-hide` (default on) lets players hide it for themselves, and `sidebar.all.announce` (default on) tells everyone who started or stopped it.
- `/tsmp sidebar all edit <op>` changes the running broadcast without restarting it.

### Zone types

| Type | Counts | Progress is measured by |
|---|---|---|
| `all` | place, break, level, move | blocks placed |
| `build` | place, break | blocks placed |
| `level` | break, level | blocks levelled |
| `mine` | break | blocks broken |

The types are defined under `area-types` in `config.yml` (the key keeps its old name), so you can change or add your own.

### Importing past data

`/tsmp import plan|vanilla` (permission `tsmp.import`, OP) brings in records from before TSMP existed.

| Source | Becomes | Notes |
|---|---|---|
| `plan` (`plugins/Plan/database.db`) | Active time | Session length minus AFK time, summed per player. `--before yyyy-MM-dd` keeps only sessions that ended earlier. The current TSMP value is still subtracted, so less is added if TSMP has already counted later activity. |
| `vanilla` (`<world>/players/stats/*.json`) | Mined (per block and total), leveling, moved | `minecraft:mined`; walk, sprint, crouch, swim, fly and elytra distance in metres (no vehicles). |

Not importable: Plan kills and deaths, vanilla play time (it includes idle time), and vanilla placed/piston counts (the vanilla stats have no placed-block count). Nothing is imported into zones or projects, because the old data has no positions.

1. `/tsmp import plan` prints a preview (kinds, players, amounts). Nothing changes yet.
2. `/tsmp import confirm` (or the [Confirm] button, within 120 s) backs up the database to `plugins/TSMP-Scoreboard/backups/` with `VACUUM INTO` and then adds the amounts.
3. Only the shortfall is added (source value minus what TSMP already counted), so periods TSMP already recorded are not counted twice. Each source can be imported once; it is recorded in the `imports` table.
4. `/tsmp import status` lists what was imported, and `/tsmp import undo plan|vanilla` subtracts exactly what that import added. Imported amounts live in `imports`, separate from the block log and from rollback.

### Rollback

- Rolls back newest first, and only changes a block that still matches what the log recorded, so later edits by other players are left alone.
- Needs `tsmp.rollback`, a confirmation within 30 seconds, and refuses runs above `rollback.max-blocks` (default 20000). Restores `blocks-per-tick` (default 500) blocks per tick.
- **Block entity contents (chests, signs, banners and so on) are not restored.** Only the block type and its block data are.

## Placeholders

Requires PlaceholderAPI. Identifier: `tsmp`. `<spec>` is the same item text as in `/tsmp top`.

| Placeholder | Value |
|---|---|
| `%tsmp_<spec>%` | The player's value for the item, such as `%tsmp_mined%`, `%tsmp_block.STONE%` or `%tsmp_playtime_today%` |
| `%tsmp_rank_<spec>%` | The player's rank (`-` if none) |
| `%tsmp_top_name_<n>_<spec>%` / `%tsmp_top_value_<n>_<spec>%` | Name and value at rank `n` |
| `%tsmp_label_<spec>%` | Display name of the item |
| `%tsmp_progress_<zone>%` / `remaining_<zone>` | Progress in %, blocks left |
| `%tsmp_zone%` / `%tsmp_zone_type%` / `%tsmp_project%` | Zone the player stands in, its type, active project |
| `%tsmp_total_<spec>%` | Server-wide total of the item |
| `%tsmp_session_break%` / `%tsmp_session_place%` | This session's totals |

## Configuration

`plugins/TSMP-Scoreboard/config.yml`. Run `/tsmp reload` after changes (the database file name is read only at startup).

| Key | Default | Meaning |
|---|---|---|
| `flush-seconds` | `10` | How often counts are written to SQLite (asynchronous) |
| `count.creative` | `false` | Count creative mode |
| `count.explosion` | `false` | Count TNT breaks for the player who lit it (the log always records them) |
| `count.piston` | `false` | Count blocks moved by pistons as `move` for the nearest player |
| `count.commands` | `false` | Estimate `/fill` and `/setblock` volume (other plugins' commands are not covered) |
| `anti-abuse.undo-window-seconds` | `10` | Opposite action on the same block within this time cancels both. `0` turns it off |
| `leveling.blocks` | stone, dirt, sand… | Broken blocks that also count as levelling |
| `ignore-blocks` / `ignore-worlds` | fire, light… / empty | Not counted and not logged |
| `area-types.*` | all, build, level, mine | What each zone type counts |
| `sidebar.all.persist` / `allow-personal-hide` / `announce` | `true` / `true` / `true` | Broadcast sidebar: survive restarts, let players hide it, announce start and stop |
| `project.idle-seconds` | `120` | Gaps longer than this are not counted as active time |
| `ping.interval-seconds` | `3` | How often ping is read (seconds) |
| `ping.good-below` / `ping.bad-from` | `80` / `180` | Green below the first, red from the second, yellow between |
| `log.retention-days` / `log.max-rows` | `14` / `2000000` | How long and how much the block log keeps |
| `rollback.max-blocks` / `blocks-per-tick` | `20000` / `500` | Limit per rollback and speed |
| `boards.interval-seconds` | `5` | Default board refresh interval (only loaded chunks); a board can override it with `edit interval` |
| `display.max-items` | `5` | Most items one sidebar, board or HUD may show (1–8) |
| `hud.default` / `sidebar.default` | `off` | Default for new players |

## Testing

A test plugin (not part of this repository) was loaded on a separate Paper 26.3 server. It simulates players with proxy objects, runs `/tsmp` through the real command executor and tab completer, and fires real `BlockPlaceEvent` events against real blocks. The 0.5.0 runs passed 424 checks (396 + 15 + 6 + 7 over four server starts), including `/tsmp vars` (listing, permissions, filters, detail, CSV, tab completion, values matching PlaceholderAPI), including counts per block inside project and zone ranges (in-range versus outside, `place` versus `break`, against the global count) and the table alignment, and a separate upgrade run from the real 0.3.0 jar (a board, a persisted `sidebar all`, a personal sidebar and a HUD, then 0.4.0 swapped in) passed 13 of 14 checks; the one miss was a wrong expected message, not a failure of the edit. They cover creating and starting projects separately, multi-item boards, sidebars and HUDs with `edit`, block filters, the usage and help screens for every command (including what a player without permission can see), persistence of edited boards across a restart, the upgrade from a 0.1.0 database (including a project tied to an area, one that covered everything, and an ended one), the project and range flow with confirmations and error messages, counting inside and outside ranges, tab completion at every position for admins, normal players and players with no permission, the spec error messages across all spec-taking commands, and the broadcast sidebar (join, personal override and hide, replace, stop, world and area filters, restart persistence, and the `persist` and `allow-personal-hide` switches), and a 0.1.0 `lang.yml` carried over unchanged (the removed ETA text falls back to the default). An older 0.1.0 suite of 93 checks covered counting, anti-abuse, areas, the log and rollback, boards and the HUD text.

For 0.6.0 the changes were checked by hand on the same test server (the 0.5.0 suite was not re-run): all-block completion (50 results in about 4 ms; `project.<name>.break.D` offers DIRT), the new `edit` completions, the destructive-command confirmations, and the progress fix (reproduced on the 0.5.0 jar, fixed on 0.6.0, and still correct after a restart).

**Not verified**:

- The wand's particle outline and its restrictions (drop, containers, crafting) were built but never run: the simulated players cannot see particles or move items.
- Rendering of the boss bar, action bar and boards, and chat and wand clicks, on a real client. These were checked only as the text the plugin builds. The sidebar and item completion were checked on the official 26.3 client in 0.9.0.
- Board columns: `TextDisplay` uses a proportional font, so columns cannot be exact. The `table` layout pads the name (left) and each value (right) with spaces sized from the default font's character widths, which lines columns up to within a few pixels; names with unusual characters or a resource pack that changes the font can still shift them. Your own values as one row per item exist in the sidebar (`self`).
- Piston counting.
- The start and stop announcement (`sidebar.all.announce`). The simulated players are not on the server's online list, so nobody received it in the test.
- Behaviour with many real players at once.

## Notes

- Counts are the plugin's own records. The game's built-in statistics are used only for the first values of `playtime`, `kills` and `deaths`, and by `/tsmp import`.
- For Bedrock players joining through Geyser, ping can read lower than it really is while Geyser's `forward-player-ping` is `false`.
- Counting starts when the plugin is installed. To add earlier activity, use `/tsmp import`.
- The block log can grow large. Set `log.retention-days` and `log.max-rows` to fit your disk.
