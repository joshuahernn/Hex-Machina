/**
 * One boss is the host, so it sends itself to other players to draw it. It carries the
 * warning the boss is showing on the floor too, so everyone sees where a blow will land.
 */
public class BossState {
    /** A key a boss dropped, lying on the floor until a hero picks it up. */
    public static class Key {
        public float x, y;
        public int gate; // which of the map's gates it opens, counting from the bottom of the map
        public float wait; // seconds before it can be picked up, so it is seen to drop first
    }

    public int id; // which of the map's boss spawns it came from, counting from the bottom of the map
    public BossType type;
    public float x, y, lookAngle;
    public float health, hurtTime, walkTime;
    public boolean moving, awake;
    public int pose = Boss.NO_POSE;
    public int warningKind = Boss.WARNING_NONE;
    public float warningX, warningY, warningRadius, warningAngle, warningLength, warningProgress;
    public float[] spots = {}; // the spots a warning marks: x then y of each
    public float[] orbs = {}; // what an attack has left loose in the room: x then y of the floor under each
    public int ringSequence, seekerSequence; // the Archon can cast several times without changing pose

    public static boolean areValid(BossState[] bosses, Key[] keys, PartyDifficulty difficulty) {
        if (bosses == null || keys == null) return false;
        for (BossState boss : bosses) {
            if (boss == null || boss.type == null || boss.id < 0 || boss.ringSequence < 0 || boss.seekerSequence < 0
                    || !Float.isFinite(boss.x) || !Float.isFinite(boss.y) || !Float.isFinite(boss.lookAngle)
                    || !(boss.health >= 0f && boss.health <= boss.type.maxHealth * difficulty.bossHealth)
                    || !nonnegative(boss.hurtTime) || !nonnegative(boss.walkTime)
                    || boss.pose < Boss.NO_POSE || boss.pose >= Boss.MAX_POSES
                    || boss.warningKind < Boss.WARNING_NONE || boss.warningKind > Boss.WARNING_SPOTS
                    || boss.spots == null || boss.spots.length > Boss.MAX_SPOTS * 2 || boss.spots.length % 2 != 0 || !allFinite(boss.spots)
                    || boss.orbs == null || boss.orbs.length > Boss.MAX_SPOTS * 2 || boss.orbs.length % 2 != 0 || !allFinite(boss.orbs)
                    || !Float.isFinite(boss.warningX) || !Float.isFinite(boss.warningY) || !Float.isFinite(boss.warningAngle)
                    || !nonnegative(boss.warningRadius) || !nonnegative(boss.warningLength) || !nonnegative(boss.warningProgress)) {
                return false;
            }
        }
        for (Key key : keys) {
            if (key == null || !Float.isFinite(key.x) || !Float.isFinite(key.y) || !Float.isFinite(key.wait) || key.gate < 0) return false;
        }
        return true;
    }

    private static boolean allFinite(float[] values) {
        for (float value : values) {
            if (!Float.isFinite(value)) return false;
        }
        return true;
    }

    private static boolean nonnegative(float value) {
        return value >= 0f && Float.isFinite(value);
    }
}
