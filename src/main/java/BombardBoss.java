import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;

/**
 * 2nd stage boss, an artillery robot with a rocket pod on each shoulder and
 * a beam cannon for an arm. It keeps its distance, backing away from a hero who closes in, and
 * fights from across the arena. Its two attacks ask for opposite answers:
 *
 *  - Volley: rockets come down on marked spots, one under each hero and more scattered round
 *    them.
 *  - Beam: a beam sweeps across the arena. Walls stop it.
 *  - From the second phase it calls in a pair of lancers, and another pair once those are gone.
 *    Each comes down a column of light onto a marked tile and lands hard. They make
 *    hiding from the beam a little harder.
 *  - during the third phase the beam sweeps there and straight back again.
 */
public class BombardBoss extends Boss {
    // rows of the attack sheet
    private static final int POSE_VOLLEY_BRACE = 0;
    private static final int POSE_VOLLEY_FIRE = 1;
    private static final int POSE_BEAM_CHARGE = 2;
    private static final int POSE_BEAM_FIRE = 3;
    private static final int POSE_SUMMON = 4;

    private static final float PAUSE_BETWEEN_ATTACKS = 1.2f; // Seconds it only moves about after an attack. Shorter in later phases.
    private static final float KEEP_AWAY = 3.5f * TileMap.TILE_SIZE; // It backs off from a hero nearer than this.
    private static final float RETREAT_STEP = 3f * TileMap.TILE_SIZE; // It looks this far off for somewhere to back away to,
    private static final int RETREAT_DIRECTIONS = 12; // in this many directions,
    private static final float RETREAT_RETHINK = 0.8f; // and picks again this often.

    private static final float VOLLEY_WINDUP = 1.1f; // Seconds it squats with its pods tipped back before they fire.
    private static final float VOLLEY_FLIGHT = 1f; // Seconds from the pods firing to the rockets coming down.
    private static final float VOLLEY_RECOVER = 0.7f;
    private static final float VOLLEY_RANGE = 12f * TileMap.TILE_SIZE; // It lobs rockets at heroes within this far of it.
    private static final float VOLLEY_RADIUS = 22f; // How far from a spot a rocket's blast reaches.
    private static final float VOLLEY_SPREAD = 2.5f * TileMap.TILE_SIZE; // The scattered spots are this close to a hero.
    private static final int[] VOLLEY_SPOTS = {5, 6, 8}; // How many rockets, in each phase.
    private static final float VOLLEY_DAMAGE = 22f;
    private static final float VOLLEY_SHAKE = 3f;
    private static final float ROCKET_SEEN_FROM = 0.72f; // How far through the warning the falling rockets come into view,
    private static final float ROCKET_FALL = 150f; // from this high above their spots.
    private static final int SPOT_ATTEMPTS = 12;

    private static final float BEAM_WINDUP = 1.2f; // Seconds the lens glows before the beam fires.
    private static final float BEAM_AIM_LOCK = 0.6f; // How far through that it stops turning to follow its target.
    private static final float BEAM_ARC = 80f; // Degrees one sweep covers, centered on where the target was.
    private static final float BEAM_TIME = 1.7f; // Seconds one sweep takes.
    private static final float BEAM_TURNAROUND = 0.3f; // Seconds between a sweep and the sweep back.
    private static final float BEAM_RECOVER = 0.9f;
    private static final float BEAM_RANGE = 12f * TileMap.TILE_SIZE;
    private static final float BEAM_HALF_WIDTH = 5f;
    private static final float BEAM_BODY = 7f; // A hero this far to the side of the beam is still caught by it.
    private static final float BEAM_DAMAGE = 18f;
    private static final float BEAM_CHANCE = 0.5f; // How often it picks the beam over the volley, when it can see its target.
    private static final float MUZZLE_AHEAD = 24f; // Where the beam leaves the cannon, on the floor: this far in front of the boss,
    private static final float MUZZLE_RIGHT = 18f; // and this far to its right.
    // Where the cannon's lens is drawn, from the boss's feet, for each 45 degrees counterclockwise
    // from east. Worked out from the rig in make_boss.py (the beam_fire pose); a sprite shows
    // only half its depth, so this cannot be had from the floor spot above.
    private static final float[] LENS_X = {24.4f, 30f, 18.1f, -4.5f, -24.4f, -30f, -18.1f, 4.5f};
    private static final float[] LENS_Y = {34.5f, 45.7f, 55.7f, 58.5f, 52.5f, 41.3f, 31.3f, 28.5f};
    private static final float BEAM_END_HEIGHT = 16f; // And how high above the floor its far end is drawn.

