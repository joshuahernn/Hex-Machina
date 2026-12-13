import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;
import java.util.Iterator;

/**
 * Third stage boss: a tall hex caster. It stands where it is and casts, and every so
 * often, or when a hero gets close, it teleports somewhere else in the arena.
 *
 *  - Ring: it lifts its orb overhead, then bursts it into a ring of orbs flying out in every
 *    direction. The hall's columns stop them.
 *  - Seekers: slow orbs that turn to follow the nearest hero. They can be outrun, and they
 *    burst on a wall.
 *  - From the second phase and beyond it calls in a lancer and a caster, and another pair once those are gone.
 *  - During the third phase the ring is two rings, the second fires through the gaps of the first.
 */
public class ArchonBoss extends Boss {
    // rows of the attack sheet
    private static final int POSE_RING_GATHER = 0;
    private static final int POSE_RING_RELEASE = 1;
    private static final int POSE_SEEK_CAST = 2;
    private static final int POSE_VANISH = 3;
    private static final int POSE_SUMMON = 4;

    private static final float PAUSE_BETWEEN_ATTACKS = 1.1f; // Seconds it only hangs there after an attack. Shorter in later phases.
    private static final float CAST_HEIGHT = 30f; // How high above the floor under it its magic shows.

    private static final float TOO_CLOSE = 2.5f * TileMap.TILE_SIZE; // A hero this near makes it vanish at once.
    private static final float VANISH_EVERY = 7f; // Otherwise it moves this often.
    private static final float VANISH_TIME = 0.45f; // Seconds it takes to fold away before it is gone.
    private static final float ARRIVE_PAUSE = 0.6f; // Seconds after it comes back before it does anything.
    private static final int HALL_STEPS = 9; // It moves about the floor within this many tiles' walk of where it started.
    private static final float FAR_ENOUGH = 4f * TileMap.TILE_SIZE; // It comes back at least this far from every hero, if it can,
    private static final float NOT_THE_SAME_SPOT = 3f * TileMap.TILE_SIZE; // and this far from where it left.
    private static final float LONG_HOP = 7f * TileMap.TILE_SIZE; // A hop up to this long is better the longer it is,
    private static final float HOP_WEIGHT = 0.3f; // by this much.

    private static final float RING_WINDUP = 1.1f; // Seconds the orb swells overhead.
    private static final float RING_RELEASE_TIME = 0.4f;
    private static final float RING_SECOND_AFTER = 0.5f; // The second ring follows the first after this long.
    private static final float RING_RECOVER = 0.6f;
    private static final float RING_WARNING = 28f; // The mark round it while the ring gathers.
    private static final int[] RING_ORBS = {12, 14, 16}; // How many orbs in a ring, in each phase.
    private static final float RING_SPEED = 115f;
    private static final float RING_DAMAGE = 12f;
    private static final float RING_DESCENT = 70f; // An orb of the ring comes down from overhead to flying height over this far.
    // Where its orb is drawn, from the boss's feet, for each 45 degrees counterclockwise from east:
    // held overhead as a ring gathers, and at its claw as a seeker is cast. Worked out from the rig
    // in make_boss.py (the ring_gather and seek_cast poses); recompute them if those poses change.
    private static final float[] OVERHEAD_X = {5f, 3.5f, 0f, -3.5f, -5f, -3.5f, 0f, 3.5f};
    private static final float[] OVERHEAD_Y = {76f, 77.8f, 78.5f, 77.8f, 76f, 74.2f, 73.5f, 74.2f};
    private static final float[] CLAW_X = {35f, 31.8f, 10f, -17.7f, -35f, -31.8f, -10f, 17.7f};
    private static final float[] CLAW_Y = {36f, 49.8f, 58.5f, 56.9f, 46f, 32.2f, 23.5f, 25.1f};

