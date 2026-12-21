package dev.infinityengine.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.destroystokyo.paper.entity.ai.MobGoals;
import dev.infinityengine.define.DefinitionRegistry;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.mob.Fakes;
import dev.infinityengine.mob.MobInstance;
import dev.infinityengine.mob.MobManager;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Location;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

/** Who sees a boss bar or a nametag, and when it goes away (Doc.md 8.9). The pup stands at 0, 64, 0. */
class MobHudTest {
    private static final Map<String, Integer> ANIMATIONS = Map.of("idle", 80, "death", 30);
    private static final String PUP = """
            id: pup
            base: husk
            model: any
            display-name: Pup
            hitbox: { width: 1.0, height: 2.0 }
            walk-speed: 4
            stats: { health: 100, armor: 0, knockback-resistance: 0 }
            """;
    private static final String BOSS = PUP + "bar: { range: 48 }\n";

    private WorldMock world;
    private ServerMock server;
    private DefinitionRegistry definitions;
    private MobManager mobs;
    private MobHud hud;
    /** Every text a nametag bone was given, in order. */
    private final List<Component> tags = new ArrayList<>();
    private boolean hasTagBone = true;

    @BeforeEach
    @SuppressWarnings("unchecked") // ServerMock.getBanList, seen again by subclassing it
    void setUp() {
        server = MockBukkit.mock(new ServerMock() {
            @Override
            public MobGoals getMobGoals() { // not implemented in MockBukkit
                return Fakes.inert(MobGoals.class, ANIMATIONS);
            }
        });
        world = new Fakes.LenientWorld();
        world.setName("world");
        server.addWorld(world);
        definitions = new DefinitionRegistry(Path.of("unused"), m -> Optional.of(ANIMATIONS));
        Plugin plugin = MockBukkit.createMockPlugin();
        mobs = new MobManager(plugin, engine(), definitions, 20);
        hud = new MobHud(mobs);
        server.getPluginManager().registerEvents(hud, plugin);
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** An engine whose models record the nametag texts they are given. */
    private ModelEngine engine() {
        ModelEngine inert = Fakes.inert(ModelEngine.class, ANIMATIONS);
        return proxy(ModelEngine.class, (proxy, method, args) ->
                method.getReturnType() == ModelEngine.Handle.class ? handle() : method.invoke(inert, args));
    }

    private ModelEngine.Handle handle() {
        ModelEngine.Handle inert = Fakes.inert(ModelEngine.Handle.class, ANIMATIONS);
        return proxy(ModelEngine.Handle.class, (proxy, method, args) -> {
            if (method.getName().equals("nametag")) {
                tags.add((Component) args[0]);
                return hasTagBone;
            }
            return method.invoke(inert, args);
        });
    }

    private static <T> T proxy(Class<T> type, InvocationHandler calls) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, calls));
    }

    /** What /ie refresh does with an edited mob.yml. */
    private void refresh(String yaml) {
        definitions.apply(Map.of("mobs/pup/mob.yml", yaml));
        assertTrue(definitions.errors().isEmpty(), definitions.errors().toString());
        mobs.restoreLoaded();
    }

    private MobInstance spawn(String yaml) {
        refresh(yaml);
        return mobs.spawn(definitions.get("pup").orElseThrow(), new Location(world, 0, 64, 0), true);
    }

    private PlayerMock playerAt(double x) {
        PlayerMock player = server.addPlayer();
        player.teleport(new Location(world, x, 64, 0));
        return player;
    }

    private static boolean seesBar(PlayerMock player) {
        return player.activeBossBars().iterator().hasNext();
    }

    private String lastTag() {
        return PlainTextComponentSerializer.plainText().serialize(tags.getLast());
    }

    @Test
    void barFollowsRange() {
        spawn(BOSS);
        PlayerMock player = playerAt(48);
        hud.tick();
        assertTrue(seesBar(player));
        player.teleport(new Location(world, 48.5, 64, 0));
        hud.tick();
        assertFalse(seesBar(player));
        player.teleport(new Location(world, 5, 64, 0));
        hud.tick();
        assertTrue(seesBar(player));
    }

    @Test
    void barGoesWhenThePlayerDiesOrLeavesTheWorldOrQuits() {
        spawn(BOSS);
        PlayerMock dies = playerAt(5);
        PlayerMock travels = playerAt(5);
        PlayerMock quits = playerAt(5);
        hud.tick();
        assertEquals(3, hud.viewers());
        dies.setHealth(0);
        travels.teleport(new Location(server.addSimpleWorld("other"), 5, 64, 0));
        hud.tick();
        assertFalse(seesBar(dies));
        assertFalse(seesBar(travels));
        quits.disconnect();
        assertEquals(0, hud.viewers(), "at once, not on the next tick");
    }

    @Test
    void barGoesWithTheMobAndWhenThePluginStops() {
        MobInstance mob = spawn(BOSS);
        PlayerMock player = playerAt(5);
        hud.tick();
        mobs.remove(mob);
        hud.tick();
        assertFalse(seesBar(player));
        assertEquals(0, hud.bars());

        spawn(BOSS);
        hud.tick();
        assertTrue(seesBar(player));
        hud.closeAll();
        assertFalse(seesBar(player));
    }

    @Test
    void duelOnlyShowsTheBarToTheTargetAlone() {
        MobInstance mob = spawn(PUP + "bar: { duel-only: true }\n");
        PlayerMock target = playerAt(5);
        PlayerMock watcher = playerAt(5);
        hud.tick();
        assertEquals(0, hud.viewers(), "no target yet");
        Fakes.target(mob, target);
        hud.tick();
        assertTrue(seesBar(target));
        assertFalse(seesBar(watcher));
    }

    @Test
    void refreshGivesALiveMobABarAndTakesItsNametag() {
        spawn(PUP);
        PlayerMock player = playerAt(5);
        hud.tick();
        assertEquals(1, hud.nametags());
        refresh(BOSS);
        hud.tick();
        assertTrue(seesBar(player));
        assertEquals("", lastTag());
        assertEquals(0, hud.nametags());
    }

    @Test
    void refreshTakesALiveMobsBarAndGivesItANametag() {
        spawn(BOSS);
        PlayerMock player = playerAt(5);
        hud.tick();
        refresh(PUP);
        hud.tick();
        assertFalse(seesBar(player));
        assertEquals(0, hud.bars());
        assertEquals("Pup\n100 / 100", lastTag());
    }

    @Test
    void aPhaseWithoutANameKeepsTheOneBeforeIt() {
        MobInstance mob = spawn(PUP + """
                phases:
                  - { at-health: 60, model: any, animation: idle, swap-at: 0, display-name: Second }
                  - { at-health: 30, model: any, animation: idle, swap-at: 0 }
                """);
        assertEquals("Pup", mob.definition().displayName(1));
        assertEquals("Second", mob.definition().displayName(2));
        assertEquals("Second", mob.definition().displayName(3));
    }

    @Test
    void nametagColourFollowsTheHealthNotTheRoundedNumber() {
        MobInstance mob = spawn(PUP);
        mob.entity().setHealth(50.4);
        hud.tick();
        assertEquals(NamedTextColor.GREEN, tags.getLast().children().getLast().color());
        mob.entity().setHealth(49.6);
        hud.tick();
        assertEquals("Pup\n50 / 100", lastTag());
        assertEquals(NamedTextColor.YELLOW, tags.getLast().children().getLast().color());
        mob.entity().setHealth(24);
        hud.tick();
        assertEquals(NamedTextColor.RED, tags.getLast().children().getLast().color());
    }

    @Test
    void nametagIsSentOnlyWhenItChanges() {
        spawn(PUP);
        for (int i = 0; i < 20; i++) {
            hud.tick();
        }
        assertEquals(1, tags.size());
    }

    @Test
    void aModelWithoutANametagBoneIsAskedOnce() {
        hasTagBone = false;
        spawn(PUP);
        for (int i = 0; i < 20; i++) {
            hud.tick();
        }
        assertEquals(1, tags.size());
        assertEquals(0, hud.nametags());
    }
}
