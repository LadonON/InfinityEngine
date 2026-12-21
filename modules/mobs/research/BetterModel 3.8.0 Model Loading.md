# BetterModel 3.8.0 Model Loading

Researched 2026-12-15 for Paper 26.3, pack format not looked up (this topic is about the .bbmodel loader, not the pack).

Basis: GitHub source at tag `3.8.0` (commit af59125f, release published 2026-11-29), cross-checked against the local jar `server/plugins/bettermodel-3.8.0-paper.jar` (javap on `ModelTexture`, `ModelElement$Cube`, `BoneTagRegistry`, `ModelData`; the jar also ships `v26_R1..R3` NMS classes). All paths below are under `api/src/main/java/kr/toxicity/model/api/` unless noted. Line numbers are not given because the files were read as fetched text; class and method names are exact.

## Answer

### Summary table of the 12 claims

| # | Claim | Verdict |
|---|---|---|
| 1 | Tags h, hi, b, ob, p, sp, tag, mtag, glow | Mostly right, incomplete (more tags exist), rules below |
| 2 | Cube name containing "glow" is fullbright | Confirmed (light_emission 15), plus the bone-level tag is a different thing |
| 3 | Duplicate bone names | Not a clean "fail" or "overwrite": depends on where the duplicate is (below) |
| 4 | null-texture faces skipped; out-of-range UVs dropped | Confirmed |
| 5 | render_mode emissive / "_e" name | `_e` confirmed. `render_mode` is NOT read in 3.8.0 (key mismatch bug) |
| 6 | Big cubes scaled down then scaled up | Confirmed in substance; exact -16..32 constant not seen |
| 7 | Free rotation split into several models | Confirmed |
| 8 | 20 samples/s, loop modes, auto animations | Confirmed |
| 9 | Unsupported element types / strict loading | Corrected: mesh IS supported; unsupported types always fail; strict affects something else |
| 10 | Interpolations, channels, molang | Confirmed |
| 11 | meta.model_format | Not read at all. `meta.format_version` IS required |
| 12 | Limits and name characters | No limits found in code; name sanitising described |

### 1. Bone-name tags (`bone/BoneTagRegistry.parse`, `bone/BoneTags`)

Parsing algorithm (`BoneTagRegistry.parse`, confirmed in source and the jar):
1. The whole raw name is lowercased (`toLowerCase(Locale.ROOT)`). Tag matching is therefore case-insensitive. `BoneName.equals/hashCode` use the lowercased raw name.
2. Split on `_` (Java `String.split`, so trailing empty parts are dropped). If fewer than 2 parts, there are no tags.
3. Walk parts from the left. While a part is a registered tag and `set.size() < parts-1`, it is consumed as a tag. The first non-tag part ends tag parsing; the rest (joined with `_`) is the bone's `name`.
4. At least one part is always left as the name. So `glow` alone is a plain name, and `h_glow` is tag `h` plus name `glow` (NOT the glow tag). `h_glow_x` is tags {h, glow}, name `x`.
5. Tags must be a contiguous prefix. `x_h_y` has no tags. Multiple tags stack (answer to "can h_glow_x stack": yes).
6. Quirk: repeating the same tag (`h_h_x`) adds it once but the name is computed with `subList(set.size(), ...)`, so the name becomes `h_x`. Edge case, avoid duplicate tags.

Full builtin tag list (`BoneTags` enum). The claimed list is a subset:

| Tag(s) | Meaning |
|---|---|
| `h` | follows entity head rotation (this bone only) |
| `hi` | follows head rotation, with children |
| `b`, `ob` | creates a hitbox following the bone |
| `p` | seat (controllable) |
| `sp` | sub-seat (not controllable) |
| `tag` | nametag |
| `mtag` | mob nametag (alwaysVisible false) |
| `ptag` | player nametag (alwaysVisible true) |
| `glow` | force fullbright for every face of the bone's cubes (`BlueprintElement.Group.buildJson` -> `forceGlow = name().tagged(BoneTags.GLOW)`) |
| `li`, `pli` | item in left hand |
| `ri`, `pri` | item in right hand |
| `ph`, `pra`, `prfa`, `pla`, `plfa`, `phip`, `pw`, `pc`, `prl`, `prfl`, `pll`, `plfl` | player-limb item mappers (head, arms, forearms, hip, waist, chest, legs, forelegs) |
| `cape` | cape |

