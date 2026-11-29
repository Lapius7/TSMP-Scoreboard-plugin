<div align="center">

<p align="center"><b>English</b> | <a href="README.ja.md">日本語</a></p>

<h1 align="center">TSMP-Scoreboard</h1>

<h3 align="center">Rankings, areas, projects and an undo log for building and mining servers.</h3>

<p align="center">A Paper 26.3 plugin that counts blocks placed, mined and levelled in its own SQLite database. It shows rankings, per-area progress with an estimated finish time, and can roll back changes. Built for the Tech SMP.</p>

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

TSMP-Scoreboard counts the blocks players place, break and level, per player, per block type, per area and per project. Everything is stored in the plugin's own SQLite file; it does not read any other plugin's data. Commands, messages and display all live in this plugin, and every message can be edited in `lang.yml` (Japanese by default).

## Features

- **Rankings**: totals for placed, mined and levelled blocks, and per block type (`/tsmp top`, `/tsmp block`).
- **Areas**: box-shaped regions made with a wand (a stick) or coordinates. Each area counts placed, broken and levelled blocks. An area has a type (all, build, level, mine) that decides which actions count.
- **Progress and ETA**: the sidebar and HUD show an area's progress in %, the blocks left, and an estimated remaining time based on recent speed.
- **Projects**: timed periods (start, end, reset). Each player's contribution is kept as blocks placed, blocks broken and active time. A project can be tied to an area, so it counts only inside that machine or build.
- **Undo log**: who changed which block, when and where, recorded to SQLite asynchronously. Search by area, player and time, then roll back with confirmation (admins only, with a per-run limit).
- **Personal views**: a session summary by block type, a private sidebar, and a boss bar or action bar that shows the block in your hand and how much is left in the area. Each is a per-player toggle.
- **Ranking boards**: `TextDisplay` boards placed in the world. They update only while their chunk is loaded.
- **PlaceholderAPI**: `%tsmp_...%` placeholders (optional dependency).
- **CSV export** of rankings.
- **Anti-abuse**: place-then-break and break-then-place on the same block within a short window is removed from the count. Pistons, TNT, creative mode and `/fill` can each be counted or not.
- **Light on the server**: no database access on the main thread. Counts are buffered in memory and written in batches; areas are looked up through a chunk index of AABBs.

## Quick start

You need Paper 26.3 and Java 25. PlaceholderAPI is optional and only needed for the placeholders.