    private static final float SUMMON_TIME = 1.6f; // Seconds from the call to the robots landing.
    private static final float SUMMON_COOLDOWN = 10f; // Seconds after a pair of robots is destroyed before it calls another.
    private static final int MINIONS = 2;

    private static final Color BEAM_GLOW = new Color(1f, 0.2f, 0.15f, 0.35f);
    private static final Color BEAM_BODY_COLOR = new Color(1f, 0.45f, 0.35f, 0.85f);
    private static final Color BEAM_CORE = new Color(1f, 0.95f, 0.9f, 1f);

    private enum State { REPOSITION, VOLLEY, BEAM, SUMMON }

    private State state = State.REPOSITION;
    private float timer; // seconds in the current state
    private float pause; // seconds before the next attack may start
    private boolean struck;
    private float retreatTimer;
    private float retreatX;
    private float retreatY;
    private float beamStart; // the angle a sweep starts at,
    private float beamTurn; // and how far it turns: negative is clockwise
    private int sweepsLeft;
    private float summonCooldown;
    private final ArrayList<Integer> minions = new ArrayList<>(); // the ids of the robots it last called in
    private final ArrayList<Hero> alreadyHit = new ArrayList<>();

    public BombardBoss(int id, Art art, TileMap tileMap, GameWorld world, GridPoint2 spawnTile) {
        super(BossType.BOMBARD, id, art, tileMap, world, spawnTile);
    }

    @Override
    protected boolean isBusy() {
        return state != State.REPOSITION;
    }

    @Override
    protected void calmDown() {
        state = State.REPOSITION;
        pause = 0f;
    }

    @Override
    protected void poseChanged(int before, int after) {
        if (after == POSE_VOLLEY_BRACE && spots.length > 0) {
            playWindup(SoundCue.BOMBARD_LOCK);
        } else if (after == POSE_VOLLEY_FIRE && spots.length > 0) {
            SoundCue.BOMBARD_LAUNCH.playAt(x, y);
        } else if (before == POSE_VOLLEY_FIRE && after == NO_POSE) {
            playNearestSpot(SoundCue.BOMBARD_VOLLEY);
            for (int i = 0; i + 1 < spots.length; i += 2) {
                world.playEffect(EffectType.BLAST, spots[i], spots[i + 1] + GameWorld.FLIGHT_HEIGHT / 2f, 0f);
                MapCamera.shakeAt(spots[i], spots[i + 1], VOLLEY_SHAKE);
            }
        } else if (after == POSE_BEAM_CHARGE) {
            if (before == POSE_BEAM_FIRE) SoundCue.BOMBARD_TURN.playAt(x, y);
            else playWindup(SoundCue.BOMBARD_CHARGE);
        } else if (after == POSE_BEAM_FIRE) {
            SoundCue.BOMBARD_SWEEP.playAt(x, y);
        } else if (after == POSE_SUMMON) {
            playWindup(SoundCue.BOMBARD_SUMMON);
            world.playEffect(EffectType.READY_RED, x, y + BODY_HEIGHT, 0f);
        } else if (before == POSE_SUMMON && after == NO_POSE) {
            playLandings();
        }
    }

    @Override
    void playDefeat() {
        SoundCue.BOMBARD_LOCK.stop();
        SoundCue.BOMBARD_LAUNCH.stop();
        SoundCue.BOMBARD_CHARGE.stop();
        SoundCue.BOMBARD_SWEEP.stop();
        SoundCue.BOMBARD_SUMMON.stop();
        SoundCue.BOMBARD_DEFEAT.playAt(x, y);
    }