Corrections to the claim: `p` is the seat tag (not `sp`, which is the non-controllable sub-seat); `ptag` also exists; there are many player-limb and hand-item tags. A linter that treats an unknown first segment as "not a tag" is correct, because unknown segments are simply part of the name, not an error. But note a linter should know all tags above, otherwise a bone like `li_sword` is a hand-item bone, not named "li_sword".

Special names (not tags): `EntityTracker` (`tracker/EntityTracker.java`) uses `BonePredicate.name("hitbox")`, which compares `bone.name().name()` (the name AFTER tag stripping) with `equalsIgnoreCase`. So a bone whose stripped name is `hitbox` (e.g. `hitbox`, `HITBOX`, `b_hitbox`) gets a hitbox on entity trackers, as does any `b_`/`ob_` bone, any `bounding_box` element, and any seat bone. A bone whose stripped name is `shadow` (needs a hitbox box from its cubes; `group.getHitBox()` non-null) drives the entity's shadow radius: `(box.x + box.z) / 4 * scale`. Both confirmed in `EntityTracker`.

### 2. "glow" in a cube name (`data/raw/ModelElement.Cube.lightEmission`)

Confirmed in source and jar bytecode: `name().toLowerCase().contains("glow") ? 15 : lightEmission`. Any cube (element) whose name contains "glow" anywhere, any case, gets `light_emission` 15 on its generated item-model element. It does not require `_` separation. The cube's own `light_emission` field from the file is used otherwise (null if 0). This is per cube and separate from the bone `glow` tag (item 1) and from glowing textures (item 5). Group-level `light_emission` is parsed in `ModelGroup` but I found no use of it in `BlueprintElement.Group`.

### 3. Duplicate bone (group) names

There is no explicit duplicate-name check in the loader. Behaviour depends on where it bites (all from source):
- Two animated groups with the same name in one animation: `ModelAnimation.toBlueprint` builds the animator map with `CollectionUtil.associate(...)`, which is `Collectors.toUnmodifiableMap`. A duplicate key throws `IllegalStateException`, so `ModelAsset.toTexturedModel()` (`core/.../util/Gsons.kt`, wrapped in `runCatching ... handleFailure`) logs "Unable to load this model: <name>" and the whole model is skipped. Same for duplicate animation names (`associate(..., BlueprintAnimation::name)`) and duplicate element UUIDs.
- Sibling duplicates when building renderer groups (`ModelManagerImpl.ModelPipeline`, `associateTo(sequencedAddressingMapOf(...))`): silently overwritten, last one wins.
- Duplicates in different parents survive until a model is spawned: `RenderPipeline` constructor uses `associateSequenced(flattenBones, RenderedBone::name)` which throws `IllegalStateException("Duplicate key: ...")` at spawn time, not at load time.
- Pack side: `BlueprintLoadContext.groupJsonName` is `toPackName(modelName + "_" + rawGroupName)`, so equal names collide on the same item-model JSON file.
- Comparison is on the lowercased full raw name including tags, so `Arm` and `arm` are duplicates, but `h_arm` and `arm` are not (different raw names, although the stripped name is the same; `RenderedBone::name` is the full BoneName, so they do not collide there).

Linter rule: flag any two groups with the same lowercased full name. Treat as an error.

Model name duplicates: model name is the file name (sanitised). Two files with the same name give a warning "Duplicate ... model name" and the one sorting lower is kept (`ModelManagerImpl.importModels`). Folder is searched recursively; extensions `bbmodel` and `ajmodel` both use the bbmodel importer.

### 4. Faces and UVs

- `ModelFace.toBlueprint`: a face is dropped unless `texture` is a JSON number (`ModelUV.hasTexture`: `texture != null && isJsonPrimitive && isNumber`). `texture: null` is skipped silently. A cube with no textured faces is excluded from generated models (`faces().uv().findAny().isPresent()` filter in `buildModernJson`).
- UV range (`Float4.isValid`, `BlueprintUV.toJson`): UVs are divided by (texture resolution / 16); if any of the four values is outside 0..16 inclusive the face returns null and is silently skipped. If all faces of a cube are skipped the cube element is skipped. No warning is added to `errors`. No tolerance for float error.
- A face whose texture index is a number but beyond the texture list will hit `textureRefs[index]` out of bounds during pack build (exception, not a skip). I did not trace how that failure is reported, flagged under Not confirmed.
- Texture resolution used is the texture's `uv_width`/`uv_height` if set and the project resolution does not match the image size, else project `resolution` (`BlueprintTexture.resolution`).

