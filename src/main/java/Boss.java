import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * This class is what every boss shares: where it is, its health, walking, how it is drawn, its health bar, and the warning it
 * shows on the floor before a blow lands. What it does in a fight (its attacks and when it uses
 * them) is the subclass's job, in think().
 *
 * A boss sleeps at its spawn until a hero comes into view or hurts it. It fights in three
 * phases: at two thirds and at one third of its health it gets faster (tempo()) and its subclass
 * can unlock an attack. If every hero leaves, it walks home and mends.
 *
 * Unlike the robots, a boss is too heavy to be knocked back or staggered.
 */
public abstract class Boss implements RouteWalker {
    /** A kind of boss's sprite sheets, cut into frames. */
    public static class Art {
        private final Texture standing;
        private final Texture walk;
        private final Texture attack;
        private final TextureRegion[] standingFrames = new TextureRegion[FACINGS];
        private final TextureRegion[][] walkFrames; // [facing][step]
        private final TextureRegion[][] attackFrames; // [facing][pose]

        public Art(BossType type) {
            standing = new Texture(Gdx.files.internal(type.spriteFile));
            walk = new Texture(Gdx.files.internal(type.walkFile));
            attack = new Texture(Gdx.files.internal(type.attackFile));
            int steps = walk.getHeight() / FRAME_HEIGHT;
            int poses = attack.getHeight() / FRAME_HEIGHT;
            walkFrames = new TextureRegion[FACINGS][steps];
            attackFrames = new TextureRegion[FACINGS][poses];
            for (int facing = 0; facing < FACINGS; facing++) {
                standingFrames[facing] = new TextureRegion(standing, facing * FRAME_WIDTH, 0, FRAME_WIDTH, FRAME_HEIGHT);
                for (int step = 0; step < steps; step++) {
                    walkFrames[facing][step] = new TextureRegion(walk, facing * FRAME_WIDTH, step * FRAME_HEIGHT, FRAME_WIDTH, FRAME_HEIGHT);
                }
                for (int pose = 0; pose < poses; pose++) {
                    attackFrames[facing][pose] = new TextureRegion(attack, facing * FRAME_WIDTH, pose * FRAME_HEIGHT, FRAME_WIDTH, FRAME_HEIGHT);
                }
            }
        }

        public void dispose() {
            standing.dispose();
            walk.dispose();
            attack.dispose();
        }
    }

    public static final int NO_POSE = -1; // standing or walking: not in a row of the attack sheet
    public static final int MAX_POSES = 32;
    // the shapes a warning can be
    public static final int WARNING_NONE = 0;
    public static final int WARNING_CIRCLE = 1; // a circle round (warningX, warningY)
    public static final int WARNING_LANE = 2; // a strip from (warningX, warningY) toward warningAngle, warningRadius either side
    public static final int WARNING_BEAM = 3; // the same strip, with a beam firing along it and no mark on the floor
    public static final int WARNING_SPOTS = 4; // a circle of warningRadius round each of the spots
    public static final int MAX_SPOTS = 16;