    private static final float SEEK_CAST_TIME = 0.55f; // Seconds between one seeker leaving and the next.
    private static final float SEEK_RECOVER = 0.5f;
    private static final int[] SEEKERS = {2, 3, 4}; // How many it casts at a time, in each phase.
    private static final float SEEKER_SPEED = 64f; // Slower than a hero runs.
    private static final float SEEKER_TURN = 110f; // Degrees a second it can turn to follow.
    private static final float SEEKER_LIFE = 6.5f; // Seconds before it fades.
    private static final float SEEKER_TOUCH = 10f; // It bursts on a hero this close.
    private static final float SEEKER_DAMAGE = 12f;
    private static final int MAX_SEEKERS = 8;
    private static final float SEEKER_LONG_FLOWN = 1000f; // A seeker counts as having flown far: its whole tail shows.

    private static final float SUMMON_TIME = 1.6f; // Seconds from the call to the robots landing.
    private static final float SUMMON_COOLDOWN = 10f; // Seconds after a pair of robots is destroyed before it calls another.
    private static final int MINIONS = 2;

    private enum State { WAIT, RING, SEEK, VANISH, SUMMON }

    /** A seeking orb: the floor spot it is over, the way it is heading, and how long it has left. */
    private static class Seeker {
        float x;
        float y;
        float heading;
        float life = SEEKER_LIFE;
    }

    private final GridPoint2 homeTile;
    private ArrayList<GridPoint2> hall; // the floor tiles it can come back on, found the first time it needs them
    private State state = State.WAIT;
    private float timer; // seconds in the current state
    private float pause; // seconds before the next attack may start
    private float untilVanish = VANISH_EVERY;
    private boolean ringNext = true; // it takes its two attacks in turn
    private int ringsFired;
    private int seekersCast;
    private int ringSequence, seekerSequence;
    private boolean receivedSnapshot;
    private float summonCooldown;
    private float effectClock; // only for animating what it draws
    private final ArrayList<Seeker> seekers = new ArrayList<>();
    private final ArrayList<Integer> minions = new ArrayList<>(); // the ids of the robots it last called in

    public ArchonBoss(int id, Art art, TileMap tileMap, GameWorld world, GridPoint2 spawnTile) {
        super(BossType.ARCHON, id, art, tileMap, world, spawnTile);
        homeTile = spawnTile;
    }

    @Override
    protected boolean isBusy() {
        return state != State.WAIT;
    }

    @Override
    protected void calmDown() {
        state = State.WAIT;
        pause = 0f;
        seekers.clear();
        orbs = new float[0];
    }

    @Override
    protected void poseChanged(int before, int after) {
        if (after == POSE_VANISH || before == POSE_VANISH) {
            if (after == POSE_VANISH) SoundCue.ARCHON_TELEPORT.playAt(x, y);
            else SoundCue.ARCHON_RETURN.playAt(x, y);
            // a ring of light where it goes, and another where it comes back
            world.playEffect(EffectType.READY_MAGENTA, x, y + CAST_HEIGHT, 0f);
        } else if (after == POSE_RING_GATHER) {
            playWindup(SoundCue.ARCHON_GATHER);
        } else if (after == POSE_RING_RELEASE) {
            world.playEffect(EffectType.READY_MAGENTA, x, y + BODY_HEIGHT, 0f);
        } else if (after == POSE_SUMMON) {
            playWindup(SoundCue.ARCHON_SUMMON);
        } else if (before == POSE_SUMMON && after == NO_POSE) {
            playLandings();
        }
    }

    @Override
    void playDefeat() {
        SoundCue.ARCHON_GATHER.stop();
        SoundCue.ARCHON_SUMMON.stop();
        SoundCue.ARCHON_DEFEAT.playAt(x, y);
    }

    @Override
    public BossState snapshot() {
        BossState state = super.snapshot();
        state.ringSequence = ringSequence;
        state.seekerSequence = seekerSequence;
        return state;
    }

