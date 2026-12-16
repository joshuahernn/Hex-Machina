import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;

/**
 * First stage boss: a heavy guard robot with a two-handed hammer. It walks the
 * heroes down and picks an attack by how far away they are. Every attack shows a warning on
 * the floor while it winds up.
 *
 *  - Slam, up close: the hammer comes down on a circle in front of it.
 *  - Charge, from a distance: run in a straight line. If run leads into a wall or a pillar
 *    the boss is stunned for a little while.
 *  - Sweep, (second phase): it swings the hammer in a full circle round itself.
 *  - After its opening attack it raises the hammer to call in lancers and gunners.
 *  - (third phase) a charge that stops short of a wall is followed at once by another.
 */
public class WardenBoss extends Boss {
    // rows of the attack sheet
    private static final int POSE_SLAM_LIFT = 0;
    private static final int POSE_SLAM_HIGH = 1;
    private static final int POSE_SLAM_DOWN = 2;
    private static final int POSE_SLAM_BACK = 3;
    private static final int POSE_CHARGE_BRACE = 4;
    private static final int POSE_CHARGE_RUN_A = 5;
    private static final int POSE_CHARGE_RUN_B = 6;
    private static final int POSE_REEL = 7;
    private static final int POSE_SWEEP = 8;

    private static final float PAUSE_BETWEEN_ATTACKS = 0.9f; // Seconds it only walks after an attack. Shorter in later phases.
    private static final float STOP_DISTANCE = 40f; // It comes no nearer a hero than this.

    private static final float SLAM_RANGE = 62f; // A hero this close gets the slam.
    private static final float SLAM_REACH = 42f; // How far in front of it the hammer lands,
    private static final float SLAM_RADIUS = 34f; // How far from there the blow reaches.
    private static final float SLAM_WINDUP = 1.3f;
    private static final float SLAM_LIFT_SHARE = 0.45f; // This much of the wind-up is the hammer going up.
    private static final float SLAM_AIM_LOCK = 0.7f; // How far through the wind-up it stops turning to follow its target.
    private static final float SLAM_DOWN_TIME = 0.55f; // Seconds the hammer stays buried in the floor.
    private static final float SLAM_RECOVER = 1f; // And seconds it takes to haul it back up.
    private static final float SLAM_SHAKE = 5f; // How hard the blow shakes the view, in map pixels.
    private static final float SLAM_DAMAGE = 30f;

    private static final float CHARGE_MIN_DISTANCE = 3.5f * TileMap.TILE_SIZE; // Boss charges heroes at least this far off,
    private static final float CHARGE_COOLDOWN = 5f; // no more often than this.
    private static final float CHARGE_WINDUP = 1.05f;
    private static final float CHAINED_WINDUP = 0.55f; // The wind-up of a charge that follows another.
    private static final float CHARGE_AIM_LOCK = 0.75f;
    private static final float CHARGE_START_SPEED = 120f; // Boss is slow off the mark
    private static final float CHARGE_SPEED = 360f; // Boss builds to this
    private static final float CHARGE_BUILD_TIME = 0.4f; // Over this long.
    private static final float CRASH_SHAKE = 6f; // How hard pulling up, or running into a wall, shakes the view.
    private static final float CHARGE_MAX_DISTANCE = 9f * TileMap.TILE_SIZE;
    private static final float CHARGE_HALF_WIDTH = 20f; // A hero this far to either side of its path is run down.
    private static final float CHARGE_STEP = 4f; // The run is checked against walls every this many pixels.
    private static final float CHARGE_STRIDE_TIME = 0.09f;
    private static final float CHARGE_DAMAGE = 24f;
    private static final float CRASH_STUN = 2f; // Seconds it reels after running into something.
    private static final float SKID_TIME = 0.55f; // And after pulling up short.
    private static final int CHAIN_LENGTH = 3; // Charges in a row in the third phase.