1. Download `tsmp-scoreboard-0.1.0.jar` from the [Releases](https://github.com/Lapius7/TSMP-Scoreboard-plugin/releases) page and put it in `plugins/`.
2. Restart the server. `config.yml`, `lang.yml` and `tsmp.db` are created in `plugins/TSMP-Scoreboard/`.
3. Give yourself a stick selection with `/tsmp wand`, left-click one corner, right-click the opposite corner, then run `/tsmp area create <name>`.
4. Run `/tsmp project start <name> <area>` to begin a project, and `/tsmp sidebar area.<name>.place` to watch it.

> [!NOTE]
> Everything was tested on a Paper 26.3 server with a test plugin that fires real block events through simulated players (see [Testing](#testing)). The sidebar and HUD were built and checked as text, but they have not been looked at on a real client.

## Commands

`/tsmp` (alias `/tsmpscore`). `/tsmp help [page]` lists the commands you may use. Dangerous operations need `confirm`.

| Command | Permission | What it does |
|---|---|---|
| `/tsmp me [player]` | `tsmp.use` (everyone) | Your totals, or another player's |
| `/tsmp top <item> [page]` | `tsmp.use` | Ranking by item (`mined`, `placed`, `level`, `move`, `time`, `block.STONE`, `placed.STONE`, `area.<name>.<kind>`, `project.<name>.<kind>`) |
| `/tsmp block <block>` | `tsmp.use` | Ranking for one block type |
| `/tsmp session [reset]` | `tsmp.use` | This session's work by block type (shown only to you) |
| `/tsmp sidebar [off\|session\|<item>]` | `tsmp.use` | Toggle your private sidebar |
| `/tsmp hud [off\|actionbar\|bossbar]` | `tsmp.use` | Held block count and remaining amount in the area |
| `/tsmp area list\|types\|info\|progress\|stats\|top\|inside <name>` | `tsmp.use` | Look at areas |
| `/tsmp area create\|redefine\|type\|tp\|reset\|delete <name>` | `tsmp.area` (OP) | Manage areas (`pos1` / `pos2` / `wand` for selection) |
| `/tsmp project list\|info\|top\|report [name]` | `tsmp.use` | Look at projects |
| `/tsmp project start\|end\|reset\|delete <name>` | `tsmp.project` (OP) | Manage projects (`end`, `reset`, `delete` need `confirm`) |
| `/tsmp log lookup [p:<name>] [a:<area>] [t:<1h>] [r:<radius>]` | `tsmp.log` (OP) | Search the block log |
| `/tsmp log rollback <same filters>` then `/tsmp log confirm` | `tsmp.rollback` (OP) | Roll back changes (30 second confirmation, `/tsmp log cancel` to abort) |
| `/tsmp board list\|create\|remove\|move\|set\|refresh` | `tsmp.board` (OP) | Manage ranking boards |
| `/tsmp export [item\|all]` | `tsmp.export` (OP) | Write CSV files to `plugins/TSMP-Scoreboard/exports/` |
| `/tsmp reload` / `/tsmp status` | `tsmp.reload` (OP) | Reload config and lang; show internal status |

`tsmp.admin` is a parent permission that includes all the OP-level nodes above. Tab completion only offers what the sender may use.

### Area types

| Type | Counts | Progress is measured by |
|---|---|---|
| `all` | place, break, level, move | blocks placed |
| `build` | place, break | blocks placed |
| `level` | break, level | blocks levelled |
| `mine` | break | blocks broken |

The types are defined under `area-types` in `config.yml`, so you can change or add your own.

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
| `%tsmp_progress_<area>%` / `remaining_<area>` / `eta_<area>` | Progress in %, blocks left, estimated time left |
| `%tsmp_area%` / `%tsmp_area_type%` / `%tsmp_project%` | Area the player stands in, its type, active project |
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
| `area-types.*` | all, build, level, mine | What each area type counts |
| `progress.eta-window-seconds` | `300` | The time estimate uses the speed of this recent window |
| `project.idle-seconds` | `120` | Gaps longer than this are not counted as active time |
| `log.retention-days` / `log.max-rows` | `14` / `2000000` | How long and how much the block log keeps |
| `rollback.max-blocks` / `blocks-per-tick` | `20000` / `500` | Limit per rollback and speed |
| `boards.interval-seconds` | `5` | Board refresh interval (only loaded chunks) |
| `hud.default` / `sidebar.default` | `off` | Default for new players |

## Testing

A test plugin (not part of this repository) was loaded on a separate Paper 26.3 server. It simulates players with proxy objects and fires real `BlockPlaceEvent` / `BlockBreakEvent` against real blocks, then checks numbers through PlaceholderAPI and the output of `/tsmp` commands. 93 checks passed in one run. They cover counting, the place/break cancel window, creative mode, areas and area types, progress and ETA, projects and active time, session stats and CSV, TNT and `/fill`, the log and rollback (restores, skips blocks that changed since, limit refusal, confirm and cancel), boards, sidebar and HUD text, help and tab completion. After a restart, counts, areas, projects and log rows were still there.

**Not verified**:

- Rendering on a real client (sidebar, boss bar, action bar, wand clicks). No client library supports 26.3 yet, so these were checked only as the text the plugin builds.
- Piston counting.
- Behaviour with many real players at once.

## Notes

- Mined and placed counts are your own records; the game's built-in statistics are not used.
- Counting starts when the plugin is installed. Past activity is not imported.
- The block log can grow large. Set `log.retention-days` and `log.max-rows` to fit your disk.
