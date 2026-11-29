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
- **Progress**: the sidebar and HUD show a zone's progress in % and the blocks left.
- **Projects**: timed periods (start, end, reset) that own their ranges. Add one or more boxes to a project with `/tsmp project area` (they are managed together as numbered ranges, not as separate named areas), and only blocks inside those ranges count (a block inside several ranges still counts once). Each player's contribution is kept as blocks placed, blocks broken and active time. A project with no range counts nothing, so a forgotten setup never counts the whole server by accident; whole-server counting needs `--all`.
- **Undo log**: who changed which block, when and where, recorded to SQLite asynchronously. Search by zone, player and time, then roll back with confirmation (admins only, with a per-run limit).
- **Broadcast sidebar**: an admin can put one ranking on everyone's sidebar, including players who join later (`/tsmp sidebar all`). Personal settings are never overwritten, and they come back when the broadcast ends.
- **Personal views**: a session summary by block type, a private sidebar, and a boss bar or action bar that shows the block in your hand and how much is left in the zone. Each is a per-player toggle.
- **Ranking boards**: `TextDisplay` boards placed in the world. They update only while their chunk is loaded.
- **PlaceholderAPI**: `%tsmp_...%` placeholders (optional dependency).
- **Tab completion** that follows the command position: it offers existing projects, range numbers, zones, boards, blocks, specs and players, checks permissions per position, and matches prefixes first, then substrings. Nothing is cached.
- **Helpful errors**: a spec that points at a missing project or zone says so and how to create it; a bad kind lists the valid ones; examples use specs that exist right now.
- **CSV export** of rankings.
- **Anti-abuse**: place-then-break and break-then-place on the same block within a short window is removed from the count. Pistons, TNT, creative mode and `/fill` can each be counted or not.
- **Wand preview**: while you hold the wand, your selection is outlined with particles that only you can see. The wand is only for selecting: it vanishes when dropped and cannot be crafted with, stored in containers or put in item frames.
- **Light on the server**: no database access on the main thread. Counts are buffered in memory and written in batches; zones are looked up through a chunk index of AABBs.

## Quick start

You need Paper 26.3 and Java 25. PlaceholderAPI is optional and only needed for the placeholders.

1. Download `tsmp-scoreboard-0.3.0.jar` from the [Releases](https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases) page and put it in `plugins/`.
2. Restart the server. `config.yml`, `lang.yml` and `tsmp.db` are created in `plugins/TSMP-Scoreboard/`.
3. Start a project: `/tsmp project start <name>`.
4. Give it a range: select two corners with `/tsmp wand` (left-click one corner, right-click the opposite one) (the selection is outlined with particles that only you can see) and run `/tsmp project area <name> add`, or pass coordinates: `/tsmp project area <name> add <world|all> x1 y1 z1 x2 y2 z2`.
5. Show it: `/tsmp board create <id> project.<name>.place`, or `/tsmp sidebar project.<name>.place` for yourself.

Upgrading from 0.1.0 is automatic. A project that was tied to an area keeps that zone as its range, and a project that covered everything keeps counting everything. From 0.3.0 the `area` command and `area.<name>.<kind>` specs are now `zone`, and `a:` in `log` filters and `area:` in `sidebar all` are now `z:` and `zone:`; the old names are gone. The permission `tsmp.area` is unchanged. An older `lang.yml` is renamed to `lang.yml.old` and replaced by the new defaults, so copy your edits back by hand. Take a copy of `tsmp.db` first if you want to be able to go back.