    @Override
    protected void think(float deltaSeconds, Hero target, ArrayList<Hero> heroes) {
        timer += deltaSeconds;
        pause = Math.max(0f, pause - deltaSeconds);
        if (!minionsAlive()) summonCooldown = Math.max(0f, summonCooldown - deltaSeconds);
        switch (state) {
            case REPOSITION:
                reposition(deltaSeconds, target, heroes);
                break;
            case VOLLEY:
                volley(heroes);
                break;
            case BEAM:
                beam(target, heroes);
                break;
            case SUMMON:
                summon();
                break;
        }
    }

    private void enter(State next) {
        state = next;
        timer = 0f;
        struck = false;
        alreadyHit.clear();
    }

    private void backToRepositioning() {
        enter(State.REPOSITION);
        setPose(NO_POSE);
        warningKind = WARNING_NONE;
        pause = PAUSE_BETWEEN_ATTACKS * tempo();
    }

    /** Between attacks: keeps its target in view and at arm's length, and picks the next attack. */
    private void reposition(float deltaSeconds, Hero target, ArrayList<Hero> heroes) {
        setPose(NO_POSE);
        warningKind = WARNING_NONE;
        if (target == null) return;
        boolean inView = tileMap.hasClearLine(x, y, target.getX(), target.getY());
        if (pause <= 0f) {
            if (getPhase() >= 1 && !minionsAlive() && summonCooldown <= 0f) {
                startSummon();
            } else if (inView && MathUtils.random() < BEAM_CHANCE) {
                startBeam(target);
            } else {
                startVolley(heroes);
            }
            return;
        }
        if (distanceTo(target) < KEEP_AWAY) {
            retreatTimer -= deltaSeconds;
            if (retreatTimer <= 0f) {
                chooseRetreat(target);
                retreatTimer = RETREAT_RETHINK;
            }
            walkToward(retreatX, retreatY, type.walkSpeed / tempo(), deltaSeconds);
        } else if (!inView) {
            walkToward(target.getX(), target.getY(), type.walkSpeed / tempo(), deltaSeconds);
        } else {
            lookToward(target.getX(), target.getY());
        }
    }

    /** Picks the spot to back away to: the one it can walk straight to that leaves the hero furthest off. */
    private void chooseRetreat(Hero from) {
        retreatX = x;
        retreatY = y;
        float best = distanceTo(from);
        for (int i = 0; i < RETREAT_DIRECTIONS; i++) {
            float angle = 360f * i / RETREAT_DIRECTIONS;
            float spotX = x + MathUtils.cosDeg(angle) * RETREAT_STEP;
            float spotY = y + MathUtils.sinDeg(angle) * RETREAT_STEP;
            if (blockedAt(spotX, spotY) || !tileMap.hasClearLine(x, y, spotX, spotY)) continue;
            float away = (float) Math.hypot(spotX - from.getX(), spotY - from.getY());
            if (away > best) {
                best = away;
                retreatX = spotX;
                retreatY = spotY;
            }
        }
    }

    /** Marks where the rockets will land: one under each hero, the rest scattered near them. */
    private void startVolley(ArrayList<Hero> everyone) {
        enter(State.VOLLEY);
        // only heroes in the fight are aimed at, not one who is elsewhere on the map
        ArrayList<Hero> heroes = new ArrayList<>();
        for (Hero hero : everyone) {
            if (distanceTo(hero) <= VOLLEY_RANGE) heroes.add(hero);
        }
        if (heroes.isEmpty()) {
            spots = new float[0];
            return;
        }
        int count = Math.max(VOLLEY_SPOTS[getPhase()], heroes.size());
        spots = new float[Math.min(count, MAX_SPOTS) * 2];
        for (int i = 0; i < spots.length / 2; i++) {
            Hero near = heroes.get(i < heroes.size() ? i : MathUtils.random(heroes.size() - 1));
            float spotX = near.getX();
            float spotY = near.getY();
            // past the first one for each hero, somewhere on open floor round one of them
            for (int attempt = 0; i >= heroes.size() && attempt < SPOT_ATTEMPTS; attempt++) {
                float tryX = near.getX() + MathUtils.random(-VOLLEY_SPREAD, VOLLEY_SPREAD);
                float tryY = near.getY() + MathUtils.random(-VOLLEY_SPREAD, VOLLEY_SPREAD);
                if (tileMap.isWallAt(tryX, tryY)) continue;
                spotX = tryX;
                spotY = tryY;
                break;
            }
            spots[i * 2] = spotX;
            spots[i * 2 + 1] = spotY;
        }
    }