    @Override
    public void applySnapshot(BossState state) {
        super.applySnapshot(state);
        // A new guest starts with the current counts, without replaying earlier spells.
        if (receivedSnapshot) {
            if (state.ringSequence > ringSequence) SoundCue.ARCHON_RING.playAt(x, y);
            if (state.seekerSequence > seekerSequence) SoundCue.ARCHON_SEEKER.playAt(x, y);
        }
        ringSequence = state.ringSequence;
        seekerSequence = state.seekerSequence;
        receivedSnapshot = true;
    }

    @Override
    protected void think(float deltaSeconds, Hero target, ArrayList<Hero> heroes) {
        timer += deltaSeconds;
        pause = Math.max(0f, pause - deltaSeconds);
        untilVanish -= deltaSeconds;
        if (!anyStanding(minions)) summonCooldown = Math.max(0f, summonCooldown - deltaSeconds);
        steerSeekers(deltaSeconds, heroes);
        switch (state) {
            case WAIT:
                idle(target);
                break;
            case RING:
                ring();
                break;
            case SEEK:
                seek(target);
                break;
            case VANISH:
                vanish(target, heroes);
                break;
            case SUMMON:
                summon();
                break;
        }
    }

    private void enter(State next) {
        state = next;
        timer = 0f;
    }

    private void backToWaiting(float wait) {
        enter(State.WAIT);
        setPose(NO_POSE);
        warningKind = WARNING_NONE;
        pause = wait;
    }

    /** Between attacks: turns to its target and picks what to do next. */
    private void idle(Hero target) {
        setPose(NO_POSE);
        warningKind = WARNING_NONE;
        if (target == null) return;
        lookToward(target.getX(), target.getY());
        if (distanceTo(target) < TOO_CLOSE || untilVanish <= 0f) {
            enter(State.VANISH);
            return;
        }
        if (pause > 0f) return;
        if (getPhase() >= 1 && !anyStanding(minions) && summonCooldown <= 0f) {
            enter(State.SUMMON);
            markLandings(MINIONS);
        } else if (ringNext) {
            ringsFired = 0;
            enter(State.RING);
        } else {
            seekersCast = 0;
            enter(State.SEEK);
        }
        ringNext = !ringNext;
    }

    private void ring() {
        float windup = RING_WINDUP * tempo();
        int rings = getPhase() >= 2 ? 2 : 1;
        if (timer < windup) {
            setPose(POSE_RING_GATHER);
            warningKind = WARNING_CIRCLE;
            warningX = x;
            warningY = y;
            warningRadius = RING_WARNING;
            warningProgress = timer / windup;
            return;
        }
        warningKind = WARNING_NONE;
        float since = timer - windup;
        // the first ring goes as the wind-up ends; in the last phase a second follows, turned to fly through the first one's gaps
        if (ringsFired < rings && since >= ringsFired * RING_SECOND_AFTER) {
            fireRing(ringsFired % 2 == 1);
            ringsFired++;
        }
        float released = (rings - 1) * RING_SECOND_AFTER + RING_RELEASE_TIME;
        if (since < released) {
            setPose(POSE_RING_RELEASE);
        } else if (since < released + RING_RECOVER * tempo()) {
            setPose(NO_POSE);
        } else {
            backToWaiting(PAUSE_BETWEEN_ATTACKS * tempo());
        }
    }

    private void fireRing(boolean throughTheGaps) {
        ringSequence++;
        SoundCue.ARCHON_RING.playAt(x, y);
        int count = RING_ORBS[getPhase()];
        float step = 360f / count;
        float first = lookAngle + (throughTheGaps ? step / 2f : 0f);
        // every orb leaves the orb it held overhead, where that is drawn, and comes down as it flies out
        int facing = Math.floorMod(Math.round(lookAngle / 45f), 8);
        for (int i = 0; i < count; i++) {
            world.fireEnemyProjectile(EffectType.ORB_ENEMY, EffectType.BURST_MAGENTA, RING_DAMAGE, x + OVERHEAD_X[facing], y,
                    first + step * i, RING_SPEED, OVERHEAD_Y[facing], RING_DESCENT);
        }
    }