    private static final float SWEEP_RADIUS = 66f;
    private static final float SWEEP_CHANCE = 0.45f; // How often it sweeps instead of slamming (2 & 3rd phase).
    private static final float SWEEP_WINDUP = 1.05f;
    private static final float SWEEP_TIME = 1f; // Seconds the full turn takes: it starts slowly, whips through the middle and drags to a stop.
    private static final float SWEEP_RECOVER = 0.85f;
    private static final float SWEEP_DAMAGE = 22f;
    private static final float HAMMER_SIDE = -90f; // In the sweep pose the hammer points to the boss's right.

    private enum State { CHASE, SLAM, CHARGE_WINDUP, CHARGE_RUN, REEL, SWEEP, SUMMON }

    private State state = State.CHASE;
    private float timer; // seconds in the current state
    private float pause; // seconds before the next attack may start
    private float chargeCooldown;
    private boolean hasAttacked;
    private float aimAngle;
    private boolean struck;
    private float runLeft; // how far the charge still has to go
    private boolean runEndsAtWall;
    private int chargesLeft;
    private boolean chained; // this charge follows straight on from another
    private float reelTime;
    private float sweepStart; // which way the hammer pointed when the swing began
    private boolean sweepWindingUp;
    private final ArrayList<Hero> alreadyHit = new ArrayList<>();

    public WardenBoss(int id, Art art, TileMap tileMap, GameWorld world, GridPoint2 spawnTile) {
        super(BossType.WARDEN, id, art, tileMap, world, spawnTile);
    }

    @Override
    protected boolean isBusy() {
        return state != State.CHASE;
    }

    @Override
    protected void calmDown() {
        state = State.CHASE;
        pause = 0f;
        chargeCooldown = 0f;
        hasAttacked = false;
    }

    @Override
    void updateSounds() {
        super.updateSounds();
        // The warning vanishes when the hammer starts moving, but the pose stays the same.
        if (sweepWindingUp && getPose() == POSE_SWEEP && warningKind == WARNING_NONE) {
            SoundCue.QUICK_SWING.playAt(x, y, 1.5f);
        }
        sweepWindingUp = getPose() == POSE_SWEEP && warningKind == WARNING_CIRCLE;
    }

    @Override
    protected void poseChanged(int before, int after) {
        if (after == POSE_SLAM_DOWN) {
            SoundCue.WARDEN_SLAM.playAt(warningX, warningY);
            world.playEffect(EffectType.SHOCKWAVE, warningX, warningY, 0f, true);
            MapCamera.shakeAt(warningX, warningY, SLAM_SHAKE);
        } else if (after == POSE_CHARGE_RUN_A) {
            // The two running poses alternate every 0.09 seconds. One thud per pair.
            SoundCue.WARDEN_STRIDE.playAt(x, y);
        } else if (after == POSE_REEL && (before == POSE_CHARGE_RUN_A || before == POSE_CHARGE_RUN_B
                || before == POSE_CHARGE_BRACE)) {
            // Guests know the measured charge length. A full run ends with a skid.
            if (reelTime == CRASH_STUN || warningLength < CHARGE_MAX_DISTANCE) {
                SoundCue.WARDEN_CRASH.playAt(x, y);
            }
            world.playEffect(EffectType.SHOCKWAVE, x, y, 0f, true);
            MapCamera.shakeAt(x, y, CRASH_SHAKE);
        }
    }

    @Override
    protected void think(float deltaSeconds, Hero target, ArrayList<Hero> heroes) {
        float attackDelta = deltaSeconds * PartyDifficulty.ATTACK_SPEED;
        timer += state == State.CHARGE_RUN || state == State.REEL ? deltaSeconds : attackDelta;
        pause = Math.max(0f, pause - attackDelta);
        chargeCooldown = Math.max(0f, chargeCooldown - attackDelta);
        switch (state) {
            case CHASE:
                chase(deltaSeconds, target);
                break;
            case SLAM:
                slam(target, heroes);
                break;
            case CHARGE_WINDUP:
                windUpCharge(target);
                break;
            case CHARGE_RUN:
                run(deltaSeconds, heroes);
                break;
            case REEL:
                if (timer >= reelTime) backToChase();
                break;
            case SWEEP:
                sweep(heroes);
                break;
            case SUMMON:
                if (updateSummon(timer, POSE_SLAM_HIGH)) backToChase();
                break;
        }
    }