    public static final float HIT_RADIUS = 18f; // How close to its feet a melee blow has to land to hit it.
    public static final float BODY_HALF_WIDTH = 17f; // A shot hits the body as it is drawn: this far either side of its middle,
    public static final float BODY_HEIGHT = 66f; // and from its feet up to this high.
    public static final float CHEST_HEIGHT = 44f;
    private static final int FACINGS = 8;
    private static final int FRAME_WIDTH = 160;
    private static final int FRAME_HEIGHT = 152;
    private static final float FEET_X = 80f; // Where the middle of the feet is in a frame, from its bottom-left corner.
    private static final float FEET_Y = 40f;
    // The part of the boss that walls stop: a box around the feet, as wide as its body, so its
    // shoulders do not pass through a pillar it walks beside. It is wider than a tile: a boss
    // cannot go through a one-tile gap, and its routes keep a tile clear of walls on each side.
    private static final float HITBOX_WIDTH = 40f;
    private static final float HITBOX_HEIGHT = 12f;
    private static final float ARRIVED_DISTANCE = 2f;
    private static final float REACH_STEP = 4f; // A line's way to a wall is felt out this many pixels at a time.
    // Robots a boss calls in: where they can land, in tiles from the boss, and how their arrival looks.
    private static final int SOLO_MINIONS = 3; // One more per extra player and per phase.
    private static final float SUMMON_TIME = 1.6f;
    private static final float SUMMON_COOLDOWN = 10f; // Attack time from one landing until the next call.
    private static final int[][] LANDING_OFFSETS = {{3, 0}, {-3, 0}, {0, 3}, {0, -3}, {2, 2}, {-2, 2}, {2, -2}, {-2, -2}};
    private static final float LANDING_RADIUS = 15f; // The mark on the floor where each one will land.
    private static final float LANDING_SHAKE = 5f;
    private static final float COLUMN_HEIGHT = 220f; // The column of light over each mark: how tall it is,
    private static final float COLUMN_WIDE = 22f; // how wide when it first shows,
    private static final float COLUMN_NARROW = 5f; // and how narrow as the robot arrives.
    private static final Color COLUMN_COLOR = new Color(1f, 0.2f, 0.15f, 1f);
    private static final float WALK_FPS = 5f; // Steps of the walk cycle per second at its own walking speed.
    private static final float WAKE_RANGE = 7f * TileMap.TILE_SIZE; // A hero this close, in plain view, wakes it.
    private static final float LEASH_RANGE = 14f * TileMap.TILE_SIZE; // It forgets heroes further off than this.
    private static final float GIVE_UP_TIME = 4f; // Seconds with no hero in range before it goes home.
    private static final float MEND_RATE = 0.2f; // The share of its health it gets back each second on the way home.
    private static final float REPATH_INTERVAL = 0.4f;
    private static final float STUCK_TIME = 0.5f; // Walking straight at a hero and getting nowhere for this long, it goes round.
    private static final float DETOUR_TIME = 1.5f;
    private static final float[] PHASE_TEMPO = {1f, 0.8f, 0.62f}; // What its wind-ups and pauses are multiplied by in each phase.
    private static final float HURT_FLASH_TIME = 0.12f;
    private static final float HURT_FLASH = 0.6f;
    private static final int BAR_WIDTH = 60;
    private static final Color HEALTH_COLOR = new Color(0xd92a2aff);
    private static final Color PHASE_MARK = new Color(0x12131fff);
    private static final Color WARNING_COLOR = new Color(1f, 0.25f, 0.18f, 0.16f); // the whole shape a blow will cover,
    private static final Color WARNING_FILL = new Color(1f, 0.3f, 0.2f, 0.22f); // and the part that fills up as it gets near
    private static final int WARNING_STRIPE = 2; // A warning is drawn in strips this many map pixels tall.
    private static final int[] COLUMN_BY_ANGLE = {6, 5, 4, 3, 2, 1, 0, 7};

    public final BossType type;
    public final int id; // which of the map's boss spawns it came from, counting from the bottom of the map
    protected final TileMap tileMap;
    protected final GameWorld world;
    private final Art art;
    private final float homeX;
    private final float homeY;
    protected float x;
    protected float y;
    protected float lookAngle = -90f;
    protected float health;
    private float hurtTimer;
    private boolean moving;
    private float walkTime;
    private int lastStride = -1;
    private int lastWarning = WARNING_NONE;
    private int lastPhase = -1;
    private int pose = NO_POSE;
    private boolean awake;
    private int phase;
    private float unseenTimer;
    private ArrayList<GridPoint2> path = new ArrayList<>();
    private final HashMap<GridPoint2, Integer> searchCosts = new HashMap<>(); // for the paths cheat
    private long searchTime;
    private float repathTimer;
    private float stuckTimer;
    private float detourTimer;
    protected int warningKind = WARNING_NONE;
    protected float warningX;
    protected float warningY;
    protected float warningRadius;
    protected float warningAngle;
    protected float warningLength;
    protected float warningProgress; // 0 to 1: how near the blow is
    protected float[] spots = {}; // the spots a warning marks (a volley coming down, robots landing): x then y of each
    protected float[] orbs = {}; // what an attack has left loose in the room, for the subclass to draw: x then y of the floor under each
    private final ArrayList<GridPoint2> landings = new ArrayList<>(); // the tiles robots being called in will land on
    private final ArrayList<Integer> minions = new ArrayList<>();
    private float summonCooldown;

    protected Boss(BossType type, int id, Art art, TileMap tileMap, GameWorld world, GridPoint2 spawnTile) {
        this.type = type;
        this.id = id;
        this.art = art;
        this.tileMap = tileMap;
        this.world = world;
        homeX = x = spawnTile.x * TileMap.TILE_SIZE + TileMap.TILE_SIZE / 2f;
        homeY = y = tileMap.standingY(spawnTile.x, spawnTile.y, HITBOX_HEIGHT);
        health = getMaxHealth();
    }

