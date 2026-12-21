# Blockbench bbmodel File Format

Researched 2026-12-15 for Paper 26.3, pack format n/a (the .bbmodel format does not depend on the pack format).

Method: read the WRITER and LOADER code in the JannisX11/blockbench `master` branch (raw.githubusercontent.com, fetched 2026-12-15; package.json on master says 5.2.4). No real .bbmodel sample file or BetterModel jar was inspected. Everything below is "documented in source", not "confirmed against a file from this project". Defaults described as "omitted" come from the save code; always treat absent keys as the default.

## Answer

### Versioning
- Writer constant: `const FORMATV = '5.0'` (js/formats/bbmodel.js). Current Blockbench writes `meta.format_version: "5.0"`. A file with a higher version is refused by the loader.
- Header: `meta: { format_version, model_format, box_uv, backup? }`. `model_format` is the Blockbench format id (e.g. `free`, `java_block`, `bedrock`, `modded_entity`...). If `format_version` is missing the loader copies `meta.format` into it (very old files). If `model_format` is missing it becomes `bedrock_old` when `meta.bone_rig` else `java_block`.
- `meta.box_uv` is the project-wide box UV flag; each cube also has its own `box_uv`.
- Version migrations in the loader (`processCompatibility`):
  - < 3.2: Z rotation of outliner groups was inverted (`rotation[2] *= -1`).
  - < 4.5: if project `box_uv` and a cube has `shade === false`, it was set to `mirror_uv = true` (older files used `shade:false` to mean mirror).
  - < 4.10: texture `relative_path` gets a leading `/` joined (app only).
  - < 5.0: animation keyframe values for position and rotation had X inverted (rotation also Y); loader runs `invertMolang` on `data_point.x` (position, rotation) and `.y` (rotation), and negates bezier_left/right_value[0] (and [1] for rotation). So 4.x and 5.0 files have opposite sign conventions for those keyframe axes. A linter that reads values must normalise if it cares about sign.
  - Legacy: top-level `cubes` is accepted as `elements`; `geometry_name` as `model_identifier`.

### Top-level keys written by `compile()`
`meta`, `name` (and other ModelProject properties: `model_identifier`, `parent`, `credit`, `ambientocclusion`, `front_gui_light`, `visible_box`, `variable_placeholders`, `shadow_size`, `timeline_setups`, `unhandled_root_fields`, etc., format dependent), `resolution {width, height}` (project texture size, default 16/16), `elements[]`, `groups[]`, `outliner[]`, `textures[]`, optional `texture_groups[]`, optional `collections[]`, optional `animations[]`, `animation_controllers[]`, `animation_variable_placeholders`, `display` (Java block display transforms), `reference_images`, `export_options`, `overrides`, and (only in backups/editor-state saves) `editor_state`, `history`, `flag`. All are optional; use `.get(key, default)`.

### Outliner / groups (important for 5.x)
- In 5.0 the data is split: top-level `groups[]` is a FLAT list of every group's properties (name, origin, rotation, uuid, color, visibility, export, locked, shade, mirror_uv, reset, autouv, isOpen, ...; its `children` is empty/absent). `outliner[]` is only the hierarchy: group nodes are `{ "uuid": "...", "isOpen": bool, "children": [...] }`, element nodes are plain uuid STRINGS. (Outliner.toJSON in js/outliner/outliner.js; loader in `Outliner.loadJSON`.)
- Pre-5.0 (4.x) files: no top-level `groups` (the old writer deleted it, see `delete model.groups` in the legacy export path); `outliner` contains FULL group objects `{name, origin, rotation, color, uuid, export, isOpen, locked, visibility, autouv, children:[...]}` with element uuid strings (or, in older files, integer indices into `elements`) as children. The loader handles both: an outliner object with `item.name != undefined` is treated as a legacy inline group. Item `children` (also legacy `content`) is a list of the same shapes.
- To get the bone name for a group in 5.0 you must join `outliner` uuid -> `groups[]` entry. For 4.x read `name` from the outliner node itself. Robust approach: build `uuid -> group dict` from `groups` and overlay any outliner nodes that carry `name`.
- Group fields: `name`, `origin [x,y,z]` (pivot, default [0,0,0]; only new groups get default from view), `rotation [x,y,z]` degrees (omitted when all zero in compile(); Property copy writes it in getSaveCopy), `uuid`, `color` (int), `visibility` (default true), `export` (default true), `locked`, `shade`, `mirror_uv`, `reset`, `autouv`, `isOpen`, optional `scope`, `bedrock_binding`, `texture` (per-group texture formats), OptiFine `cem_*` fields.
- Element nodes in the outliner can also have `children` (e.g. armature bones, in newer Blockbench). Any outliner node with an array `children` is treated as a container.
- Elements not referenced in the outliner are appended to the end of root by the loader (warning "Potential outliner mismatch"). A linter should flag elements missing from the outliner and outliner uuids with no element or group.

