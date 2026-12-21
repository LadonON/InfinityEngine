package dev.infinityengine.place;

/** A model placed permanently in a world. Props have no entity; they come back from placements.yml. */
public record Prop(String id, String model, String world, double x, double y, double z, float yaw, float scale,
                   String animation) {

    public Prop moved(String world, double x, double y, double z, float yaw) {
        return new Prop(id, model, world, x, y, z, yaw, scale, animation);
    }
}