    /**
     * What the boss does this frame while a fight is on. target is the nearest hero in
     * range, or null if there is none just now.
     */
    protected abstract void think(float deltaSeconds, Hero target, ArrayList<Hero> heroes);

    /** Whether it is in the middle of an attack. It does not give up and go home while it is. */
    protected abstract boolean isBusy();

    /** Called when it gives up the fight: the subclass forgets whatever it was doing. */
    protected abstract void calmDown();

    /** Called on every computer when the pose changes, so the effects that go with a pose play for everyone. */
    protected abstract void poseChanged(int before, int after);

    /** Call once a frame on the computer that runs the fight. */
    public void update(float deltaSeconds, ArrayList<Hero> heroes) {
        moving = false;
        hurtTimer = Math.max(0f, hurtTimer - deltaSeconds);
        phase = phaseFor(health);

        if (!awake) {
            for (Hero hero : heroes) {
                if (distanceTo(hero) <= WAKE_RANGE && tileMap.hasClearLine(x, y, hero.getX(), hero.getY())) awake = true;
            }
            if (!awake) return;
        }

        Hero target = null;
        for (Hero hero : heroes) {
            if (distanceTo(hero) > LEASH_RANGE) continue;
            if (target == null || distanceTo(hero) < distanceTo(target)) target = hero;
        }
        unseenTimer = target == null ? unseenTimer + deltaSeconds : 0f;
        if (unseenTimer >= GIVE_UP_TIME && !isBusy()) {
            goHome(deltaSeconds);
            return;
        }
        summonCooldown = Math.max(0f, summonCooldown - deltaSeconds * PartyDifficulty.ATTACK_SPEED);
        think(deltaSeconds, target, heroes);
    }

    /** Walks back to where it started, mending as it goes, and sleeps again once it is there. */
    private void goHome(float deltaSeconds) {
        calmDown();
        setPose(NO_POSE);
        warningKind = WARNING_NONE;
        health = Math.min(getMaxHealth(), health + getMaxHealth() * MEND_RATE * deltaSeconds);
        if (walkToward(homeX, homeY, type.walkSpeed, deltaSeconds)) {
            lookAngle = -90f;
            awake = false;
            unseenTimer = 0f;
        }
    }

    private static int phaseFor(float health, float maxHealth) {
        return health > maxHealth * 2f / 3f ? 0 : health > maxHealth / 3f ? 1 : 2;
    }

    private int phaseFor(float health) {
        return phaseFor(health, getMaxHealth());
    }

    /** 0 at first, 1 below two thirds of its health, 2 below one third. */
    protected int getPhase() {
        return phase;
    }

    /** What to multiply a wind-up or a pause by: 1 at first, less in each later phase. */
    protected float tempo() {
        return PHASE_TEMPO[phase] / world.getDifficulty().bossRate;
    }

    /** Follow phase and party pitch. The pose change stops the cue when the wind-up ends. */
    protected void playWindup(SoundCue cue) {
        cue.playAt(x, y, 1f, PHASE_TEMPO[1] / tempo());
    }

    /**
     * Walks toward (targetX, targetY): straight at it when nothing is in the way, otherwise
     * along the shortest route over the tiles. Returns true once it is there.
     */
    protected boolean walkToward(float targetX, float targetY, float speed, float deltaSeconds) {
        if (Math.hypot(targetX - x, targetY - y) <= ARRIVED_DISTANCE) return true;
        detourTimer = Math.max(0f, detourTimer - deltaSeconds);
        float beforeX = x;
        float beforeY = y;
        if (detourTimer <= 0f && hasClearWay(targetX, targetY)) {
            path.clear();
            step(targetX, targetY, speed, deltaSeconds);
            stuckTimer = x == beforeX && y == beforeY ? stuckTimer + deltaSeconds : 0f;
            if (stuckTimer >= STUCK_TIME) {
                // something low is in the way (a barrel, say): take the route round it for a while
                detourTimer = DETOUR_TIME;
                stuckTimer = 0f;
            }
            return false;
        }
        repathTimer -= deltaSeconds;
        if (repathTimer <= 0f || path.isEmpty()) {
            GridPoint2 from = tileOf(x, y);
            GridPoint2 to = tileOf(targetX, targetY);
            path = Pathfinder.findPath(from, to, tile -> tile.equals(from) || tile.equals(to) || hasRoom(tile), searchCosts);
            searchTime = System.nanoTime();
            // standing against a wall, it cannot get to the middle of its own tile: head for the next one
            if (path.size() > 1 && !hasRoom(path.get(0))) path.remove(0);
            else skipTileBehind(path);
            repathTimer = REPATH_INTERVAL;
        }
        if (path.isEmpty()) return false;
        GridPoint2 next = path.get(0);
        float nextX = tileCenterX(next.x);
        float nextY = tileFeetY(next);
        if (Math.hypot(nextX - x, nextY - y) <= ARRIVED_DISTANCE) {
            path.remove(0);
        } else {
            step(nextX, nextY, speed, deltaSeconds);
        }
        return false;
    }