> [!NOTE]
> Everything was tested on a Paper 26.3 server with a test plugin that fires real block events through simulated players (see [Testing](#testing)). The sidebar and HUD were built and checked as text, but they have not been looked at on a real client.

## Commands

`/tsmp` (alias `/tsmpscore`). `/tsmp help [page]` lists the commands you may use. Dangerous operations need `confirm`.

| Command | Permission | What it does |
|---|---|---|
| `/tsmp me [player]` | `tsmp.use` (everyone) | Your totals, or another player's |
| `/tsmp top <item> [page]` | `tsmp.use` | Ranking by item (`mined`, `placed`, `level`, `move`, `time`, `block.STONE`, `placed.STONE`, `zone.<name>.<kind>`, `project.<name>.<kind>`) |
| `/tsmp block <block>` | `tsmp.use` | Ranking for one block type |
| `/tsmp session [reset]` | `tsmp.use` | This session's work by block type (shown only to you) |
| `/tsmp sidebar [off\|session\|<item>]` | `tsmp.use` | Toggle your private sidebar |
| `/tsmp sidebar all <item> [title] [world:<name>] [zone:<name>] [rows:<n>]` / `sidebar all off` | `tsmp.sidebar.all` (OP) | Show one ranking on everyone's sidebar, or stop it |
| `/tsmp hud [off\|actionbar\|bossbar]` | `tsmp.use` | Held block count and remaining amount in the zone |
| `/tsmp zone list\|types\|info\|progress\|stats\|top\|inside <name>` | `tsmp.use` | Look at zones |
| `/tsmp zone create\|redefine\|type\|tp\|reset\|delete <name>` | `tsmp.area` (OP) | Manage zones (`pos1` / `pos2` / `wand` for selection) |
| `/tsmp project list\|info\|top\|report [name]` | `tsmp.use` | Look at projects |
| `/tsmp project start <name> [zone\|--all]` | `tsmp.project` (OP) | Start a project (or resume an ended one). Optionally link an existing zone, or `--all` to count everywhere |
| `/tsmp project area <name> list\|add\|link\|remove\|all` | `tsmp.project` (OP) | Manage a project's ranges: `add` a box (wand or coordinates), `link` a zone, `remove <number> confirm`, `all on\|off` |
| `/tsmp project end\|reset\|delete <name>` | `tsmp.project` (OP) | End, reset or delete a project (`reset`, `delete` need `confirm`) |
| `/tsmp log lookup [p:<name>] [z:<zone>] [t:<1h>] [r:<radius>]` | `tsmp.log` (OP) | Search the block log |
| `/tsmp log rollback <same filters>` then `/tsmp log confirm` | `tsmp.rollback` (OP) | Roll back changes (30 second confirmation, `/tsmp log cancel` to abort) |
| `/tsmp board list\|create\|remove\|move\|set\|refresh` | `tsmp.board` (OP) | Manage ranking boards |
| `/tsmp export [item\|all]` | `tsmp.export` (OP) | Write CSV files to `plugins/TSMP-Scoreboard/exports/` |
| `/tsmp reload` / `/tsmp status` | `tsmp.reload` (OP) | Reload config and lang; show internal status |

`tsmp.admin` is a parent permission that includes all the OP-level nodes above. Tab completion only offers what the sender may use.

### Projects and ranges

A project is the parent; its **ranges** are the boxes it counts in. Ranges have no names: `project area <name> list` shows them as `1.`, `2.`, … with their sizes, and `add` reports the count and total size ("2 ranges, 18,000 blocks"). `remove <number> confirm` deletes one, and the numbers after it move up. Ranges are not zones, so they never appear in `/tsmp zone` or in `zone.<name>.<kind>` specs; use `project.<name>.<kind>` for a project's totals. `project area link <zone>` adds an existing zone as one of the ranges; deleting that zone detaches it.

- Ranges inside one project must not overlap, and a block in several ranges counts once.
- An ended project cannot be edited; start it again to resume.
- `project start`, `project area`, `reset`, `delete` and range removal print the usage with an example when an argument is wrong or missing, and complete project names, range numbers and zone names.
- Specs keep their form: `project.<name>.place`, `zone.<name>.break`, and so on.

### Broadcast sidebar

`/tsmp sidebar all <item> [title] [world:<name>] [zone:<name>] [rows:<n>]` shows one ranking on every player's sidebar, and players who join later get it too. `/tsmp sidebar all off` ends it. A second `sidebar all` replaces the first.

- A player's own setting is not changed. While the broadcast is on, `/tsmp sidebar off` hides only the broadcast for that player; when it ends, their own sidebar returns.
- `sidebar.all.persist` (default on) keeps it across restarts, `sidebar.all.allow-personal-hide` (default on) lets players hide it for themselves, and `sidebar.all.announce` (default on) tells everyone who started or stopped it.
- `/tsmp board` is unchanged.

### Zone types

| Type | Counts | Progress is measured by |
|---|---|---|
| `all` | place, break, level, move | blocks placed |
| `build` | place, break | blocks placed |
| `level` | break, level | blocks levelled |
| `mine` | break | blocks broken |

The types are defined under `area-types` in `config.yml` (the key keeps its old name), so you can change or add your own.

### Rollback

- Rolls back newest first, and only changes a block that still matches what the log recorded, so later edits by other players are left alone.
- Needs `tsmp.rollback`, a confirmation within 30 seconds, and refuses runs above `rollback.max-blocks` (default 20000). Restores `blocks-per-tick` (default 500) blocks per tick.
- **Block entity contents (chests, signs, banners and so on) are not restored.** Only the block type and its block data are.

## Placeholders

Requires PlaceholderAPI. Identifier: `tsmp`. `<spec>` is the same item text as in `/tsmp top`.

| Placeholder | Value |
|---|---|
| `%tsmp_<spec>%` | The player's value for the item, such as `%tsmp_mined%` or `%tsmp_block.STONE%` |
| `%tsmp_rank_<spec>%` | The player's rank (`-` if none) |
| `%tsmp_top_name_<n>_<spec>%` / `%tsmp_top_value_<n>_<spec>%` | Name and value at rank `n` |
| `%tsmp_label_<spec>%` | Display name of the item |
| `%tsmp_progress_<zone>%` / `remaining_<zone>` | Progress in %, blocks left |
| `%tsmp_zone%` / `%tsmp_zone_type%` / `%tsmp_project%` | Zone the player stands in, its type, active project |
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
| `log.retention-days` / `log.max-rows` | `14` / `2000000` | How long and how much the block log keeps |
| `rollback.max-blocks` / `blocks-per-tick` | `20000` / `500` | Limit per rollback and speed |
| `boards.interval-seconds` | `5` | Board refresh interval (only loaded chunks) |
| `hud.default` / `sidebar.default` | `off` | Default for new players |

## Testing

A test plugin (not part of this repository) was loaded on a separate Paper 26.3 server. It simulates players with proxy objects, runs `/tsmp` through the real command executor and tab completer, and fires real `BlockPlaceEvent` events against real blocks. The 0.3.0 runs passed 239 checks (215 + 11 + 6 + 7 over four server starts). They cover the upgrade from a 0.1.0 database (including a project tied to an area, one that covered everything, and an ended one), the project and range flow with confirmations and error messages, counting inside and outside ranges, tab completion at every position for admins, normal players and players with no permission, the spec error messages across all spec-taking commands, and the broadcast sidebar (join, personal override and hide, replace, stop, world and area filters, restart persistence, and the `persist` and `allow-personal-hide` switches), and a 0.1.0 `lang.yml` carried over unchanged (the removed ETA text falls back to the default). An older 0.1.0 suite of 93 checks covered counting, anti-abuse, areas, the log and rollback, boards and the HUD text.

**Not verified**:

- The wand's particle outline and its restrictions (drop, containers, crafting) were built but never run: the simulated players cannot see particles or move items.
- Rendering on a real client (sidebar, boss bar, action bar, wand clicks). No client library supports 26.3 yet, so these were checked only as the text and scoreboard lines the plugin builds.
- Piston counting.
- The start and stop announcement (`sidebar.all.announce`). The simulated players are not on the server's online list, so nobody received it in the test.
- Behaviour with many real players at once.

## Notes

- Mined and placed counts are your own records; the game's built-in statistics are not used.
- Counting starts when the plugin is installed. Past activity is not imported.
- The block log can grow large. Set `log.retention-days` and `log.max-rows` to fit your disk.
