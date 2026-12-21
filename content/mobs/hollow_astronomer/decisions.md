# Hollow Astronomer: decisions

- 2026-12-20: The user answered "Use the suggestions" to the 11-point brief. `brief.yml` records each point: concept A, size, seven animations, three attacks, stats, one phase, arena and spawn, vanilla sounds, new textures and the boss bar.
- 2026-12-20: The shape, the textures and each animation are shown to the user for approval one step at a time.
- 2026-12-20: Shape and textures approved as v3 ("Approve both"), with the bone belt, brooch, stitched constellation and the two ring thorns.
- 2026-12-20: All seven animations (v1) and the star bolt approved ("Approve all"). They were told first: the eyes keep glowing after death, the hood sticks up, the sweep dives and lunges so its reach matches, and the glide leans forward in every direction.
- 2026-12-20: The sweep changed after its approval (v2: the staff dips 15 degrees lower through the swing, so the star passes at head height). Its approval is withdrawn until the user has seen v2.
- 2026-12-20: Hitboxes sit on 17 invisible bones (`box_*`) that follow the head, arms and staff without turning. BetterModel 3.8.0 puts the box of a bone that turns a lot in the wrong place: the right hand's was 2.1 blocks off on average during the summon. With the extra bones it is 0.03. The look and the motion are unchanged. Later that day the cause was found and the engine corrects it, so a new mob doesn't need such bones. These stay: they work, and removing them means a new export.
- 2026-12-20: The three star bolts now leave one after another (1.1, 1.8 and 2.2 s) instead of in one fan. In the fan they landed on the same tick, and a hurt player can't be hurt again for half a second, so three bolts did the damage of one (6). Now each does its 6. The user has not seen this change yet.
- 2026-12-20: The bolt's particle trail stays. Removing it saved about 0.5 ms of a 5 ms average with five mobs and 25 bots, and the look is approved.
- 2026-12-20: The changed staff sweep (v2) approved ("Approve the sweep"). The user was told in the same message that the star bolts now fire one after another, and did not comment on it.
- 2026-12-20: All the sounds approved as they are ("Sounds are good"), after hearing each one in game.