### 5. Emissive (`data/blueprint/BlueprintTexture`, `data/raw/ModelTexture`)

- `isGlowingTexture()` is `name.endsWith("_e") || renderMode().glowing()`, where emissive and additive both count as glowing. A glowing face is split into its own element with `light_emission` 15.
- `name` here is the final pack name: texture name without extension, lowercased, prefixed `<model>_` unless it starts with `global_`. So `foo_e.png` is glowing; the check is on the end of the name before the extension.
- BUG IN 3.8.0 (confirmed in source and in the jar constant pool): `ModelTexture` reads the JSON key `render-mode` (hyphen). Blockbench writes `render_mode` (underscore). I checked this against Blockbench's `js/texturing/textures.js` (`new Property(Texture, 'enum', 'render_mode', ...)`) and the files bundled in the jar (`demon_knight.bbmodel` has `"render_mode": "emissive"` on `knight_slash.png` and `knight_pierce.png`, no `render-mode` key anywhere). So in 3.8.0 `render_mode: emissive` from a real Blockbench file is ignored and defaults to DEFAULT. Only the `_e` name suffix works in practice. Master (3.9.0-SNAPSHOT) removed `renderMode` from `ModelTexture` entirely (commit 8bbac0d), so this will not be fixed by a later `render-mode` read. Needs an in-game check to prove, see below.
- Other texture name rules: a name starting with `-` is not exported to the pack (`canBeRendered=false`, used for templates); `global_` prefix shares the texture across models. Textures only get written if referenced by a face. Animated textures: height/width ratio over 1 gets a `.mcmeta` with `frame_time` and `frame_interpolate`.

### 6. Large cubes (`BlueprintElement.Group.scale`, `Cube.buildJson`, `RendererGroup`)

Confirmed in substance. `Group.scale()` = `max(1, max over cubes of (largest |coord - groupOrigin| across from/to, all axes) / 16)`. Each cube vertex is emitted as `(v - groupOrigin) / scale + 8` (`Cube.centralize` plus `Float3.CENTER` = 8,8,8), inflate divided by scale too. The renderer then applies `scale` as the display scale (`RendererGroup` builds `new Vector3f(scale)`). With scale 1 every vertex lies within 16 px of the group pivot, i.e. -8..24 in element space, which fits the vanilla -16..32 limit. I did not find a literal `-16`/`32` constant in the code I read (there is a `Float3.isWithinElementBounds` method I did not open), so the exact bound is inferred, not read. Practical rule: any single bone whose geometry extends more than 16 px from its pivot is auto scaled; it works but loses precision, and the bone's display scale is no longer 1.

### 7. Free rotation (`data/blueprint/CubeRotationGroups`, `util/MathUtil`)

Confirmed. Vanilla element rotation only allows one axis and angles in {0, +-22.5, +-45}. `MathUtil.checkValidDegree` tests that. If every cube in a bone passes, one model is built. Otherwise `CubeRotationGroups.group` factors each cube rotation as `identifier * elementRotation` where the element rotation is a legal single-axis vanilla one, groups cubes sharing an identifier, and emits several item models per bone (named `<jsonName>_1`, `_2`, ...), each with a display rotation. Fallback: a cube keeps its original rotation as the identifier if nothing fits. The number of extra models per bone is unbounded in code (greedy plus exact search), so many distinct odd rotations in one bone mean many models. Free rotation therefore works, at the cost of more pack models and display entities.

### 8. Animation timing and auto-play

- Confirmed from `ModelAnimation.tickTime/ InterpolationUtil.roundTick` and the 3.8.0 release notes: animation length and keyframe times round to the nearest 50 ms tick; rotations sampled on tick boundaries; trackers update 20x per second (was 40). Intermediate keyframes are inserted by `AnimationGenerator` only where client interpolation would turn the wrong way.
- Loop modes (`AnimationIterator.Type`, JSON names): `once` (default if absent), `loop`, `hold` (hold on last frame). Matches Blockbench's values.
- Only keyframes with `time <= animation length` are used (`ModelAnimation.buildAnimationData`).
- Built-in auto animations (`tracker/TrackerBuiltInAnimation`), all matched by exact, case-sensitive animation name, played once when a tracker first starts (`Tracker.start`, `firstStart`), only if the model has an animation with that name:
  - `idle` (loop, any tracker)
  - `walk` (loop, entity trackers, while walking)
  - `idle_fly` (loop, while flying)
  - `walk_fly` (loop, flying and walking)
  - `spawn` (play once, entity trackers)
  There is no `death` or other built-in.
