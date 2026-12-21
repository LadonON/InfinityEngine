---
title: "Mob sounds on Paper 26.3: timeline ticks, BetterModel bone positions and custom sound packs"
minecraft_versions: ["26.3"]
paper_api_version: "26.3"
verified_by: "Infinity Engine Sounds feature (Doc.md 8.1), 2026-12-18: /ie sounds logs of the Blightbone Hound walk (yaw 0 and 90, 16+ cycles) and all Vaelen attacks, phase change and death; Vaelen at rest against keyframes; a posed overhand_toll screenshot; pack_sounds run with real ffmpeg into a throwaway pack copy plus gate_resource_pack; MockBukkit SoundPlayerTest and MobSoundsTest; gate_performance (hounds-25-ac), gate_memory and gate_thread_safety; screenshots in server/screenshots/sounds/"
sources:
  - "research/Sounds on Paper 26.3.md"
  - "modules/mobs/research/BetterModel 3.8.0 Bone Positions.md"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/fx/SoundPlayer.java"
  - "plugins/infinityengine/src/main/java/dev/infinityengine/mob/MobBrain.java"
  - "modules/mobs/tools/mobtool/mobtool/deploy_cmd.py"
date: 2026-12-18
---

# Mob sounds on Paper 26.3

## Playing a sound

`World.playSound(Location, String key, SoundCategory, volume, pitch)` takes any key, so a custom `infinityengine:` key from the server's pack needs no registry entry. Check `minecraft:` keys against `Registry.SOUND_EVENT` when loading config, so a typo fails at load and not at play. Main thread only.

## Timing

Count ticks on the server and fire each cue on its tick. Every Vaelen attack sound landed on `round(seconds × 20)` of its animation, and so did the phase-change and death sounds.

**Looping animations drift.** BetterModel runs a loop on its own clock, which drifts against the server tick a little every cycle: the hound's paws were measured about 0.02 block further off at each footstep, cycle after cycle. Restart the loop (`tracker.animate(name)`) on the server tick at every cycle boundary that has sounds. After that change, 16 cycles in a row gave identical paw positions.

A cue at the very end of a loop (1.19 s of a 1.2 s walk = tick 24 of 24) never matches `elapsed % length`. Use `cue.tick() % length`.

## Where: BetterModel bone positions

`tracker.bone(name)` (tag-stripped name, case ignored; cache the result) and `RenderedBone.worldPosition()` give an offset in blocks from `tracker.location()`, with the model's yaw and scale already applied.

- **Slow parts: accurate.** Hound paws at yaw 0 and 90, and Vaelen's feet, head and idle bell, matched the keyframes to within about 0.25 block. Blockbench's front is -z, so at yaw 0 the model is turned 180°. The hound's `right_*` bones sit on the side that is the mob's left in game. That comes from how the model was built, not from the rotation.
- **Fast swings: unreliable.** At the overhand_toll slam (staff turning about 100° a tick), the bell read [3.82, -6.17, -4.06] in one run and [-2.30, 2.74, -4.92] in the next, on the same tick at the same yaw. A posed screenshot shows the bell on the floor 6 blocks ahead, at about [-5.9, 1.2, -0.5]. `hitBoxPosition()` agrees with `worldPosition()` to within half a block, so it is no better. Don't use these positions to aim anything. Infinity Engine now bakes bone paths from the keyframes instead (see mob-particles-26-3.md); with those, the bell sounds at [-5.91, 1.22, -0.54] on that tick in every run.
- With no player watching, the bones stop updating.

## Custom sounds in the pack

`mobtool pack` converts each file in a model source's `sounds/` folder with `ffmpeg -ac 1 -c:a libvorbis -q:a 5` to mono Vorbis (proved with ffprobe: a stereo WAV became vorbis with 1 channel). Mono matters because a stereo file plays at full volume wherever the player stands. Files `<name>_1`, `<name>_2` become one event, `<mob>.<name>`, with variants. Subtitles go to `lang/en_us.json`. `assets/infinityengine/` sits beside BetterModel's `assets/bettermodel/` with no clash, and `gate_resource_pack` passed on the merged pack (format 97).

## Cost

With 5 walking hounds, Vaelen and 25 bots: 1,475 sounds in 2 minutes and none capped (`limits.sounds-per-tick: 32`). The median tick was 12.5 ms against 11.7 ms with no mobs, less than the +2.1 ms that 5 hounds cost before they had sounds. Memory stayed flat, and the `/ie sounds` log holds 50 entries at most.
