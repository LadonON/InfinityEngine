package dev.infinityengine.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.junit.jupiter.api.Test;

class BoxPlaceTest {

    private static final Vector3f ROOT = new Vector3f(0, 0.5f, 0);
    private static final Vector3f PIVOT = new Vector3f(0.6f, 2.4f, -0.3f);
    private static final Vector3f MIDDLE = new Vector3f(0.1f, -0.8f, 0.2f);
    private static final float SCALE = 1.5f, PITCH = 0.2f, YAW = 2.1f;

    /** What BetterModel answers for a bone at PIVOT: the pivot is turned along with everything else. */
    private static BoxPlace.Reading reading(Quaternionf used, Vector3f size) {
        Vector3f position = new Vector3f(PIVOT).rotate(used).mul(size).add(ROOT).mul(SCALE).rotateX(-PITCH).rotateY(-YAW);
        return new BoxPlace.Reading(position, used, size, ROOT, SCALE, PITCH, YAW);
    }

    /** Where the client draws the middle of the cubes. */
    private static Vector3f drawn(Quaternionf turn, Vector3f size) {
        return new Vector3f(MIDDLE).mul(size).rotate(turn).add(PIVOT).add(ROOT).mul(SCALE).rotateX(-PITCH).rotateY(-YAW);
    }

    private static void near(Vector3f want, Vector3f got) {
        assertEquals(0, want.distance(got), 1e-4, "wanted " + want + ", got " + got);
    }

    @Test
    void aBoneThatDoesNotTurnStaysWhereItWas() {
        Vector3f one = new Vector3f(1);
        near(drawn(new Quaternionf(), one), BoxPlace.middle(reading(new Quaternionf(), one), List.of(new Quaternionf()), MIDDLE));
    }

    @Test
    void aTurnedBoneUsesEveryTurnAboveIt() {
        Quaternionf body = new Quaternionf().rotateY(0.7f);
        Quaternionf arm = new Quaternionf().rotateZYX(0.3f, -0.4f, 2.2f);
        Vector3f one = new Vector3f(1);
        // BetterModel blends with the arm's own turn alone.
        Vector3f got = BoxPlace.middle(reading(arm, one), List.of(body, arm), MIDDLE);
        near(drawn(new Quaternionf(body).mul(arm), one), got);
    }

    @Test
    void theBoxFollowsAScaledBone() {
        Quaternionf turn = new Quaternionf().rotateX(1.1f);
        Vector3f size = new Vector3f(2);
        Vector3f position = new Vector3f(PIVOT).rotate(turn).mul(size).add(ROOT).mul(SCALE).rotateX(-PITCH).rotateY(-YAW);
        near(drawn(turn, size), BoxPlace.middle(new BoxPlace.Reading(position, turn, size, ROOT, SCALE, PITCH, YAW),
                List.of(turn), MIDDLE));
    }

    @Test
    void aBoneScaledAwayHasNoPlace() {
        assertNull(BoxPlace.middle(reading(new Quaternionf(), new Vector3f(0, 1, 1)), List.of(), MIDDLE));
    }
}
