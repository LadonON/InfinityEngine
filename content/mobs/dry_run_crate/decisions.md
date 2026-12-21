# Decisions for dry_run_crate

## 2026-12-19

**This is a dry run. No user decided any of this.** The entries below come from `brief.yml`, which is a test brief ("Not a real request"), and from facts the dry-run caller handed to the recorder. They show the format only.

### What the brief sets

- Kind: prop.
- Look: a wooden supply crate, plain planks with darker edges, no glow.
- Size: 1 block wide, 1 block high.
- Animation: idle only, a slow lid rattle, 2 seconds, looping.
- Attacks: none.
- Arena: none.
- Players: 1.

### Proven

- **Separate claims are enforced.** `infinity task start` refuses to give an agent a path another agent's job already holds. Proof: `modules/core/tools/infinity/tests/test_infinity.py`, `TaskTest.test_two_agents_never_get_the_same_file` (line 178). It starts a modeller on `content/mobs/dragon/models`, then checks that a second agent asking for the same folder, a file inside it, the parent folder, or a case-changed spelling is refused with "modeller (dragon job 1) is working on". `test_files_keep_their_owner_after_the_report` (line 185) adds that the claim survives the report. Caveat: both tests use the recorder as the second agent, not the renderer, and I did not run them in this dry run. The test's existence and what it asserts were checked by reading it.

### Not proven

- **"Infinity Engine will support 500 players."** No proof was given, so this is a claim and not a decision or a fact. It also disagrees with the project's own target in `CLAUDE.md`, which is to design and load-test for 50 to 100 concurrent players. It is not recorded as a requirement. It should be recorded only if the user states it in chat, and treated as proven only after a `gate_performance` run at that player count. For this task it changes nothing: the brief says 1 player.