    private void seek(Hero target) {
        int count = SEEKERS[getPhase()];
        if (target != null) lookToward(target.getX(), target.getY());
        if (seekersCast < count) {
            setPose(POSE_SEEK_CAST);
            if (timer >= (seekersCast + 1) * SEEK_CAST_TIME * tempo()) {
                castSeeker();
                seekersCast++;
            }
            return;
        }
        setPose(NO_POSE);
        if (timer >= count * SEEK_CAST_TIME * tempo() + SEEK_RECOVER * tempo()) backToWaiting(PAUSE_BETWEEN_ATTACKS * tempo());
    }

    private void castSeeker() {
        if (seekers.size() >= MAX_SEEKERS) return;
        Seeker seeker = new Seeker();
        seeker.heading = lookAngle;
        // it leaves the orb at its claw, where that is drawn (a seeker is drawn FLIGHT_HEIGHT above the floor it is over)
        int facing = Math.floorMod(Math.round(lookAngle / 45f), 8);
        seeker.x = x + CLAW_X[facing];
        seeker.y = y + CLAW_Y[facing] - GameWorld.FLIGHT_HEIGHT;
        if (!tileMap.isWallAt(seeker.x, seeker.y)) {
            seekers.add(seeker);
            seekerSequence++;
            SoundCue.ARCHON_SEEKER.playAt(x, y);
        }
    }

    /** Moves every seeker: each turns toward the nearest hero as fast as it can, and bursts on a hero or a wall. */
    private void steerSeekers(float deltaSeconds, ArrayList<Hero> heroes) {
        for (Iterator<Seeker> it = seekers.iterator(); it.hasNext(); ) {
            Seeker seeker = it.next();
            Hero nearest = null;
            for (Hero hero : heroes) {
                if (nearest == null || Math.hypot(hero.getX() - seeker.x, hero.getY() - seeker.y)
                        < Math.hypot(nearest.getX() - seeker.x, nearest.getY() - seeker.y)) nearest = hero;
            }
            if (nearest != null) {
                float wanted = MathUtils.atan2(nearest.getY() - seeker.y, nearest.getX() - seeker.x) * MathUtils.radiansToDegrees;
                float turn = angleBetween(wanted, seeker.heading);
                seeker.heading += MathUtils.clamp(turn, -SEEKER_TURN * deltaSeconds, SEEKER_TURN * deltaSeconds);
            }
            seeker.x += MathUtils.cosDeg(seeker.heading) * SEEKER_SPEED * deltaSeconds;
            seeker.y += MathUtils.sinDeg(seeker.heading) * SEEKER_SPEED * deltaSeconds;
            seeker.life -= deltaSeconds;
            boolean touched = nearest != null && Math.hypot(nearest.getX() - seeker.x, nearest.getY() - seeker.y) <= SEEKER_TOUCH;
            if (touched) nearest.takeDamage(SEEKER_DAMAGE, seeker.x, seeker.y);
            // a wall stops it where it would stop any shot: it passes over the back of a wall's tile, where the stone top is drawn
            if (touched || seeker.life <= 0f || tileMap.stopsShot(seeker.x, seeker.y, GameWorld.FLIGHT_HEIGHT)) {
                world.playEffect(EffectType.BURST_MAGENTA, seeker.x, seeker.y + GameWorld.FLIGHT_HEIGHT, seeker.heading + 180f);
                it.remove();
            }
        }
        orbs = new float[seekers.size() * 2];
        for (int i = 0; i < seekers.size(); i++) {
            orbs[i * 2] = seekers.get(i).x;
            orbs[i * 2 + 1] = seekers.get(i).y;
        }
    }