    @Override
    public ArrayList<GridPoint2> getPath() {
        return path;
    }

    @Override
    public HashMap<GridPoint2, Integer> getSearchCosts() {
        return searchCosts;
    }

    @Override
    public long getSearchTime() {
        return searchTime;
    }

    /**
     * Whether the boss fits in a tile: it is wider than one, so the tile and the ones to its
     * left and right must all be clear.
     */
    private boolean hasRoom(GridPoint2 tile) {
        return !tileMap.isSolid(tile.x, tile.y) && !tileMap.isSolid(tile.x - 1, tile.y) && !tileMap.isSolid(tile.x + 1, tile.y);
    }

    /**
     * Whether it can walk straight to (targetX, targetY). It is wide, so a clear line from its
     * middle is not enough: its left and right edges must have a clear line too, or it would
     * catch a shoulder on the corner of a pillar it was walking past.
     */
    private boolean hasClearWay(float targetX, float targetY) {
        float toX = targetX - x;
        float toY = targetY - y;
        float distance = (float) Math.hypot(toX, toY);
        if (distance == 0f) return true;
        float sideX = -toY / distance * HITBOX_WIDTH / 2f;
        float sideY = toX / distance * HITBOX_WIDTH / 2f;
        float middle = y + HITBOX_HEIGHT / 2f;
        float targetMiddle = targetY + HITBOX_HEIGHT / 2f;
        return tileMap.hasClearLine(x, middle, targetX, targetMiddle)
                && tileMap.hasClearLine(x + sideX, middle + sideY, targetX + sideX, targetMiddle + sideY)
                && tileMap.hasClearLine(x - sideX, middle - sideY, targetX - sideX, targetMiddle - sideY);
    }

    private void skipTileBehind(ArrayList<GridPoint2> route) {
        if (route.size() < 2) return;
        float firstX = tileCenterX(route.get(0).x);
        float firstY = tileFeetY(route.get(0));
        float towardX = tileCenterX(route.get(1).x) - firstX;
        float towardY = tileFeetY(route.get(1)) - firstY;
        if ((x - firstX) * towardX + (y - firstY) * towardY > 0f) route.remove(0);
    }

    private static float tileCenterX(int col) {
        return col * TileMap.TILE_SIZE + TileMap.TILE_SIZE / 2f;
    }

    /** Where its feet are when it stands in the middle of the part of a tile it can stand on. */
    private float tileFeetY(GridPoint2 tile) {
        return tileMap.standingY(tile.x, tile.y, HITBOX_HEIGHT);
    }

    /** One frame's walk toward a spot, each axis on its own so it slides along walls, turning to look that way. */
    private void step(float targetX, float targetY, float speed, float deltaSeconds) {
        float toX = targetX - x;
        float toY = targetY - y;
        float distance = (float) Math.hypot(toX, toY);
        if (distance == 0f) return;
        float length = Math.min(distance, speed * deltaSeconds);
        float startX = x;
        float startY = y;
        if (!blockedAt(x + toX / distance * length, y)) x += toX / distance * length;
        if (!blockedAt(x, y + toY / distance * length)) y += toY / distance * length;
        lookAngle = MathUtils.atan2(toY, toX) * MathUtils.radiansToDegrees;
        if (x != startX || y != startY) {
            moving = true;
            walkTime += deltaSeconds * speed / type.walkSpeed;
        }
    }

