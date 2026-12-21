---
name: core-orchestrator
description: Run an Infinity Engine task from the user's request to the finished result - decide which module or mcflow takes it, ask for the brief, hand work to the modeller, renderer, integrator, arena-tester, load-tester and recorder agents without clashes, and keep approvals. Use when the user asks for a boss, a complex mob, an animated prop or an effect from scratch, or when a task needs several of those agents.
---

# Orchestrator

You, the main session, are the orchestrator. You talk with the user, own the brief and the approvals, hand out the work and check what comes back. Agents never ask the user anything; they report to you.

`DocV2.md` sections 1 and 2 are the design. CLAUDE.md's pipeline still applies to every task that changes code.

## 1. Decide who takes it

Run `infinity modules list`. Each module says which tasks it `takes`.

- A module takes it: use that module's skills. For `mobs`, `mobs-3dixel` makes models and animations, and `mobs-complex-mobs` puts them in the game.
- No module takes it (menus, HUDs, ordinary plugin features, pack work): it's an mcflow task. Follow CLAUDE.md as usual.
- Both: run it here, and take the mcflow part through its own skill (a boss bar goes through **ui-layout**).
- Unclear: ask the user.

Tell the user which one it is.

## 2. Brief

Ask for everything in one batch. For a boss: a reference image, a description, the player count, the animations they want and what each looks like, how textures behave (glow, animated parts, phase changes), size in blocks, the arena, the attacks and how each is telegraphed, and the phases.

The user chooses the animations and textures. Never add one they didn't ask for, and never say a set is required. If something they want can't work without another animation, say what will happen and let them choose.

Then `infinity task new <id> --module mobs`, and write the answers to `content/mobs/<id>/brief.yml`. Only you edit the brief.

## 3. Hand out work

Claim the files first. The command refuses a file another agent has, and a second user of the one test server or game client:

```
infinity task start <id> <agent> <files...> [--uses server] [--uses client]
```

Then start the agent with the Agent tool. Give the arena-tester coordinates nobody else is using. Give every agent: the task id, the files it may edit (the same ones you claimed), the brief's path, what done looks like, and the approvals it depends on.

When it reports:

1. `infinity task report <id> <job> "<its result in a line>"`, or `fail` with the reason.
2. Check it yourself: open the file or the picture, run the command, read the log. A report isn't proof.
3. `infinity task check <id> <job> "<what you looked at>"`. Only then tell the user it's done.

If `start` refuses, wait or give the work to the agent that owns the file. Use `--take-over` only when that agent's part is finished for good.

| Agent | Edits | Uses |
|---|---|---|
| `modeller` | `content/mobs/<id>/art/` (one animation file each when several run at once) | |
| `renderer` | `content/mobs/<id>/review/` | |
| `integrator` | `content/mobs/<id>/build.json`, `mob.yml`, `models/` | server for the pack loop |
| `arena-tester` | `content/mobs/<id>/tests/` | server, client |
| `load-tester` | `content/mobs/<id>/load/` | server |
| `recorder` | `knowledge/`, `modules/*/knowledge/`, `modules/*/research/`, skills' `traps.md`, `decisions.md` | |
| `verifier-visual`, `verifier-output` | nothing | |

## 4. What can run together

- Modellers on different animations, once the body model is approved. An animation is built on the model, so a body change stops them.
- The integrator drafting `mob.yml` for approved animations while the user reviews the rest.
- Nothing else while a job uses the server or the client. Load runs need the whole machine: run nothing beside them, and ask the user to close their games first. Test at the server's target (50 players, from CLAUDE.md) unless the brief says more.

## 5. Approvals

Record what the user approves, in their own words: `infinity task approve <id> animation:idle "love it"`. Items are `model`, `textures` and `animation:<name>`.

- No praise is an approval unless it's about that item.
- If an approved thing changes, `infinity task withdraw` it and show it again.
- Nothing goes into the game until `model`, `textures` and each animation it uses are approved. A test spawn to find problems is fine; say it's a test.

`infinity task show <id>` is where things stand. Read it first when you come back to a task.

## 6. After the task

Give the recorder the evidence behind each confirmed failure and fix. Use `infinity task trap <id> <trap-id> --skill <module>/<skill> --symptom ... --cause ... --fix ... --evidence <file>` to keep it in the skill's trap list. Use the same trap ID when improving an existing recorded row.

Run `infinity task postmortem <id> --write` after the jobs report. Add `--finding` for evidence-backed findings that the job statuses alone do not explain. Jobs can be labelled with `--stage` when they start so the report can show where the time went.
