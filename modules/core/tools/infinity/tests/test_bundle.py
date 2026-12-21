import hashlib
import json
import sys
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from infinity import InfinityError, bundle  # noqa: E402


class BundlePackTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.root = Path(folder.name)
        self.source = self.root / "resourcepacks/mobs"
        self.overlay = self.root / "resourcepacks/infinityengine"
        self.put(self.source, "pack.mcmeta", {"pack": {"pack_format": 97}})
        for name in ("arena_enter", "arena_close"):
            self.put(self.overlay, f"assets/infinityengine/items/{name}.json", {})

    def put(self, root, name, contents):
        path = root / name
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(contents if isinstance(contents, bytes) else json.dumps(contents).encode())

    def pack(self):
        return bundle.assemble_pack(self.root, ["hound"], ["arena-menu"], 97, "0.4.0")

    def test_pack_selection_follows_references_without_including_other_models(self):
        self.put(self.source, "assets/bettermodel/items/model/hound_head.json", {
            "model": {"type": "model", "model": "bettermodel:model/hound_head"},
        })
        self.put(self.source, "assets/bettermodel/models/model/hound_head.json", {
            "parent": "minecraft:item/generated", "textures": {"layer0": "bettermodel:item/hound"},
        })
        self.put(self.source, "assets/bettermodel/textures/item/hound.png", b"pixels")
        self.put(self.source, "assets/bettermodel/textures/item/hound.png.mcmeta", {"animation": {}})
        self.put(self.source, "assets/bettermodel/items/model/demo_head.json", {})

        contents = self.pack()

        self.assertIn("assets/bettermodel/models/model/hound_head.json", contents)
        self.assertIn("assets/bettermodel/textures/item/hound.png.mcmeta", contents)
        self.assertNotIn("assets/bettermodel/items/model/demo_head.json", contents)
        self.assertEqual(json.loads(contents["pack.mcmeta"])["pack"]["max_format"], 97)

    def test_missing_asset_rejects_bundle(self):
        self.put(self.source, "assets/bettermodel/items/model/hound_head.json", {
            "model": {"type": "model", "model": "bettermodel:model/absent"},
        })
        with self.assertRaisesRegex(InfinityError, "missing asset"):
            self.pack()

    def test_pack_zip_is_deterministic(self):
        a, b = self.root / "a.zip", self.root / "b.zip"
        bundle.write_zip(a, {"two": b"b", "one": b"a"})
        bundle.write_zip(b, {"one": b"a", "two": b"b"})
        self.assertEqual(bundle.digest(a, "sha256"), hashlib.sha256(b.read_bytes()).hexdigest())

    def test_existing_bundled_jar_cannot_be_its_own_input(self):
        plugin = self.root / "bundled.jar"
        with ZipFile(plugin, "w") as jar:
            jar.writestr("bundle/manifest.properties", b"version=0.4.0")
        with self.assertRaisesRegex(InfinityError, "Gradle plugin JAR"):
            bundle.read_jar(plugin)

    def test_only_test_attacks_are_removed_from_release_definitions(self):
        definition = ("attacks:\n  bite:\n    damage: 5\n  test_beam:\n    damage: 1\n"
                      "  sweep:\n    damage: 8\n  test_wave:\n    damage: 1\n"
                      "phases:\n  test_phase:\n    health: 10\n")
        self.assertEqual(bundle.without_test_attacks(definition),
                         "attacks:\n  bite:\n    damage: 5\n  sweep:\n    damage: 8\n"
                         "phases:\n  test_phase:\n    health: 10\n")
