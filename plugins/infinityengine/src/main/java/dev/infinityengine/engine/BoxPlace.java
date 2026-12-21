package dev.infinityengine.engine;

import java.util.List;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * Where a hitbox belongs on a bone that turns.
 *
 * <p>The client draws a bone's cubes at {@code pivot + turn * offset}. BetterModel 3.8.0 puts the hitbox at
 * {@code turn * (pivot + offset)}, with a {@code turn} that leaves out the bones above, so a raised hand's box was
 * up to 3.3 blocks off (RenderedBone$BoneStateHandler.worldPosition and BoneMovement.lerp). This takes the pivot
 * back out of BetterModel's answer and puts the box where the client draws it.
 */
final class BoxPlace {

    private BoxPlace() {
    }

    /**
     * What BetterModel says about a bone.
     *
     * @param position its worldPosition with no offset, in blocks from the model's origin
     * @param turn the rotation it used for that
     * @param size the bone's own scale
     * @param root the pivot of the model's root bone
     * @param scale the whole model's scale
     * @param pitch radians the model is turned about x
     * @param yaw radians the model is turned about y
     */
    record Reading(Vector3fc position, Quaternionf turn, Vector3fc size, Vector3fc root, float scale, float pitch,
            float yaw) {
    }

    /**
     * The middle of the box, in blocks from the model's origin, or null if the bone is scaled away to nothing.
     *
     * @param turns each bone's own rotation, from the root down to this bone
     * @param middle the box's middle, from the bone's pivot
     */
    static Vector3f middle(Reading bone, List<Quaternionf> turns, Vector3fc middle) {
        Vector3fc size = bone.size();
        if (bone.scale() == 0 || size.x() == 0 || size.y() == 0 || size.z() == 0) {
            return null;
        }
        Vector3f pivot = new Vector3f(bone.position()).rotateY(bone.yaw()).rotateX(bone.pitch())
                .div(bone.scale()).sub(bone.root()).div(size)
                .rotate(new Quaternionf(bone.turn()).conjugate());
        Quaternionf turn = new Quaternionf();
        turns.forEach(turn::mul);
        return new Vector3f(middle).mul(size).rotate(turn).add(pivot).add(bone.root()).mul(bone.scale())
                .rotateX(-bone.pitch()).rotateY(-bone.yaw());
    }
}