- Animations are matched to bones through the animator's `name` field (BoneName), and only animators whose key UUID exists in the outliner are used. Empty animators or ones without a name are dropped (`ModelAnimator.isAvailable`).

### 9. Element types and strict loading (`data/raw/ModelElement`, `ModelData`, `ModelImporter`, `ModelLoadContext`)

Supported `type` values: absent or `cube`, `mesh` (since 3.0.0, so it IS supported in 3.8.0), `locator`, `null_object` (including IK fields), `camera` (placeholder, no rendering), `bounding_box` (since 3.6.0, becomes a hitbox). Anything else becomes `Unsupported`.

`ModelImporter.BBMODEL` calls `result.assertSupported()` unconditionally, before `loadBlueprint`. So an unsupported element type throws `RuntimeException("This model file has unsupported element type: ...")` and the model is skipped (logged as "Unable to load this model") whether or not strict mode is on. Claim 9's implication that strict mode decides this is wrong.

`enable-strict-loading` (config.yml, default `false`) is only consulted in `ModelLoadContext.trySupply`. The only call site I found is `ModelKeyframe.point` (compiling a keyframe expression). Lenient: a keyframe that fails to compile (bad Molang) is replaced with a zero vector and an error string is added to `ModelLoadResult.errors`, which `toTexturedModel` logs as a warning ("Error has been occurred while parsing this model"). Strict: the exception propagates and the model fails to load. I found no other use of strict in the api module; I did not grep the whole repo (see Not confirmed).

Mesh elements: each face vertex needs both a vertex position and a UV entry (`Objects.requireNonNull`), else the model fails. Mesh needs textures too. Issue 452 (open at research time) says translucency does not work on meshes.

### 10. Keyframes and Molang

- Interpolations (`util/interpolator/VectorInterpolator`, JSON names): `linear` (default), `catmullrom`, `bezier`, `step`. Bezier uses `bezier_left/right_time/value`.
- Channels used for motion: `position`, `rotation`, `scale` (`KeyframeChannel`, the `switch` in `ModelAnimation.buildAnimationData`). `timeline`, `sound`, `particle` exist in the enum but are not converted to motion. Scripts come only from the animator named `effects` (data point `script` strings, split by newline), run through the ScriptManager.
- Only the first data point of a keyframe is used (`ModelKeyframe.point()` = `dataPoints.getFirst()`).
- Axis conventions depend on `meta.format_version` major: 5 and up uses the Blockbench 5 conversion, below 5 uses the legacy one (`ModelMeta.FormatVersion`).
- Molang: yes. Data point x/y/z may be a number, a numeric string, or an expression string; expressions go through `MolangInterpreter` (`core/.../BetterModelEvaluatorImpl.kt`). Constants fold at load time. `q.`/`query.` variables: `anim_time` and `life_time` are substituted by the loader; others resolve at runtime from entity bindings (`nms/v26_R3/.../Molangs.kt` has about 40 entity queries such as `is_on_ground`, `is_sneaking`, `is_moving`). Blockbench "animation variable placeholders" (`name = value` lines) are string-replaced into expressions before parsing. Animation `blend_weight` may also be an expression.

### 11. meta.model_format

Not read. `ModelMeta.PARSER` reads only `meta.format_version` (required; a missing value throws and the model fails). Sample files in the jar use `model_format: "free"`, `format_version: "5.0"`. `box_uv` is not read; the loader uses per-face UVs, so a box-UV project is only fine if the file contains the face UVs Blockbench writes. I did not test other formats. Top-level fields the loader expects: `meta`, `resolution`, `elements`, `outliner`, `textures`; optional `animations`, `groups` (Blockbench 5 group definitions), `animation_variable_placeholders`.

### 12. Limits and characters

- I found no cap on bones, elements, textures, texture dimensions or animation count anywhere in `api/` or the loader. Pack size and client entity count are the practical limits (each bone with cubes is a display entity; `RenderPipeline.displayAmount` counts them).
- Model (file) name: `PackUtil.toPackName`: lowercased, every char outside `[a-z0-9_.]` replaced by the hex of that char's hash. No failure, but names are mangled (spaces, hyphens, non-ASCII).
- Bone names: not restricted. Raw names are lowercased; the pack JSON name is `toPackName(model + "_" + rawName)` (or an MD5 base36 hash when pack obfuscation is on). Animation names are NOT lowercased and are matched exactly (case-sensitive).
- Texture names: lowercased and sanitised the same way, prefix `<model>_`.
- `ModelAsset.of(name, bytes)` (API route) throws on a name that is not already pack-compliant; file route sanitises instead.