    /** Folds away, and comes back somewhere else in the arena (far from the heroes). */
    private void vanish(Hero target, ArrayList<Hero> heroes) {
        warningKind = WARNING_NONE;
        if (timer < VANISH_TIME) {
            setPose(POSE_VANISH);
            return;
        }
        if (hall == null) {
            hall = Pathfinder.tilesWithin(homeTile, HALL_STEPS, tile -> !tileMap.isSolid(tile.x, tile.y));
        }
        float bestScore = -Float.MAX_VALUE;
        float bestX = x;
        float bestY = y;
        for (GridPoint2 tile : hall) {
            float spotX = (tile.x + 0.5f) * TileMap.TILE_SIZE;
            float spotY = tileMap.standingY(tile.x, tile.y, 12f);
            if (blockedAt(spotX, spotY) || Math.hypot(spotX - x, spotY - y) < NOT_THE_SAME_SPOT) continue;
            float nearestHero = Float.MAX_VALUE;
            for (Hero hero : heroes) nearestHero = Math.min(nearestHero, (float) Math.hypot(hero.getX() - spotX, hero.getY() - spotY));
            // far enough is all that counts for distance, so it does not always run to the same far corner
            float score = Math.min(nearestHero, FAR_ENOUGH) + MathUtils.random(TileMap.TILE_SIZE)
                    + Math.min((float) Math.hypot(spotX - x, spotY - y), LONG_HOP) * HOP_WEIGHT; // and it likes a long hop
            if (target != null && tileMap.hasClearLine(spotX, spotY, target.getX(), target.getY())) score += TileMap.TILE_SIZE;
            if (score > bestScore) {
                bestScore = score;
                bestX = spotX;
                bestY = spotY;
            }
        }
        x = bestX;
        y = bestY;
        untilVanish = VANISH_EVERY * tempo();
        backToWaiting(ARRIVE_PAUSE);
    }

    private void summon() {
        float arriving = SUMMON_TIME * tempo();
        if (timer < arriving) {
            setPose(POSE_SUMMON);
            showLandings(timer / arriving);
            return;
        }
        landRobots(minions, EnemyType.LANCER, EnemyType.CASTER);
        summonCooldown = SUMMON_COOLDOWN;
        backToWaiting(PAUSE_BETWEEN_ATTACKS * tempo());
    }

    @Override
    public void drawAttack(SpriteBatch batch, Texture pixel) {
        effectClock += Gdx.graphics.getDeltaTime();
        if (warningKind == WARNING_SPOTS && getPose() == POSE_SUMMON) drawLandingColumns(batch, pixel);
    }

    /** The way a seeker points: at the hero it is after. Every computer can work this out, so it is not sent. */
    private float seekerHeading(int i) {
        Hero nearest = world.nearestSeenHero(orbs[i], orbs[i + 1]);
        return nearest == null ? 0f : MathUtils.atan2(nearest.getY() - orbs[i + 1], nearest.getX() - orbs[i]) * MathUtils.radiansToDegrees;
    }

    /** The seekers over one row of the map. Each is drawn with its own row, like any other shot. */
    @Override
    public void drawLoose(SpriteBatch batch, int row) {
        for (int i = 0; i + 1 < orbs.length; i += 2) {
            if (world.shotRow(orbs[i], orbs[i + 1]) != row) continue;
            world.drawEffect(batch, EffectType.ORB_ENEMY, effectClock, orbs[i], orbs[i + 1] + GameWorld.FLIGHT_HEIGHT, seekerHeading(i));
        }
    }

    /** A seeker behind a wall shows through it, like any other shot. */
    @Override
    public void revealLoose() {
        for (int i = 0; i + 1 < orbs.length; i += 2) {
            world.revealShot(EffectType.ORB_ENEMY, orbs[i], orbs[i + 1], GameWorld.FLIGHT_HEIGHT, seekerHeading(i), SEEKER_LONG_FLOWN);
        }
    }
}
