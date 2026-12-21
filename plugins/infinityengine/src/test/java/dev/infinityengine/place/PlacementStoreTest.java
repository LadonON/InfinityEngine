package dev.infinityengine.place;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PlacementStoreTest {

    @Test
    void propsSurviveSaveAndLoad(@TempDir Path dir) throws Exception {
        List<Prop> props = List.of(
                new Prop("a1b2c3d4", "vaelen_phase1", "world", 0.5, 120, -3.25, 180, 1.5f, "idle"),
                new Prop("e5f6a7b8", "vaelen_vfx_slam", "world_nether", -10, 64, 10, 0, 1, null));
        PlacementStore store = new PlacementStore(dir.resolve("placements.yml"));
        store.save(props);
        assertEquals(props, store.load());
    }

    @Test
    void missingFileMeansNoProps(@TempDir Path dir) throws Exception {
        assertEquals(List.of(), new PlacementStore(dir.resolve("none.yml")).load());
    }
}
