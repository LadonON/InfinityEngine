package dev.infinityengine.mob;

import dev.infinityengine.define.HeldItem;
import dev.infinityengine.define.HitPart;
import dev.infinityengine.define.Look;
import dev.infinityengine.engine.ModelEngine;
import dev.infinityengine.timeline.LookCue;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import org.bukkit.inventory.EntityEquipment;

/** What one mob holds and shows now, and which of its parts are broken. Main thread only. */
public final class Appearance {
    private final MobInstance mob;
    /** The look it goes back to when an attack ends. */
    private Look normal;
    private Look now;
    private final Set<String> broken = new LinkedHashSet<>();

    Appearance(MobInstance mob) {
        this.mob = mob;
        this.normal = mob.definition().look();
        this.now = normal;
    }

    public void change(LookCue cue) {
        if (cue.keep()) {
            normal = cue.apply(normal);
        }
        show(cue.apply(now));
    }

    /** The attack that changed it is over. */
    public void revert() {
        show(normal);
    }

    private void show(Look look) {
        if (look.equals(now)) {
            return;
        }
        boolean items = !look.right().equals(now.right()) || !look.left().equals(now.left());
        now = look;
        if (items) {
            equip();
            mob.model().refreshItems();
        }
        mob.model().hidden(hidden());
    }

    /** Puts the whole look on {@code model}, for one that was only just attached. */
    void dress(ModelEngine.Handle model) {
        if (!now.right().equals(HeldItem.NONE) || !now.left().equals(HeldItem.NONE)) {
            equip();
            model.refreshItems();
        }
        Set<String> hidden = hidden();
        if (!hidden.isEmpty()) {
            model.hidden(hidden);
        }
    }

    private void equip() {
        EntityEquipment equipment = mob.entity().getEquipment();
        equipment.setItemInMainHand(now.right().stack());
        equipment.setItemInOffHand(now.left().stack());
    }

    public Set<String> broken() {
        return Set.copyOf(broken);
    }

    void broken(Set<String> parts) {
        broken.addAll(parts);
    }

    /** The bones broken parts have taken with them. */
    Set<String> lost() {
        Set<String> lost = new HashSet<>();
        for (String part : broken) {
            HitPart definition = mob.definition().hitbox().parts().get(part);
            if (definition != null && definition.breaks() != null) { // mob.yml may have changed since it broke
                lost.addAll(definition.breaks().hide());
            }
        }
        return lost;
    }

    private Set<String> hidden() {
        return now.hiding(lost()).hidden();
    }
}