## Sources
- Tag `3.8.0` source, raw files under https://raw.githubusercontent.com/toxicity188/BetterModel/3.8.0/ : `api/.../bone/BoneTagRegistry.java`, `BoneTags.java`, `BoneName.java`, `BoneTag.java`; `api/.../data/raw/ModelData.java`, `ModelElement.java`, `ModelFace.java`, `ModelUV.java`, `ModelTexture.java`, `ModelMeta.java`, `ModelGroup.java`, `ModelOutliner.java`, `ModelAnimation.java`, `ModelAnimator.java`, `ModelKeyframe.java`, `ModelDatapoint.java`, `ModelPlaceholder.java`, `ModelLoadContext.java`, `KeyframeChannel.java`; `api/.../data/blueprint/BlueprintElement.java`, `BlueprintTexture.java`, `BlueprintUV.java`, `BlueprintFace.java`, `BlueprintLoadContext.java`, `CubeRotationGroups.java`, `AnimationGenerator.java`; `api/.../data/ModelImporter.java`, `ModelAsset.java`; `api/.../data/Float4.java`; `api/.../util/PackUtil.java`, `MathUtil.java`, `CollectionUtil.java`, `InterpolationUtil.java`, `interpolator/VectorInterpolator.java`, `function/BonePredicate.java`; `api/.../animation/AnimationIterator.java`, `animation/keyframe/KeyframeDatapoint.java`; `api/.../tracker/TrackerBuiltInAnimation.java`, `EntityTracker.java`, `Tracker.java`, `TrackerAnimation.java`; `api/.../data/renderer/RenderPipeline.java`, `ModelRenderer.java`, `RendererGroup.java`; `core/src/main/kotlin/kr/toxicity/model/manager/ModelManagerImpl.kt`, `core/.../util/Gsons.kt`, `core/.../BetterModelEvaluatorImpl.kt`, `core/src/main/resources/config.yml`, `nms/v26_R3/.../Molangs.kt`.
- bettermodel-3.8.0-paper.jar (javap): `ModelTexture` (constant `render-mode`), `ModelElement$Cube.lightEmission` (`glow` contains check), `BoneTagRegistry`, `ModelData.assertSupported`; bundled `blue_wizard.bbmodel`, `demon_knight.bbmodel`, `steve.bbmodel` read as JSON (not executed).
- Release notes: https://github.com/toxicity188/BetterModel/releases/tag/3.8.0
- Blockbench `js/texturing/textures.js` (Texture property `render_mode`): https://raw.githubusercontent.com/JannisX11/blockbench/master/js/texturing/textures.js
- Master `ModelTexture.java` (render mode removed, commit 8bbac0d): https://github.com/toxicity188/BetterModel/commits/master/api/src/main/java/kr/toxicity/model/api/data/raw/ModelTexture.java
- Issue search: https://github.com/toxicity188/BetterModel/issues/404 (the `_e` / emissive feature), #452 (mesh translucency).

## Not confirmed
- In-game proof that `render_mode: emissive` is ignored and `_e` works: load a model with one texture `x.png` set to emissive and one named `y_e.png`, run `/bettermodel reload`, check the generated pack and look at both in the dark. The code and jar say emissive-by-mode is a no-op in 3.8.0, but I did not run it.
- Exact -16..32 element-bound constant (inferred from `Group.scale` and `Float3.CENTER`; `Float3.isWithinElementBounds` not opened).
- How an out-of-range texture index (face points at a texture that does not exist) is reported; and whether failures at pack-build time (rather than import time) skip the model or abort the whole pack build.
- Whether `strict` is read anywhere outside `ModelLoadContext.trySupply` (I read the api module's raw-data files, not every file in the repo; a repo-wide grep for `enableStrictLoading` after a local clone would settle it, a clone is a download so I did not do it).
- Behaviour on duplicate names at spawn: derived from `RenderPipeline` source, not run.
- Group-level `light_emission` and `visibility` effects beyond what is listed.
- Bone and element count limits at the client or pack level (no code limit found; practical limits need a load test).
