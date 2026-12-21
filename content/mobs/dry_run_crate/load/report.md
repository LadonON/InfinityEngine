# Load report: dry_run_crate

**Verdict: not run.** This was a dry run. No gate, bot, RCON or server command was used, so there are no measurements of the crate here.

## State of the machine, 2026-12-19 11:10

Read with Windows process, power and connection queries, plus the server log. Nothing was sent to the server.

| Check | Found | Fit for a run? |
|---|---|---|
| Power | Mains, battery 98%, charging | Yes |
| Processor | Core Ultra 7 268V, 8 cores. Total load 29, 38 and 22% over three 5 s samples | No, not quiet |
| Memory | 14.6 of 31.7 GB free | Yes |
| Minecraft client | Open since 09:43 (pid 16068) | No |
| Roblox | Open since 10:39 (pid 12320), up to 10% of a core | No |
| Test server | Up since 11:04 (pid 9320, 2 GB heap), 12 to 23% of a core | In use by another session |
| Players | Two connections on 25565 and one on RCON; two joins in the log since the server started | No, must be empty |
| Stray search | `find / -maxdepth 7 -type d -iname visual-taste*` (pid 10512), running since 10:56 at about 90% of a core | No |
| Other work | Three mcflow-server processes, Claude, an idle Gradle daemon | Other agents must stop first |

A run now would not count. I did not start the stray search and did not stop it.

## Before the first run

- A built model and a finished `mob.yml`. The current file is a draft with TODOs (base, model, stats, speed, aggro range).
- The server free, with no players, and everything marked "No" above closed. Stay on mains.
- A player count. The brief says 1, the workspace target is 50 to 100. The runs below assume the workspace target.
- How many crates a real scene would have. The brief doesn't say; 1 and 20 are my placeholders.

## Runs to do

The crate has no attacks, so bots stand idle near it for 60 s. Take new baselines in the same session. The saved 25-bot ones (`hounds-25-ac`: median 11.7, p95 14.1, worst 36.2 ms) are from 2026-12-17, and the 50-bot ones ran 90 and 120 s.

| # | Gate | Bots | Crates | Compare with | Median | p95 | Worst | Bots dropped | Status |
|---|---|---|---|---|---|---|---|---|---|
| 1 | `gate_performance`, idle, 60 s, save as `crate-25` | 25 | 0 | is the baseline | - | - | - | - | not done |
| 2 | same | 25 | 1 | run 1 | - | - | - | - | not done |
| 3 | same | 25 | 20 | run 1 | - | - | - | - | not done |
| 4 | same, save as `crate-50` | 50 | 0 | is the baseline | - | - | - | - | not done |
| 5 | same | 50 | 20 | run 4 | - | - | - | - | not done |
| 6 | `gate_memory infinityengine`, with crates spawned and removed over RCON, one of them in an unloaded chunk | 5 per cycle | 1 at a time | its own warm-up | - | - | - | - | not done |
| 7 | `gate_thread_safety infinityengine`, after the load runs | - | - | - | - | - | - | - | not done |

After each run with crates: read `/ie stats` (displays, capped effects, the task's p50 and p95). Repeat any failed or narrow run at least twice and list them all. At the end, remove every crate and bot.

## Reading the results

From `modules/mobs/knowledge/infinityengine-load-26-3.md`:

- Medians vary by up to 40% between runs here, so judge the crate's own cost by `/ie stats`.
- An open game client raised a 10-bot median from 9.9 to 15.1 ms.
- Near five bosses, about 30 of 50 bots dropped because the bot process couldn't keep up. Count drops before trusting run 5.
- A lone worst tick near 1.4 s at the end of a 50-bot run is the bots leaving together.

100 players isn't covered: one machine running both server and bots already struggles at 50.

## Left running or changed on the server

Nothing.