    private void volley(ArrayList<Hero> heroes) {
        float windup = VOLLEY_WINDUP * tempo();
        float landing = windup + VOLLEY_FLIGHT;
        if (timer < landing) {
            setPose(timer < windup ? POSE_VOLLEY_BRACE : POSE_VOLLEY_FIRE);
            warningKind = WARNING_SPOTS;
            warningRadius = VOLLEY_RADIUS;
            warningProgress = timer / landing;
            return;
        }
        if (!struck) {
            struck = true;
            for (Hero hero : heroes) {
                for (int i = 0; i + 1 < spots.length; i += 2) {
                    if (Math.hypot(hero.getX() - spots[i], hero.getY() - spots[i + 1]) > VOLLEY_RADIUS) continue;
                    hero.takeDamage(VOLLEY_DAMAGE, spots[i], spots[i + 1]);
                    break; // one rocket is enough: a hero in two blasts is hurt once
                }
            }
        }
        warningKind = WARNING_NONE;
        setPose(NO_POSE);
        if (timer >= landing + VOLLEY_RECOVER * tempo()) backToRepositioning();
    }

    private void startBeam(Hero target) {
        enter(State.BEAM);
        sweepsLeft = getPhase() >= 2 ? 2 : 1;
        beamTurn = MathUtils.randomBoolean() ? BEAM_ARC : -BEAM_ARC;
        beamStart = angleTo(target.getX(), target.getY()) - beamTurn / 2f;
    }

    private void beam(Hero target, ArrayList<Hero> heroes) {
        float windup = BEAM_WINDUP * tempo();
        if (timer < windup) {
            // it follows its target for the first part of the wind-up, then commits to the sweep
            if (target != null && timer < windup * BEAM_AIM_LOCK) beamStart = angleTo(target.getX(), target.getY()) - beamTurn / 2f;
            lookAngle = beamStart;
            setPose(POSE_BEAM_CHARGE);
            aimWarning(WARNING_LANE, beamStart);
            warningProgress = timer / windup;
            return;
        }
        float sweeping = timer - windup;
        if (sweeping < BEAM_TIME) {
            float turned = sweeping / BEAM_TIME;
            float angle = beamStart + beamTurn * turned * turned * (3f - 2f * turned);
            lookAngle = angle;
            setPose(POSE_BEAM_FIRE);
            aimWarning(WARNING_BEAM, angle);
            warningProgress = turned;
            burn(heroes, angle);
        } else if (sweepsLeft > 1 && sweeping < BEAM_TIME + BEAM_TURNAROUND) {
            lookAngle = beamStart + beamTurn;
            setPose(POSE_BEAM_CHARGE);
            aimWarning(WARNING_LANE, lookAngle);
            warningProgress = 1f;
        } else if (sweepsLeft > 1) {
            // and back the way it came
            sweepsLeft--;
            beamStart += beamTurn;
            beamTurn = -beamTurn;
            timer = windup;
            alreadyHit.clear();
        } else if (sweeping < BEAM_TIME + BEAM_RECOVER * tempo()) {
            warningKind = WARNING_NONE;
            setPose(NO_POSE);
        } else {
            backToRepositioning();
        }
    }

    private void aimWarning(int kind, float angle) {
        float facing = Math.round(angle / 45f) * 45f;
        float aheadX = MathUtils.cosDeg(facing);
        float aheadY = MathUtils.sinDeg(facing);
        warningKind = kind;
        warningX = x + aheadX * MUZZLE_AHEAD + aheadY * MUZZLE_RIGHT;
        warningY = y + aheadY * MUZZLE_AHEAD - aheadX * MUZZLE_RIGHT;
        warningAngle = angle;
        warningRadius = BEAM_HALF_WIDTH;
        warningLength = reachBeforeWall(warningX, warningY, angle, BEAM_RANGE);
    }