    private void enter(State next) {
        state = next;
        timer = 0f;
        struck = false;
        alreadyHit.clear();
    }

    private void backToChase() {
        hasAttacked = true;
        enter(State.CHASE);
        setPose(NO_POSE);
        warningKind = WARNING_NONE;
        pause = PAUSE_BETWEEN_ATTACKS * tempo();
    }

    private void chase(float deltaSeconds, Hero target) {
        setPose(NO_POSE);
        warningKind = WARNING_NONE;
        if (target == null) return;
        if (pause <= 0f && hasAttacked && markReinforcements()) {
            lookToward(target.getX(), target.getY());
            enter(State.SUMMON);
            return;
        }
        float distance = distanceTo(target);
        boolean inView = tileMap.hasClearLine(x, y, target.getX(), target.getY());
        if (pause <= 0f && inView) {
            if (distance <= SLAM_RANGE) {
                aimAngle = angleTo(target.getX(), target.getY());
                enter(getPhase() >= 1 && MathUtils.random() < SWEEP_CHANCE ? State.SWEEP : State.SLAM);
                return;
            }
            if (distance >= CHARGE_MIN_DISTANCE && chargeCooldown <= 0f) {
                aimAngle = angleTo(target.getX(), target.getY());
                chargesLeft = getPhase() >= 2 ? CHAIN_LENGTH : 1;
                chained = false;
                enter(State.CHARGE_WINDUP);
                return;
            }
        }
        if (distance > STOP_DISTANCE || !inView) {
            walkToward(target.getX(), target.getY(), type.walkSpeed / tempo(), deltaSeconds);
        } else {
            lookToward(target.getX(), target.getY());
        }
    }

    private void slam(Hero target, ArrayList<Hero> heroes) {
        float windup = SLAM_WINDUP * tempo();
        if (timer < windup) {
            if (target != null && timer < windup * SLAM_AIM_LOCK) aimAngle = angleTo(target.getX(), target.getY());
            lookAngle = aimAngle;
            setPose(timer < windup * SLAM_LIFT_SHARE ? POSE_SLAM_LIFT : POSE_SLAM_HIGH);
            warningKind = WARNING_CIRCLE;
            warningX = x + MathUtils.cosDeg(aimAngle) * SLAM_REACH;
            warningY = y + MathUtils.sinDeg(aimAngle) * SLAM_REACH;
            warningRadius = SLAM_RADIUS;
            warningProgress = timer / windup;
        } else if (!struck || timer < windup + SLAM_DOWN_TIME) {
            if (!struck) {
                struck = true;
                for (Hero hero : heroes) {
                    if (Math.hypot(hero.getX() - warningX, hero.getY() - warningY) > SLAM_RADIUS) continue;
                    // the blow does not reach a hero on the far side of a wall or pillar
                    if (tileMap.hasClearLine(x, y, hero.getX(), hero.getY())) hero.takeDamage(SLAM_DAMAGE, x, y);
                }
            }
            setPose(POSE_SLAM_DOWN);
            warningKind = WARNING_NONE;
        } else if (timer < windup + SLAM_DOWN_TIME + SLAM_RECOVER * tempo()) {
            setPose(POSE_SLAM_BACK);
        } else {
            backToChase();
        }
    }

    private void windUpCharge(Hero target) {
        // Apply the minimum warning before the attack speed multiplier.
        float windup = chained ? Math.max(0.34f, CHAINED_WINDUP * tempo()) : CHARGE_WINDUP * tempo();
        if (target != null && timer < windup * CHARGE_AIM_LOCK) aimAngle = angleTo(target.getX(), target.getY());
        lookAngle = aimAngle;
        setPose(POSE_CHARGE_BRACE);
        measureRun();
        warningKind = WARNING_LANE;
        warningX = x;
        warningY = y;
        warningAngle = aimAngle;
        warningRadius = CHARGE_HALF_WIDTH;
        warningLength = runLeft;
        warningProgress = timer / windup;
        if (timer >= windup) {
            enter(State.CHARGE_RUN);
            warningKind = WARNING_NONE;
        }
    }

