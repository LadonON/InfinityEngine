package dev.infinityengine.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.infinityengine.define.Anchor;
import dev.infinityengine.define.EffectDefinition;
import dev.infinityengine.engine.ModelEngine;
import java.lang.reflect.Proxy;
import java.util.Map;
import org.bukkit.Location;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** The per-mob display cap, with Vaelen's real part counts. */
class DisplayCapTest {

    private static final Map<String, Integer> PARTS = Map.of("slam", 114, "shockwave", 153, "transition", 253,
            "swing", 20);
    private static final int BOSS = 46;

    private final Object vaelen = new Object();
    private final Object other = new Object();
    private WorldMock world;
    private EffectManager effects;

    @BeforeEach
    void setUp() {
        world = MockBukkit.mock().addSimpleWorld("world");
        effects = new EffectManager(engine(), 60, 300);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    private static ModelEngine engine() {
        ModelEngine.Handle handle = (ModelEngine.Handle) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(),
                new Class<?>[] {ModelEngine.Handle.class}, (proxy, method, args) -> null);
        return (ModelEngine) Proxy.newProxyInstance(ModelEngine.class.getClassLoader(), new Class<?>[] {ModelEngine.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "bones" -> PARTS.get((String) args[0]);
                    case "place" -> handle;
                    default -> null;
                });
    }

    private EffectManager.Live spawn(String model, Object mob) {
        EffectDefinition effect = new EffectDefinition(model, model, model, 40, Anchor.WORLD);
        return effects.spawn(effect, new Location(world, 0, 64, 0), 0, null, null, -1, mob, BOSS);
    }

    private int displays() {
        return BOSS + effects.live().stream().mapToInt(l -> PARTS.get(l.definition().model())).sum();
    }

    @Test
    void effectsUnderTheCapAllPlay() {
        spawn("swing", vaelen);
        spawn("slam", vaelen);

        assertEquals(2, effects.count());
        assertEquals(180, displays());
        assertEquals(0, effects.capped());
    }

    @Test
    void aBiggerEffectEndsTheSmallerOnesFirst() {
        spawn("swing", vaelen);
        spawn("slam", vaelen); // 46 + 20 + 114 = 180

        spawn("shockwave", vaelen); // needs 153: the swing goes (46 + 114 + 153 = 313 is still over), then the slam

        assertEquals(1, effects.count());
        assertEquals("shockwave", effects.live().getFirst().definition().model());
        assertEquals(2, effects.capped());
    }

    @Test
    void theNewEffectIsSkippedWhenOnlyBiggerOnesAreOnScreen() {
        spawn("shockwave", vaelen); // 46 + 153 = 199

        assertThrows(IllegalStateException.class, () -> spawn("slam", vaelen)); // 313, and the slam is the smaller

        assertEquals(1, effects.count());
        assertEquals("shockwave", effects.live().getFirst().definition().model());
        assertEquals(1, effects.capped());
    }

    @Test
    void nothingIsEndedForAnEffectThatStillWouldNotFit() {
        effects = new EffectManager(engine(), 60, 250);
        spawn("swing", vaelen);

        assertThrows(IllegalStateException.class, () -> spawn("transition", vaelen)); // 46 + 253 = 299 even alone

        assertEquals(1, effects.count(), "the swing is kept");
    }

    @Test
    void theTransitionFitsUnderThreeHundredOnceTheSwingEnds() {
        spawn("swing", vaelen);

        spawn("transition", vaelen); // 46 + 253 + 20 = 319: the swing goes

        assertEquals(299, displays());
    }

    @Test
    void eachMobHasItsOwnCap() {
        spawn("shockwave", vaelen);
        spawn("shockwave", other);

        assertEquals(2, effects.count());
        assertEquals(0, effects.capped());
    }

    @Test
    void effectsStartedByCommandAreNotCapped() {
        EffectDefinition transition = new EffectDefinition("transition", "transition", "transition", 40, Anchor.WORLD);
        effects.spawn(transition, new Location(world, 0, 64, 0), 0, null, null, -1, null, 0);
        effects.spawn(transition, new Location(world, 0, 64, 0), 0, null, null, -1, null, 0);

        assertEquals(2, effects.count());
    }
}