    /** Moves by (moveX, moveY) in one piece. Returns false, without moving, if something solid is in the way. */
    protected boolean moveBy(float moveX, float moveY) {
        if (blockedAt(x + moveX, y + moveY)) return false;
        x += moveX;
        y += moveY;
        return true;
    }

    protected boolean blockedAt(float feetX, float feetY) {
        return tileMap.overlapsSolid(feetX, feetY + HITBOX_HEIGHT / 2f, HITBOX_WIDTH, HITBOX_HEIGHT);
    }

    protected void lookToward(float targetX, float targetY) {
        if (targetX != x || targetY != y) lookAngle = MathUtils.atan2(targetY - y, targetX - x) * MathUtils.radiansToDegrees;
    }

    protected float distanceTo(Hero hero) {
        return (float) Math.hypot(hero.getX() - x, hero.getY() - y);
    }

    protected float angleTo(float targetX, float targetY) {
        return MathUtils.atan2(targetY - y, targetX - x) * MathUtils.radiansToDegrees;
    }

    /** The difference between two directions in degrees, from -180 to 180. */
    protected static float angleBetween(float a, float b) {
        return ((a - b) % 360f + 540f) % 360f - 180f;
    }

    private static GridPoint2 tileOf(float x, float y) {
        return new GridPoint2((int) Math.floor(x / TileMap.TILE_SIZE), (int) Math.floor(y / TileMap.TILE_SIZE));
    }

    /** Shows a row of the attack sheet, or NO_POSE to stand or walk as usual. */
    protected void setPose(int newPose) {
        if (newPose == pose) return;
        int before = pose;
        pose = newPose;
        poseChanged(before, newPose);
    }

    protected int getPose() {
        return pose;
    }

    /** Takes damage and wakes up. Returns true if that destroyed it. */
    public boolean takeDamage(float amount) {
        awake = true;
        unseenTimer = 0f;
        health -= amount;
        hurtTimer = Math.max(hurtTimer, HURT_FLASH_TIME);
        return health <= 0f;
    }

    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    public boolean isAwake() {
        return awake;
    }

    public float getHealth() {
        return health;
    }

    public float getMaxHealth() {
        return type.maxHealth * world.getDifficulty().bossHealth;
    }

    void scaleHealth(PartyDifficulty before, PartyDifficulty after) {
        // Round only once so a boss right at a phase boundary stays in that phase.
        health = (float) ((double) health * after.bossHealth / before.bossHealth);
    }

    /** Whether a shot drawn at (shotX, shotY) on screen is on the boss's body. */
    public boolean isStruckAt(float shotX, float shotY) {
        return Math.abs(shotX - x) <= BODY_HALF_WIDTH && shotY >= y && shotY <= y + BODY_HEIGHT;
    }

    /** The map row its feet are in, used to draw it in front of or behind walls. */
    public int getRow() {
        return TileMap.rowAt(y);
    }

    public BossState snapshot() {
        BossState state = new BossState();
        state.id = id;
        state.type = type;
        state.x = x;
        state.y = y;
        state.lookAngle = lookAngle;
        // A projectile can finish the boss after its turn. Keep that last cast in the snapshot.
        state.health = Math.max(0f, health);
        state.hurtTime = hurtTimer;
        state.walkTime = walkTime;
        state.moving = moving;
        state.awake = awake;
        state.pose = pose;
        state.warningKind = warningKind;
        state.warningX = warningX;
        state.warningY = warningY;
        state.warningRadius = warningRadius;
        state.warningAngle = warningAngle;
        state.warningLength = warningLength;
        state.warningProgress = warningProgress;
        state.spots = spots;
        state.orbs = orbs;
        return state;
    }

    /** Makes this boss look like the host's: for the computers that only draw the fight. */
    public void applySnapshot(BossState state) {
        x = state.x;
        y = state.y;
        lookAngle = state.lookAngle;
        health = state.health;
        phase = phaseFor(health);
        hurtTimer = state.hurtTime;
        walkTime = state.walkTime;
        moving = state.moving;
        awake = state.awake;
        warningKind = state.warningKind;
        warningX = state.warningX;
        warningY = state.warningY;
        warningRadius = state.warningRadius;
        warningAngle = state.warningAngle;
        warningLength = state.warningLength;
        warningProgress = state.warningProgress;
        spots = state.spots;
        orbs = state.orbs;
        setPose(Math.min(state.pose, art.attackFrames[0].length - 1));
    }

