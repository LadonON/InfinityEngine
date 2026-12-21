package dev.infinityengine.timeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.infinityengine.define.Ticks;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlaybackTest {

    /** Vaelen's tidewake dash curve from Doc.md 5.3, [seconds, blocks]. */
    private static final double[][] DASH = {
        {1.84, 0.1}, {2.0, 1.0}, {2.2, 3.3}, {2.5, 6.8}, {2.8, 10.3}, {3.2, 14.6}, {3.6, 16.3}};

    private static MotionCurve dashCurve() {
        double[] s = new double[DASH.length];
        double[] b = new double[DASH.length];
        for (int i = 0; i < DASH.length; i++) {
            s[i] = DASH[i][0];
            b[i] = DASH[i][1];
        }
        return new MotionCurve(s, b);
    }

    private static Sequence dash(Sequence.OnBlocked onBlocked) {
        Timeline timeline = new Timeline(List.of(new EffectCue(Ticks.of(1.84), "dash", Offset.ZERO)));
        return new Sequence("tidewake_dash", "tidewake_dash", Ticks.of(6.0), timeline, List.of(), dashCurve(), Ticks.of(1.84), onBlocked);
    }

    /** Records what the playback asked for; moves freely until {@code wallAt} blocks. */
    private static class World implements Playback.Actions {
        final double wallAt;
        double travelled;
        final List<String> events = new ArrayList<>();
        final List<Double> distanceByTick = new ArrayList<>();
        int liveFollowEffects;

        World(double wallAt) {
            this.wallAt = wallAt;
        }

        @Override
        public void cue(Cue cue) {
            events.add("cue " + ((EffectCue) cue).effect());
            liveFollowEffects++;
        }

        @Override
        public double move(double blocks) {
            double got = Math.min(blocks, wallAt - travelled);
            travelled += got;
            return got;
        }

        @Override
        public void lockFacing() {
            events.add("lock");
        }

        @Override
        public void endFollowEffects() {
            events.add("end follow");
            liveFollowEffects = 0;
        }

        @Override
        public void strike(int index, DamageWindow window) {
            events.add("strike " + index);
        }
    }

    private static World run(Sequence sequence, double wallAt) {
        World world = new World(wallAt);
        Playback playback = new Playback(sequence);
        playback.start(world);
        world.distanceByTick.add(world.travelled);
        while (!playback.done()) {
            playback.tick(world);
            world.distanceByTick.add(world.travelled);
        }
        return world;
    }

    @Test
    void aCueFiresOnceOnItsTick() {
        List<Integer> fired = new ArrayList<>();
        Timeline timeline = new Timeline(List.of(new EffectCue(54, "slam", Offset.ZERO), new EffectCue(0, "start", Offset.ZERO)));
        Sequence sequence = new Sequence("t", "t", 132, timeline, List.of(), null, Sequence.NEVER, Sequence.OnBlocked.STOP);
        Playback playback = new Playback(sequence);
        Playback.Actions actions = new World(0) {
            @Override
            public void cue(Cue cue) {
                fired.add(playback.tick());
            }
        };
        playback.start(actions);
        while (!playback.done()) {
            playback.tick(actions);
        }
        playback.tick(actions);
        assertEquals(List.of(0, 54), fired, "2.71 s rounds to tick 54; each cue fires once");
    }

    @Test
    void damageWindowsAreOpenOnEveryTickFromStartToEndAndNoOther() {
        HitShape arc = new HitShape(HitShape.Kind.ARC, 5, 180, 0, 0, 6, Offset.ZERO);
        // twin_beat: two blows, 1.28-1.42 s and 3.86-3.96 s
        var first = new DamageWindow(Ticks.of(1.28), Ticks.of(1.42), 6, arc, true);
        var second = new DamageWindow(Ticks.of(3.86), Ticks.of(3.96), 12, arc, true);
        Sequence sequence = new Sequence("t", "t", 156, Timeline.EMPTY, List.of(first, second), null, Sequence.NEVER,
                Sequence.OnBlocked.STOP);
        List<String> open = new ArrayList<>();
        Playback playback = new Playback(sequence);
        Playback.Actions actions = new World(0) {
            @Override
            public void strike(int index, DamageWindow window) {
                open.add(index + "@" + playback.tick());
            }
        };
        playback.start(actions);
        while (!playback.done()) {
            playback.tick(actions);
        }
        assertEquals(List.of("0@26", "0@27", "0@28", "1@77", "1@78", "1@79"), open);
    }

    @Test
    void attacksAimUntilJustBeforeTheirFirstBlowUnlessFacingLocks() {
        HitShape arc = new HitShape(HitShape.Kind.ARC, 5, 180, 0, 0, 6, Offset.ZERO);
        var blow = new DamageWindow(40, 44, 8, arc, true);
        Sequence aimed = new Sequence("t", "t", 92, Timeline.EMPTY, List.of(blow), null, Sequence.NEVER, Sequence.OnBlocked.STOP);
        assertEquals(34, aimed.aimUntilTick(6));
        Sequence locked = new Sequence("t", "t", 92, Timeline.EMPTY, List.of(blow), null, 37, Sequence.OnBlocked.STOP);
        assertEquals(37, locked.aimUntilTick(6));
        Sequence harmless = new Sequence("t", "t", 92, Timeline.EMPTY, List.of(), null, Sequence.NEVER, Sequence.OnBlocked.STOP);
        assertEquals(Sequence.NEVER, harmless.aimUntilTick(6));
    }

    @Test
    void theDashFollowsItsCurveWithinATenthOfABlock() {
        World world = run(dash(Sequence.OnBlocked.STOP), Double.MAX_VALUE);
        for (double[] point : DASH) {
            int tick = Ticks.of(point[0]);
            double travelled = world.distanceByTick.get(tick);
            assertEquals(point[1], travelled, 0.1, "at " + point[0] + " s (tick " + tick + ")");
        }
        assertEquals(16.3, world.travelled, 1e-9);
        assertEquals(List.of("lock", "cue dash"), world.events);
    }

    @Test
    void aBlockedDashStopsAndEndsItsEffect() {
        World world = run(dash(Sequence.OnBlocked.STOP), 5.0);
        assertEquals(5.0, world.travelled, 1e-9);
        assertEquals(List.of("lock", "cue dash", "end follow"), world.events);
        assertEquals(0, world.liveFollowEffects);
        int firstStill = world.distanceByTick.indexOf(5.0);
        assertTrue(world.distanceByTick.subList(firstStill, world.distanceByTick.size()).stream().allMatch(d -> d == 5.0),
                "no movement after the stop");
    }

    @Test
    void aSlidingDashKeepsItsEffect() {
        World world = run(dash(Sequence.OnBlocked.SLIDE), 5.0);
        assertEquals(List.of("lock", "cue dash"), world.events);
    }

    @Test
    void offsetsTurnWithTheMob() {
        double[] north = new Offset(6.25, -0.06, 0).rotate(180);
        assertEquals(-0.06, north[0], 1e-9, "facing north, right is east (+x), so -0.06 right is west");
        assertEquals(-6.25, north[2], 1e-9);
        double[] east = new Offset(1, 0, 0).rotate(-90);
        assertEquals(1, east[0], 1e-9);
        double[] rightOfSouth = new Offset(0, 1, 0).rotate(0);
        assertEquals(-1, rightOfSouth[0], 1e-9, "facing south (+z), right hand is west (-x)");
    }
}