    /** How far boss can run the way it is aimed before something solid stops it (up to CHARGE_MAX_DISTANCE). */
    private void measureRun() {
        float alongX = MathUtils.cosDeg(aimAngle);
        float alongY = MathUtils.sinDeg(aimAngle);
        runLeft = 0f;
        runEndsAtWall = false;
        while (runLeft < CHARGE_MAX_DISTANCE) {
            if (blockedAt(x + alongX * (runLeft + CHARGE_STEP), y + alongY * (runLeft + CHARGE_STEP))) {
                runEndsAtWall = true;
                return;
            }
            runLeft += CHARGE_STEP;
        }
    }

    private void run(float deltaSeconds, ArrayList<Hero> heroes) {
        float alongX = MathUtils.cosDeg(aimAngle);
        float alongY = MathUtils.sinDeg(aimAngle);
        lookAngle = aimAngle;
        setPose((int) (timer / CHARGE_STRIDE_TIME) % 2 == 0 ? POSE_CHARGE_RUN_A : POSE_CHARGE_RUN_B);
        boolean crashed = false;
        float distance = MathUtils.lerp(CHARGE_START_SPEED, CHARGE_SPEED, Math.min(1f, timer / CHARGE_BUILD_TIME)) * deltaSeconds;
        for (float moved = 0f; moved < distance && runLeft > 0f && !crashed; moved += CHARGE_STEP) {
            float length = Math.min(CHARGE_STEP, Math.min(distance - moved, runLeft));
            if (moveBy(alongX * length, alongY * length)) {
                runLeft -= length;
            } else {
                crashed = true;
            }
            for (Hero hero : heroes) {
                if (alreadyHit.contains(hero) || distanceTo(hero) > CHARGE_HALF_WIDTH + 4f) continue;
                alreadyHit.add(hero);
                // struck from behind the boss, so the hero is thrown the way it was running
                hero.takeDamage(CHARGE_DAMAGE, x - alongX * 20f, y - alongY * 20f);
            }
        }
        if (!crashed && runLeft > 0f) return;

        chargeCooldown = CHARGE_COOLDOWN * tempo();
        chargesLeft--;
        Hero next = null;
        for (Hero hero : heroes) {
            if (next == null || distanceTo(hero) < distanceTo(next)) next = hero;
        }
        if (!crashed && !runEndsAtWall && chargesLeft > 0 && next != null) {
            aimAngle = angleTo(next.getX(), next.getY());
            chained = true;
            enter(State.CHARGE_WINDUP);
            return;
        }
        reelTime = crashed || runEndsAtWall ? CRASH_STUN : SKID_TIME;
        enter(State.REEL);
        setPose(POSE_REEL);
    }

    private void sweep(ArrayList<Hero> heroes) {
        float windup = SWEEP_WINDUP * tempo();
        setPose(POSE_SWEEP);
        if (timer < windup) {
            lookAngle = aimAngle;
            warningKind = WARNING_CIRCLE;
            warningX = x;
            warningY = y;
            warningRadius = SWEEP_RADIUS;
            warningProgress = timer / windup;
            sweepStart = aimAngle + HAMMER_SIDE;
        } else if (timer < windup + SWEEP_TIME) {
            warningKind = WARNING_NONE;
            // the hammer goes once round, counterclockwise; each hero is hit as it passes them
            float turned = (timer - windup) / SWEEP_TIME;
            float swept = 360f * turned * turned * (3f - 2f * turned);
            lookAngle = aimAngle + swept;
            for (Hero hero : heroes) {
                if (alreadyHit.contains(hero) || distanceTo(hero) > SWEEP_RADIUS) continue;
                if (!tileMap.hasClearLine(x, y, hero.getX(), hero.getY())) continue;
                float ahead = Math.floorMod(Math.round(angleTo(hero.getX(), hero.getY()) - sweepStart), 360);
                if (ahead > swept) continue;
                alreadyHit.add(hero);
                hero.takeDamage(SWEEP_DAMAGE, x, y);
            }
        } else if (timer < windup + SWEEP_TIME + SWEEP_RECOVER * tempo()) {
            lookAngle = aimAngle;
            setPose(POSE_SLAM_BACK);
        } else {
            backToChase();
        }
    }
}
