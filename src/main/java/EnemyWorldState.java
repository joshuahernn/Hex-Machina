import com.badlogic.gdx.utils.IntSet;

/** The living robots, airborne enemy shots and weapons on the floor in one host update. */
public class EnemyWorldState {
    public int partySize = 1; // Peak simultaneous players in the host's run.
    public Robot[] robots = {};
    public Shot[] shots = {};
    public BossState[] bosses = {};
    public BossState.Key[] keys = {};
    public FloorWeapon[] weapons = {};
    public int gatesOpen; // how many of the map's gates are open, counting from the bottom of the map
    public FloorPowerup[] powerups = {};
    public int[] chests = {};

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

    public static class FloorWeapon {
        public int id;
        public Weapon weapon;
        public float x, y, rotation;
    }

    public boolean isValid() {
        if (partySize < 1 || partySize > Networking.MAX_PLAYERS) return false;
        PartyDifficulty difficulty = PartyDifficulty.forSize(partySize);
        if (robots == null || shots == null || gatesOpen < 0 || !BossState.areValid(bosses, keys, difficulty)) return false;
        IntSet ids = new IntSet();
        for (Robot robot : robots) {
            if (robot == null || robot.type == null || robot.id < 0 || !ids.add(robot.id)
                    || !Float.isFinite(robot.x) || !Float.isFinite(robot.y) || !Float.isFinite(robot.lookAngle)
                    || !(robot.health > 0f && robot.health <= robot.type.maxHealth * difficulty.robotHealth)
                    || !(robot.shield >= 0f && robot.shield <= robot.type.maxShield * difficulty.robotHealth)
                    || !nonnegative(robot.walkTime) || !nonnegative(robot.hurtTime) || !nonnegative(robot.awareness)
                    || robot.attackFrame < Enemy.NOT_ATTACKING || robot.attackFrame > Enemy.RECOVER) return false;
        }
        for (Shot shot : shots) {
            if (shot == null || shot.sprite == null || !Float.isFinite(shot.x) || !Float.isFinite(shot.y)
                    || !Float.isFinite(shot.height) || !Float.isFinite(shot.rotation)
                    || !nonnegative(shot.flown) || !nonnegative(shot.time)) return false;
        }
        if (weapons == null) return false;
        for (FloorWeapon weapon : weapons) {
            if (weapon == null || weapon.weapon == null || !Float.isFinite(weapon.x) || !Float.isFinite(weapon.y)
                    || !Float.isFinite(weapon.rotation)) return false;
        }

        if (powerups == null || chests == null) return false;
        for (FloorPowerup pickup : powerups) {
            if (pickup == null || pickup.powerup == null || !Float.isFinite(pickup.x) || !Float.isFinite(pickup.y)) return false;
        }

        for (int chest : chests) {
            if (chest < 0) return false;
        }

        return true;
    }

    public static class FloorPowerup {
        public int id;
        public Powerup powerup;
        public float x, y;
    }

    private static boolean nonnegative(float value) {
        return value >= 0f && Float.isFinite(value);
    }
}
