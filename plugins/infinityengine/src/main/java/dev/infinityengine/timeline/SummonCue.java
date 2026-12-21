package dev.infinityengine.timeline;

/**
 * The mob calls others to its side (Doc.md 8.7).
 *
 * @param mob an Infinity Engine mob id, or a vanilla one such as {@code minecraft:zombie}
 * @param offset the spot they gather round, from the summoner's feet
 * @param ring blocks from that spot they stand, spread evenly; 0 puts them on it
 * @param limit how many of {@code mob} this summoner may have alive at once
 * @param shareTarget they fight whoever the summoner fights, while it has a target
 * @param diesWithOwner they go when the summoner dies; otherwise they stay, on their own
 * @param effect effect where each one appears, or null
 */
public record SummonCue(int tick, String mob, int count, Offset offset, double ring, int limit, boolean shareTarget,
        boolean diesWithOwner, String effect) implements Cue {

    public boolean vanilla() {
        return mob.indexOf(':') >= 0;
    }
}