    void updateSounds() {
        if (type == BossType.WARDEN && warningKind != lastWarning) {
            if (lastWarning == WARNING_SPOTS) playLandings();
            if (warningKind != WARNING_NONE) SoundCue.BOSS_WARNING.playAt(x, y);
        }
        lastWarning = warningKind;
        if (awake && phase > lastPhase && type != BossType.WARDEN) {
            SoundCue wake = type == BossType.BOMBARD ? SoundCue.BOMBARD_WAKE : SoundCue.ARCHON_WAKE;
            wake.playAt(x, y, lastPhase < 0 ? 1f : 0.8f, 1f + phase * 0.12f);
        }
        lastPhase = awake ? phase : -1;
        if (moving && (type == BossType.WARDEN || type == BossType.BOMBARD)) {
            // Two footsteps per six-frame walk cycle.
            int stride = (int) (walkTime * WALK_FPS) / 3;
            if (stride != lastStride) {
                if (type == BossType.WARDEN) SoundCue.WARDEN_STRIDE.playAt(x, y);
                else SoundCue.BOMBARD_STRIDE.playAt(x, y, 1f, stride % 2 == 0 ? 0.93f : 1.07f);
            }
            lastStride = stride;
        }
    }

    /** Bring the score forward in later phases and fade it near the edge of the arena. */
    float battleIntensity() {
        if (!awake) return 0f;
        float distance = (float) Math.sqrt(SoundCue.distanceSquared(x, y));
        float proximity = MathUtils.clamp((LEASH_RANGE - distance) / (LEASH_RANGE - WAKE_RANGE), 0f, 1f);
        return proximity * (0.8f + phase * 0.2f);
    }

    void playDefeat() {
        SoundCue.ROBOT_DEFEAT.playAt(x, y, 1.45f, 0.7f);
    }

    public void draw(SpriteBatch batch) {
        // 360 / 8 = 45 degrees per facing, each reaching 22.5 degrees either side of its center.
        int column = COLUMN_BY_ANGLE[Math.floorMod(Math.round(lookAngle / 45f), 8)];
        TextureRegion frame;
        if (pose != NO_POSE) {
            frame = art.attackFrames[column][pose];
        } else if (moving) {
            TextureRegion[] cycle = art.walkFrames[column];
            frame = cycle[(int) (walkTime * WALK_FPS) % cycle.length];
        } else {
            frame = art.standingFrames[column];
        }
        float drawX = Math.round(x - FEET_X);
        float drawY = Math.round(y - FEET_Y);
        batch.draw(frame, drawX, drawY);
        if (hurtTimer > 0f) {
            // drawn again, added on top, so the boss flashes
            batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
            batch.setColor(1f, 1f, 1f, HURT_FLASH * Math.min(1f, hurtTimer / HURT_FLASH_TIME));
            batch.draw(frame, drawX, drawY);
            batch.setColor(Color.WHITE);
            batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        }
    }

    /** Between attacks, mark only the reinforcements needed to reach this phase's limit. */
    protected boolean markReinforcements() {
        if (summonCooldown > 0f) return false;
        minions.removeIf(id -> !world.hasEnemy(id));
        int limit = SOLO_MINIONS + (world.getDifficulty().players - 1) + getPhase();
        int count = limit - minions.size();
        if (count <= 0) return false;

        landings.clear();
        GridPoint2 here = tileOf(x, y);
        int first = MathUtils.random(LANDING_OFFSETS.length - 1);
        for (int i = 0; i < LANDING_OFFSETS.length && landings.size() < count; i++) {
            int[] offset = LANDING_OFFSETS[(first + i) % LANDING_OFFSETS.length];
            GridPoint2 tile = new GridPoint2(here.x + offset[0], here.y + offset[1]);
            if (tileMap.isSolid(tile.x, tile.y)) continue;
            // A surviving robot still owns its spawn tile's ID, even after it moves.
            if (world.hasEnemy(tile.y * tileMap.getCols() + tile.x)) continue;
            landings.add(tile);
        }
        spots = new float[landings.size() * 2];
        for (int i = 0; i < landings.size(); i++) {
            spots[i * 2] = (landings.get(i).x + 0.5f) * TileMap.TILE_SIZE;
            spots[i * 2 + 1] = (landings.get(i).y + 0.5f) * TileMap.TILE_SIZE;
        }
        return !landings.isEmpty();
    }

