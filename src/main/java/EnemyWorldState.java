import com.badlogic.gdx.utils.IntSet;

/** The living robots and airborne enemy shots in one host update. */
public class EnemyWorldState {
    public Robot[] robots = {};
    public Shot[] shots = {};
    public BossState[] bosses = {};
    public BossState.Key[] keys = {};
    public int gatesOpen; // how many of the map's gates are open, counting from the bottom of the map

    public static class Robot {
        public int id; // Original spawn tile, flattened using the map width.
        public EnemyType type;
        public float x, y, lookAngle;
        public float health, shield, hurtTime, awareness;
        public boolean moving, zoneShown, noticing;
        public float walkTime;
        public int attackFrame = Enemy.NOT_ATTACKING;
    }

    public static class Shot {
        public EffectType sprite;
        public float x, y, height, rotation, flown, time;
        public boolean behindHeroes;
    }

    public boolean isValid() {
        if (robots == null || shots == null || gatesOpen < 0 || !BossState.areValid(bosses, keys)) return false;
        IntSet ids = new IntSet();
        for (Robot robot : robots) {
            if (robot == null || robot.type == null || robot.id < 0 || !ids.add(robot.id)
                    || !Float.isFinite(robot.x) || !Float.isFinite(robot.y) || !Float.isFinite(robot.lookAngle)
                    || !(robot.health > 0f && robot.health <= robot.type.maxHealth)
                    || !(robot.shield >= 0f && robot.shield <= robot.type.maxShield)
                    || !nonnegative(robot.walkTime) || !nonnegative(robot.hurtTime) || !nonnegative(robot.awareness)
                    || robot.attackFrame < Enemy.NOT_ATTACKING || robot.attackFrame > Enemy.RECOVER) return false;
        }
        for (Shot shot : shots) {
            if (shot == null || shot.sprite == null || !Float.isFinite(shot.x) || !Float.isFinite(shot.y)
                    || !Float.isFinite(shot.height) || !Float.isFinite(shot.rotation)
                    || !nonnegative(shot.flown) || !nonnegative(shot.time)) return false;
        }
        return true;
    }

    private static boolean nonnegative(float value) {
        return value >= 0f && Float.isFinite(value);
    }
}