    /** Hurts every hero the beam is on, once each sweep. A hero behind a wall is past the beam's end. */
    private void burn(ArrayList<Hero> heroes, float angle) {
        float alongX = MathUtils.cosDeg(angle);
        float alongY = MathUtils.sinDeg(angle);
        for (Hero hero : heroes) {
            if (alreadyHit.contains(hero)) continue;
            float toX = hero.getX() - warningX;
            float toY = hero.getY() - warningY;
            float along = toX * alongX + toY * alongY;
            float across = Math.abs(toX * alongY - toY * alongX);
            if (along < 0f || along > warningLength || across > BEAM_HALF_WIDTH + BEAM_BODY) continue;
            alreadyHit.add(hero);
            hero.takeDamage(BEAM_DAMAGE, x, y);
        }
    }

    /** Picks the floor tiles the robots will land on, and marks them. */
    private void startSummon() {
        enter(State.SUMMON);
        markLandings(MINIONS);
    }

    /**
     * Boss throws an arm up and a column of light comes down on each marked tile, tightening as
     * the robot arrives. They land together, hard: the pose ending is what plays that.
     */
    private void summon() {
        float arriving = SUMMON_TIME * tempo();
        if (timer < arriving) {
            setPose(POSE_SUMMON);
            showLandings(timer / arriving);
            return;
        }
        landRobots(minions, EnemyType.LANCER);
        summonCooldown = SUMMON_COOLDOWN;
        backToRepositioning();
    }

    private boolean minionsAlive() {
        return anyStanding(minions);
    }

    @Override
    public void drawAttack(SpriteBatch batch, Texture pixel) {
        if (warningKind == WARNING_BEAM) {
            drawBeam(batch, pixel);
        } else if (warningKind == WARNING_SPOTS && getPose() == POSE_SUMMON) {
            drawLandingColumns(batch, pixel);
        } else if (warningKind == WARNING_SPOTS && warningProgress >= ROCKET_SEEN_FROM) {
            // the rockets, nose down, the last stretch of their fall
            float left = (1f - warningProgress) / (1f - ROCKET_SEEN_FROM);
            for (int i = 0; i + 1 < spots.length; i += 2) {
                world.drawEffect(batch, EffectType.ROCKET, warningProgress * 4f, spots[i], spots[i + 1] + 8f + ROCKET_FALL * left, -90f);
            }
        }
    }

    /** The beam: from the cannon's muzzle to where the floor warning ends, a hot core inside a glow. */
    private void drawBeam(SpriteBatch batch, Texture pixel) {
        float alongX = MathUtils.cosDeg(warningAngle);
        float alongY = MathUtils.sinDeg(warningAngle);
        // it leaves the lens where the lens is drawn, in the facing the boss is drawn in
        int facing = Math.floorMod(Math.round(lookAngle / 45f), 8);
        float startX = x + LENS_X[facing];
        float startY = y + LENS_Y[facing];
        float endX = warningX + alongX * warningLength;
        float endY = warningY + alongY * warningLength + BEAM_END_HEIGHT;
        float length = (float) Math.hypot(endX - startX, endY - startY);
        float angle = MathUtils.atan2(endY - startY, endX - startX) * MathUtils.radiansToDegrees;
        float flicker = 1f + 0.25f * MathUtils.sin(warningProgress * 90f);
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
        drawBeamLayer(batch, pixel, startX, startY, length, angle, 11f * flicker, BEAM_GLOW);
        drawBeamLayer(batch, pixel, startX, startY, length, angle, 5f, BEAM_BODY_COLOR);
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        drawBeamLayer(batch, pixel, startX, startY, length, angle, 2f, BEAM_CORE);
        batch.setColor(Color.WHITE);
    }

    private void drawBeamLayer(SpriteBatch batch, Texture pixel, float startX, float startY, float length, float angle, float width, Color color) {
        batch.setColor(color);
        batch.draw(pixel, startX, startY - width / 2f, 0f, width / 2f, length, width, 1f, 1f, angle, 0, 0, 1, 1, false, false);
    }
}