    /** Keep the marked wave fixed during its warning, even if another player joins. */
    protected boolean updateSummon(float timer, int summonPose) {
        float arriving = SUMMON_TIME * tempo();
        if (timer < arriving) {
            setPose(summonPose);
            warningKind = WARNING_SPOTS;
            warningRadius = LANDING_RADIUS;
            warningProgress = timer / arriving;
            return false;
        }
        for (int i = 0; i < landings.size(); i++) {
            int id = world.spawnEnemy(type.minionAt(i), landings.get(i));
            if (id >= 0) minions.add(id);
        }
        summonCooldown = SUMMON_COOLDOWN;
        return true;
    }

    /** Play the landing effects on every computer when the warning ends. */
    protected void playLandings() {
        playNearestSpot(SoundCue.MINION_LAND);
        for (int i = 0; i + 1 < spots.length; i += 2) {
            world.playEffect(EffectType.SHOCKWAVE, spots[i], spots[i + 1], 0f, true);
            world.playEffect(EffectType.BLAST, spots[i], spots[i + 1] + GameWorld.FLIGHT_HEIGHT, 0f);
            MapCamera.shakeAt(spots[i], spots[i + 1], LANDING_SHAKE);
        }
    }

    /** Simultaneous impacts share one sound, positioned at the closest mark for each listener. */
    protected void playNearestSpot(SoundCue cue) {
        int nearest = -1;
        float closest = Float.MAX_VALUE;
        for (int i = 0; i + 1 < spots.length; i += 2) {
            float distance = SoundCue.distanceSquared(spots[i], spots[i + 1]);
            if (distance < closest) {
                nearest = i;
                closest = distance;
            }
        }
        if (nearest >= 0) cue.playAt(spots[nearest], spots[nearest + 1]);
    }

    /** A column of light over each landing mark: wide and faint at first, tight and bright as the robot arrives. */
    protected void drawLandingColumns(SpriteBatch batch, Texture pixel) {
        float width = MathUtils.lerp(COLUMN_WIDE, COLUMN_NARROW, warningProgress);
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
        for (int i = 0; i + 1 < spots.length; i += 2) {
            batch.setColor(COLUMN_COLOR.r, COLUMN_COLOR.g, COLUMN_COLOR.b, 0.12f + 0.3f * warningProgress);
            batch.draw(pixel, spots[i] - width / 2f, spots[i + 1], width, COLUMN_HEIGHT);
            batch.setColor(1f, 0.85f, 0.8f, 0.5f * warningProgress * warningProgress);
            batch.draw(pixel, spots[i] - width / 6f, spots[i + 1], width / 3f, COLUMN_HEIGHT);
        }
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        batch.setColor(Color.WHITE);
    }

    public void drawAttack(SpriteBatch batch, Texture pixel) {
        if (warningKind == WARNING_SPOTS) drawLandingColumns(batch, pixel);
    }

    /**
     * Draws what an attack has left loose in the room (projectiles)
     */
    public void drawLoose(SpriteBatch batch, int row) {
    }

    /** Has the walls in front of those loose things drawn see-through round them. Called every frame. */
    public void revealLoose() {
    }

    /** How far a straight line from (fromX, fromY) toward `angle` degrees gets before a wall stops it, up to `limit`. */
    protected float reachBeforeWall(float fromX, float fromY, float angle, float limit) {
        float alongX = MathUtils.cosDeg(angle);
        float alongY = MathUtils.sinDeg(angle);
        float reach = 0f;
        while (reach < limit && !tileMap.isWallAt(fromX + alongX * (reach + REACH_STEP), fromY + alongY * (reach + REACH_STEP))) reach += REACH_STEP;
        return reach;
    }

    /** Draws the health bar over its head, with a mark at each third where it changes phase. Hidden while it sleeps unhurt. */
    public void drawBar(SpriteBatch batch, Texture pixel) {
        if (!awake && health >= getMaxHealth()) return;
        float bottom = Math.round(y) + BODY_HEIGHT + 12f;
        StatusBar.draw(batch, pixel, x, bottom, BAR_WIDTH, health / getMaxHealth(), HEALTH_COLOR);
        float left = Math.round(x) - BAR_WIDTH / 2;
        batch.setColor(PHASE_MARK);
        for (int third = 1; third <= 2; third++) {
            batch.draw(pixel, left + 1 + Math.round((BAR_WIDTH - 2) * third / 3f), bottom + 1, 1, StatusBar.HEIGHT - 2);
        }
        batch.setColor(Color.WHITE);
    }