### Elements (`elements[]`)
Common fields written for every element (OutlinerElement.getSaveCopy): its registered Properties (including `name`, `locked`, `scope`), `export` (written only as `false`), `uuid`, `type`. `type` values in source: `cube`, `mesh`, `locator`, `null_object`, plus newer `armature`/`armature_bone`, `billboard`, `bounding_box`, `spline`, `texture_mesh` (files in js/outliner/types/). Unknown or missing `type` falls back to Cube in the loader (`OutlinerElement.fromSave`).

**cube** (Cube.getSaveCopy in js/outliner/types/cube.js):
- `name` (default "cube"), `box_uv` (bool), `render_order` ("default" | "behind" | "in_front"), `locked`, `color` (int), `autouv` (0/1/2), `uuid`, `type: "cube"`.
- `from [x,y,z]`, `to [x,y,z]`: corners in model units (1 block = 16 units). `origin [x,y,z]`: rotation pivot, same space. `rotation [x,y,z]` degrees, omitted when all zero. `inflate` omitted when 0. `stretch` only when stretched. `uv_offset [u,v]` omitted when [0,0]; used when `box_uv` is true.
- `visibility` written only as `false`; `export` only as `false`; `shade` only as `false` (default true); `mirror_uv` only as `true`. A missing key means the default (visible, exported, shaded, not mirrored).
- `light_emission` (0-15), `rescale`, `shade_direction_override` are Properties with condition `features: java_cube_shading_properties`, so only appear for formats with that feature (Java Block/Item); absent in Free/Generic Model (unconfirmed which formats have the feature, see Not confirmed).
- `faces`: object keyed `north|east|south|west|up|down`; each face saved as `{ uv: [u1,v1,u2,v2], texture, rotation?, tint?, cullface?, material_name?, enabled? }` (Face.getSaveCopy in js/outliner/abstract/face.ts). `texture` is an INTEGER index into the top-level `textures[]` when saved to a .bbmodel (uuid string only in undo copies), `null` when the face is explicitly untextured, and the key is absent/undefined if unset. Other face keys appear only if different from default (`rotation` 0/90/180/270, `tint` default -1, `cullface` default "", `enabled` default true). UV coordinates are in texture "UV space" (project `resolution` or the texture's `uv_width/uv_height`), not pixels necessarily. For `box_uv: true` cubes the face UVs are still written but are derived from `uv_offset` and cube size.

**mesh**: `type: "mesh"`, `name`, `color`, `origin`, `rotation`, `shading`, `export`, `visibility`, `locked`, `render_order`, `vertices` as an OBJECT `{vertexKey: [x,y,z]}`, `faces` as an object keyed by face id with `{uv: {vertexKey: [u,v]}, vertices: [keys], texture}`, optional `seams`. (Mesh.getSaveCopy in mesh.js.) Vertices are dict-keyed, not a list.

**locator**: `type: "locator"`, `name`, `position [x,y,z]`, `rotation`, `ignore_inherited_scale`, `visibility`, `locked`, `export`, `uuid` (locator.js Properties; saved with the generic getSaveCopy).

**null_object**: `type: "null_object"`, `name`, `position`, `ik_target`, `ik_source`, `ik_pole`, `lock_ik_target_rotation`, `visibility`, `locked`, `uuid` (null_object.js).

### Textures (`textures[]`, Texture.getSaveCopy in js/texturing/textures.js)
Keys: `path` (absolute, may be removed by settings), `relative_path`, `name`, `folder`, `namespace`, `id` (the string id used by the textures list, often the index as a string), `group`, `scope`, `width`, `height` (actual image pixel size; for animated textures height is the whole strip), `uv_width`, `uv_height` (UV space the texture is mapped to; defaults to project resolution), `particle`, `use_as_default`, `layers_enabled`, `sync_to_project`, `file_format` (default "png"), `render_mode` ("default" | "emissive" | "additive" | "layered"), `render_sides` ("auto" | "front" | "double"), `wrap_mode`, `pbr_channel` ("color" default), `fps` (default 7), `force_translucent`, `frame_time` (default 1; ticks per frame), `frame_order_type` ("custom" | "loop" | "backwards" | "back_and_forth"), `frame_order` (string), `frame_interpolate`, `visible`, `internal`, `saved`, `uuid`, `source` (data URI, e.g. `data:image/png;base64,...`; present when the texture is embedded, `internal: true`), optional `layers`. `source` can be absent when only a `path` is stored. Animation is implied by the image being taller than wide by an integer number of frames; there is no explicit frame count key. Note: emissive for BetterModel/Minecraft is not guaranteed to come from `render_mode`; this only sets Blockbench's preview.

### Animations (`animations[]`, Animation.getUndoCopy in js/animations/animation.js)
- Keys: `uuid`, `name`, `loop` ("once" default | "loop" | "hold"), `override` (bool), `length` (seconds, float), `snapping` (int, 10-500, keyframe snap grid per second, default from settings 24), `selected`, `anim_time_update`, `blend_weight`, `start_delay`, `loop_delay` (molang strings, default ""), optional `markers`, `path`/`saved` (Bedrock file formats), `animators`.
- `animators`: object keyed by the node uuid (group, locator, null object) or the literal key `"effects"` for the effect animator. Value `{ name, type, keyframes[] }`, `type` is "bone" | "null_object" | "effect" | "armature_bone". BoneAnimator also writes `rotation_global`, `quaternion_interpolation`. `keyframes` omitted when empty. The `name` is a copy of the node name at save time, can be stale vs `groups[].name`. A key matching no group/element uuid is an orphan animator.
- Channels per animator type (js/animations/timeline_animators.js): bone = `rotation`, `position`, `scale` (transform channels, max 2 data points); null_object = `position`; effect = `particle`, `sound`, `timeline`.
- Keyframe (Keyframe.getUndoCopy(save=true) in js/animations/keyframe.js): `channel`, `data_points[]`, `uuid`, `time` (SECONDS, float), `color` (int, -1 default), `uniform` (scale only), `interpolation` ("linear" default | "catmullrom" | "bezier" | "step"). Bezier-only keys (stripped for non-bezier): `bezier_linked` (default true), `bezier_left_time` [x,y,z] (default [-0.1,-0.1,-0.1]), `bezier_left_value` [x,y,z], `bezier_right_time` (default [0.1,0.1,0.1]), `bezier_right_value`.
- `data_points`: for transform channels `[{x, y, z}]` (one point normally, two when the keyframe has a discontinuity pre/post). Values are Molang-typed: stored as numbers or strings (e.g. `"0"`, `"1.5"`, or an expression like `"math.sin(query.anim_time)"`), so a parser must accept both `int/float` and `str`, and non-numeric strings are valid Molang. Default for omitted axes is "0" (scale "1"). Effect channels use `{effect, locator, script, file, bind_to_actor}` instead.
- Units: positions in model units (1/16 block), rotations in degrees, time in seconds. Position keyframes are offsets from the bone pivot pose, not absolute. Sign convention for position/rotation axes differs between format_version < 5.0 and >= 5.0 (see Versioning).

### Counting hints for the linter
- Bones = entries of `groups[]` (5.0) or group objects in the outliner (4.x). Cubes = `elements` where `type` is "cube" or missing. Meshes/locators/null_objects by `type`.
- Keyframes = sum of `len(animator.keyframes)` over all animators of all animations.
- Texture index validity: every `faces.*.texture` integer must be `< len(textures)`.

## Sources
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/formats/bbmodel.js (FORMATV, processHeader, processCompatibility, compile, parse)
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/outliner/outliner.js (Outliner.toJSON, loadJSON)
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/outliner/types/group.js (Group properties, getChildlessCopy, compile)
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/outliner/types/cube.js (Cube.getSaveCopy, CubeFace properties, Cube Properties)
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/outliner/types/mesh.js, locator.js, null_object.js
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/outliner/abstract/face.ts (Face.getSaveCopy), outliner_element.ts (getSaveCopy)
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/texturing/textures.js (Texture.getSaveCopy, Properties)
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/animations/animation.js, keyframe.js, timeline_animators.js
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/util/property.ts (Property default/copy semantics)
- https://raw.githubusercontent.com/JannisX11/blockbench/master/js/io/project.ts (ModelProject properties list)

## Not confirmed
- No real .bbmodel file from this project or BetterModel was opened; field presence in real files (e.g. whether `groups[]` entries really carry no `children`, exact `id` strings) should be checked by loading a sample with `json.load` and printing top-level keys and one element/group/animator.
- Which model formats have the `java_cube_shading_properties` feature (affects whether `light_emission`/`shade` appear on cubes in Free vs Java Block/Item). Check by saving a cube with light emission in each project type.
- Master moved ahead of release; `format_version` of files from older Blockbench installs (4.x) is inferred from loader migrations only. Exact file-format change history per 4.x minor version was not found as a changelog; only the migration thresholds (3.2, 4.5, 4.10, 5.0) are confirmed from code.
- How BetterModel interprets the fields (which bone naming, which texture `render_mode`, `item` display) was not researched here.