    public void drawWarning(SpriteBatch batch, Texture pixel, int mapRow) {
        // a firing beam is its own warning: nothing is drawn on the floor under it
        if (warningKind == WARNING_NONE || warningKind == WARNING_BEAM || mapRow < 0 || mapRow >= tileMap.getRows()) return;
        float progress = MathUtils.clamp(warningProgress, 0f, 1f);
        for (int stripe = mapRow * TileMap.TILE_SIZE; stripe < (mapRow + 1) * TileMap.TILE_SIZE; stripe += WARNING_STRIPE) {
            float middle = stripe + WARNING_STRIPE / 2f;
            if (warningKind == WARNING_CIRCLE) {
                drawCircleStripe(batch, pixel, mapRow, stripe, middle, warningX, warningY, warningRadius, WARNING_COLOR);
                drawCircleStripe(batch, pixel, mapRow, stripe, middle, warningX, warningY, warningRadius * progress, WARNING_FILL);
            } else if (warningKind == WARNING_SPOTS) {
                for (int i = 0; i + 1 < spots.length; i += 2) {
                    drawCircleStripe(batch, pixel, mapRow, stripe, middle, spots[i], spots[i + 1], warningRadius, WARNING_COLOR);
                    drawCircleStripe(batch, pixel, mapRow, stripe, middle, spots[i], spots[i + 1], warningRadius * progress, WARNING_FILL);
                }
            } else if (warningKind == WARNING_LANE) {
                drawLaneStripe(batch, pixel, mapRow, stripe, middle, warningLength, WARNING_COLOR);
                drawLaneStripe(batch, pixel, mapRow, stripe, middle, warningLength * progress, WARNING_FILL);
            }
        }
        batch.setColor(Color.WHITE);
    }

    private void drawCircleStripe(SpriteBatch batch, Texture pixel, int mapRow, int stripe, float middle,
                                  float centerX, float centerY, float radius, Color color) {
        float up = middle - centerY;
        if (Math.abs(up) >= radius) return;
        float half = (float) Math.sqrt(radius * radius - up * up);
        drawStripe(batch, pixel, mapRow, stripe, centerX - half, centerX + half, color);
    }

    private void drawLaneStripe(SpriteBatch batch, Texture pixel, int mapRow, int stripe, float middle, float length, Color color) {
        if (length <= 0f) return;
        float alongX = MathUtils.cosDeg(warningAngle);
        float alongY = MathUtils.sinDeg(warningAngle);
        float sideX = -alongY * warningRadius;
        float sideY = alongX * warningRadius;
        float endX = warningX + alongX * length;
        float endY = warningY + alongY * length;
        // the strip's four corners, in order round it
        float[] cornerX = {warningX + sideX, endX + sideX, endX - sideX, warningX - sideX};
        float[] cornerY = {warningY + sideY, endY + sideY, endY - sideY, warningY - sideY};
        float left = Float.MAX_VALUE;
        float right = -Float.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            int next = (i + 1) % 4;
            float fromY = cornerY[i];
            float toY = cornerY[next];
            if ((fromY <= middle) == (toY <= middle)) continue; // this edge does not cross the strip
            float crossing = cornerX[i] + (cornerX[next] - cornerX[i]) * (middle - fromY) / (toY - fromY);
            left = Math.min(left, crossing);
            right = Math.max(right, crossing);
        }
        if (left < right) drawStripe(batch, pixel, mapRow, stripe, left, right, color);
    }

    /** One strip of a warning from left to right, a tile at a time so the part over a wall can be left out. */
    private void drawStripe(SpriteBatch batch, Texture pixel, int mapRow, int stripe, float left, float right, Color color) {
        batch.setColor(color);
        int from = Math.round(left);
        int to = Math.round(right);
        for (int col = Math.floorDiv(from, TileMap.TILE_SIZE); col <= Math.floorDiv(to - 1, TileMap.TILE_SIZE); col++) {
            if (tileMap.isWall(col, mapRow)) continue;
            int pieceLeft = Math.max(from, col * TileMap.TILE_SIZE);
            int pieceRight = Math.min(to, (col + 1) * TileMap.TILE_SIZE);
            if (pieceRight > pieceLeft) batch.draw(pixel, pieceLeft, stripe, pieceRight - pieceLeft, WARNING_STRIPE);
        }
    }
}
