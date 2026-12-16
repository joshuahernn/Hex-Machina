import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * How a robot thinks. Adapted from Rebound's Enemy Tanks: the same states, minus Investigate, plus
 * an Attack state of its own (Rebound's tanks just fired while they chased).
 *
 * Patrol State: the robot picks a random tile in its patrol area (the floor within a few
 * steps of where it spawned), walks there, pauses, then picks another. While paused it looks
 * down the most open direction.
 *
 * Noticing State: a hero is in view. The robot stops and looks at where it last saw them
 * while an awareness meter fills: instantly up close, taking up to NOTICE_MAX_TIME at the edge
 * of its sight. If the hero gets out of view the meter drains and the robot goes back to
 * patrolling (or heads home first if it has left its area).
 *
 * Chase State: once the meter fills, the robot runs after the hero, pathfinding across the
 * whole map toward where it last saw them. A melee robot closes in; a ranged one stops at its
 * hold distance while it has a clear line. When the hero is in range and its last attack has
 * cooled down, it attacks. A robot that starts chasing alerts the robots near it.
 *
 * Attack State: the robot stands still through a wind-up, a strike and a recovery. It keeps
 * turning toward the hero for most of the wind-up, then commits to that aim, so a hero who
 * moves late in the wind-up is missed. Then it goes back to chasing.
 *
 * Search State: the robot reached the spot where it last saw the hero without finding them.
 * It stops and looks around in random directions for SEARCH_TIME.
 *
 * Return State: the search came up empty, so the robot walks back to its patrol area at
 * patrol speed, then patrols again. Seeing a hero while searching or returning starts the
 * Noticing State again.
 *
 * A robot that is hit, even by a hero it never saw, skips straight to the Chase State. The hit
 * also staggers it: it stops for a moment, and if it was winding up an attack the attack is
 * called off. A robot that has just been staggered cannot be staggered again for a little
 * while, so quick hits cannot hold it helpless.
 *
 * What a robot can see: a cone ahead of it, VISION_ANGLE wide and VISION_RANGE long, plus a
 * circle NEAR_RANGE round it so nobody can stand right behind it unnoticed. Walls block both.
 */
public class EnemyAI implements RouteWalker {
    public static final float PATROL_PAUSE_MIN = 2f;
    public static final float PATROL_PAUSE_MAX = 5f;
    public static final int PATROL_AREA_STEPS = 6; // The patrol area is every floor tile within this many steps of the spawn.
    public static final int PATROL_MIN_DISTANCE = 3;
    public static final float STUCK_TIME = 2f; // A robot making no headway for this long gives up on where it was going.
    public static final float NODE_REACH = 10f; // A tile on a robot's path counts as reached from this far off its middle.
    public static final float HEADWAY = 1f; // Getting this much nearer the next tile counts as headway.
    public static final float VISION_RANGE = 7 * TileMap.TILE_SIZE;
    public static final float VISION_ANGLE = 100f;
    public static final float NEAR_RANGE = 2 * TileMap.TILE_SIZE;
    public static final float NOTICE_INSTANT_DISTANCE = 2f * TileMap.TILE_SIZE;
    public static final float NOTICE_MIN_TIME = 0.35f; // Just beyond the instant distance,
    public static final float NOTICE_MAX_TIME = 1.4f; // and at the edge of its sight.
    public static final float AWARENESS_DRAIN_TIME = 1.5f;
    public static final float CHASE_SIGHT_RANGE = 10 * TileMap.TILE_SIZE; // A chasing robot keeps track of a hero out to here.
    public static final float REPATH_INTERVAL = 0.4f;
    public static final float DIRECT_DISTANCE = 1.5f * TileMap.TILE_SIZE; // This close with a clear line, it walks straight at the hero.
    public static final float MELEE_STOP = 0.75f; // A melee robot stops this much of its attack range short of the hero.
    public static final float AIM_LOCK = 0.7f; // How far through the wind-up the robot stops turning to follow its target.
    public static final float MELEE_ARC = 100f; // A melee strike hits heroes within this wide a cone of where it was aimed.
    public static final float MELEE_SLACK = 6f; // And this much further off than the range the attack started at.
    public static final float SHOT_HEIGHT = 20f; // How high above the floor a robot's shot leaves.
    public static final float MUZZLE_DISTANCE = 12f; // And how far in front of it.
    public static final float SEARCH_TIME = 3f;
    public static final float SEARCH_LOOK_INTERVAL = 0.8f;
    public static final float STAGGER_TIME = 0.3f; // Seconds a hit robot stands stunned.
    public static final float STAGGER_GUARD = 1.5f; // Seconds after a stagger before another hit can stagger it again.
    public static final float STAGGER_COOLDOWN = 0.6f; // An attack called off by a stagger can be tried again after this long.
    public static final float ALERT_RANGE = 5 * TileMap.TILE_SIZE; // A robot that starts chasing alerts others this close, with a clear line.
    // The detection zone is shown as a faint tint on the floor while the robot is calm, and a
    // stronger one while it is noticing someone. A robot that is chasing or attacking shows none.
    public static final float ZONE_SHOWN_WITHIN = 20 * TileMap.TILE_SIZE; // Only for robots this close to a hero.
    private static final int TARGET_ATTEMPTS = 10;
    private static final float[] LOOK_DIRECTIONS = {0f, 90f, 180f, 270f};
    private static final int[][] LOOK_OFFSETS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}};

    private enum State { PATROL, NOTICING, CHASE, ATTACK, SEARCH, RETURN }

    private final Enemy enemy;
    private final TileMap tileMap;
    private final GameWorld world;
    private final ArrayList<GridPoint2> patrolArea;
    private final GridPoint2 homeTile;
    private State state = State.PATROL;
    private ArrayList<GridPoint2> path = new ArrayList<>();
    private final HashMap<GridPoint2, Integer> searchCosts = new HashMap<>(); // for the paths cheat
    private long searchTime;
    private float pauseTimer;
    private float stuckTimer;
    private ArrayList<GridPoint2> trackedPath; // the path, and the tile on it, that stuckTimer is timing
    private GridPoint2 trackedNode;
    private float nearestYet; // the nearest the robot has been to that tile so far
    private float awareness;
    private float lastSeenX;
    private float lastSeenY;
    private float repathTimer;
    private float searchTimer;
    private float lookTimer;
    private float attackTimer;
    private float cooldown;
    private boolean struck;
    private float aimX;
    private float aimY;
    private float staggerTimer;
    private float staggerGuard;
    private boolean zoneShown;

    public EnemyAI(Enemy enemy, TileMap tileMap, GameWorld world) {
        this.enemy = enemy;
        this.tileMap = tileMap;
        this.world = world;
        homeTile = currentTile();
        patrolArea = Pathfinder.tilesWithin(homeTile, PATROL_AREA_STEPS, this::isOpen);
        startPause();
    }

    public Enemy getEnemy() {
        return enemy;
    }

    public void update(float deltaSeconds, ArrayList<Hero> heroes) {
        cooldown = Math.max(0f, cooldown - deltaSeconds * world.getDifficulty().attackRate);
        staggerGuard = Math.max(0f, staggerGuard - deltaSeconds);
        if (staggerTimer > 0f) {
            staggerTimer -= deltaSeconds;
        } else {
            act(deltaSeconds, heroes);
        }
        enemy.setAwareness(state == State.NOTICING ? awareness : 0f);

        zoneShown = false;
        if (state == State.CHASE || state == State.ATTACK) return;
        for (Hero hero : heroes) {
            if (distanceTo(hero) <= ZONE_SHOWN_WITHIN) zoneShown = true;
        }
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

    public boolean isZoneShown() {
        return zoneShown;
    }

    public boolean isNoticing() {
        return state == State.NOTICING;
    }

    private void act(float deltaSeconds, ArrayList<Hero> heroes) {
        switch (state) {
            case PATROL:
                if (seenHero(heroes) != null) {
                    state = State.NOTICING;
                    notice(deltaSeconds, heroes);
                } else {
                    patrol(deltaSeconds);
                }
                break;
            case NOTICING:
                notice(deltaSeconds, heroes);
                break;
            case CHASE:
                chase(deltaSeconds, heroes);
                break;
            case ATTACK:
                attack(deltaSeconds, heroes);
                break;
            case SEARCH:
                search(deltaSeconds, heroes);
                break;
            case RETURN:
                returnHome(deltaSeconds, heroes);
                break;
        }
    }

    private void patrol(float deltaSeconds) {
        if (patrolArea.size() < 2 || pauseTimer > 0f) {
            pauseTimer = Math.max(0f, pauseTimer - deltaSeconds);
            return;
        }
        if (path.isEmpty()) {
            choosePatrolPath();
            if (path.isEmpty()) {
                startPause();
                return;
            }
        }
        if (followPath(enemy.type.patrolSpeed, deltaSeconds)) startPause();
    }

    private void notice(float deltaSeconds, ArrayList<Hero> heroes) {
        Hero hero = seenHero(heroes);
        if (hero != null) {
            lastSeenX = hero.getX();
            lastSeenY = hero.getY();
            float noticeTime = noticeTime(distanceTo(hero));
            awareness = noticeTime <= 0f ? 1f : awareness + deltaSeconds / noticeTime;
            if (awareness >= 1f) startChase();
        } else {
            awareness -= deltaSeconds / AWARENESS_DRAIN_TIME;
            if (awareness <= 0f) {
                awareness = 0f;
                if (isHome()) {
                    state = State.PATROL;
                    startPause();
                } else {
                    startReturn();
                }
            }
        }
        enemy.lookToward(lastSeenX, lastSeenY);
    }

    /**
     * Seconds a hero must stay in view at this distance before the robot chases:
     * 0 within NOTICE_INSTANT_DISTANCE, then from NOTICE_MIN_TIME growing to NOTICE_MAX_TIME at the edge of its sight.
     */
    private float noticeTime(float distance) {
        if (distance <= NOTICE_INSTANT_DISTANCE) return 0f;
        return MathUtils.lerp(NOTICE_MIN_TIME, NOTICE_MAX_TIME, (distance - NOTICE_INSTANT_DISTANCE) / (VISION_RANGE - NOTICE_INSTANT_DISTANCE));
    }

    private void startChase() {
        boolean wasCalm = state != State.CHASE && state != State.ATTACK;
        state = State.CHASE;
        awareness = 1f;
        path.clear();
        repathTimer = 0f;
        stuckTimer = 0f;
        // Robots near enough to see or hear this one join in.
        if (wasCalm) world.alertEnemiesNear(this, lastSeenX, lastSeenY);
    }

    private void chase(float deltaSeconds, ArrayList<Hero> heroes) {
        float speed = enemy.type.chaseSpeed * world.getDifficulty().pursuit;
        Hero hero = trackedHero(heroes);
        if (hero != null) {
            lastSeenX = hero.getX();
            lastSeenY = hero.getY();
            enemy.lookToward(lastSeenX, lastSeenY);
            float distance = distanceTo(hero);
            if (cooldown <= 0f && distance <= enemy.type.attackRange) {
                startAttack();
                return;
            }
            if (enemy.type.isRanged() && distance <= enemy.type.holdDistance) {
                path.clear();
                return;
            }
            if (distance <= DIRECT_DISTANCE) {
                // close enough to walk straight at them, stopping just short if it strikes in melee
                path.clear();
                if (distance > enemy.type.attackRange * MELEE_STOP) {
                    enemy.moveToward(lastSeenX, lastSeenY, speed, deltaSeconds);
                    enemy.lookToward(lastSeenX, lastSeenY);
                }
                return;
            }
        }

        GridPoint2 target = tileOf(lastSeenX, lastSeenY);
        if (hero == null && currentTile().equals(target)) {
            startSearch();
            return;
        }
        repathTimer -= deltaSeconds;
        if (repathTimer <= 0f || path.isEmpty()) {
            path = planPath(currentTile(), target);
            repathTimer = REPATH_INTERVAL;
        }
        if (path.isEmpty()) {
            if (hero == null) startSearch();
            return;
        }
        if (followPath(speed, deltaSeconds) && hero == null) startSearch();
        if (hero != null) enemy.lookToward(lastSeenX, lastSeenY);
    }

    private void startAttack() {
        state = State.ATTACK;
        attackTimer = 0f;
        struck = false;
        aimX = lastSeenX;
        aimY = lastSeenY;
        path.clear();
    }

    private void attack(float deltaSeconds, ArrayList<Hero> heroes) {
        EnemyType type = enemy.type;
        attackTimer += deltaSeconds * world.getDifficulty().attackRate;
        if (attackTimer < type.windupTime) {
            // It follows its target for most of the wind-up, then commits to where they were.
            Hero hero = trackedHero(heroes);
            if (hero != null && attackTimer < type.windupTime * AIM_LOCK) {
                aimX = hero.getX();
                aimY = hero.getY();
            }
            enemy.lookToward(aimX, aimY);
            enemy.setAttackFrame(attackTimer < type.windupTime * 0.4f ? Enemy.WINDUP_START : Enemy.WINDUP_HELD);
        } else if (!struck || attackTimer < type.windupTime + type.strikeTime) {
            if (!struck) strike(heroes);
            enemy.setAttackFrame(Enemy.STRIKE);
        } else if (attackTimer < type.windupTime + type.strikeTime + type.recoverTime) {
            enemy.setAttackFrame(Enemy.RECOVER);
        } else {
            enemy.setAttackFrame(Enemy.NOT_ATTACKING);
            cooldown = type.cooldown;
            state = State.CHASE;
            repathTimer = 0f;
        }
    }

    /** The moment an attack lands, a melee robot hits whoever is in front of it, a ranged one fires. */
    private void strike(ArrayList<Hero> heroes) {
        struck = true;
        EnemyType type = enemy.type;
        float aimAngle = MathUtils.atan2(aimY - enemy.getY(), aimX - enemy.getX()) * MathUtils.radiansToDegrees;
        if (type.isRanged()) {
            float startX = enemy.getX() + MathUtils.cosDeg(aimAngle) * MUZZLE_DISTANCE;
            float startY = enemy.getY() + MathUtils.sinDeg(aimAngle) * MUZZLE_DISTANCE;
            world.fireEnemyProjectile(type.shot, type.shotImpact, type.damage, startX, startY, aimAngle, type.shotSpeed,
                    SHOT_HEIGHT, (float) Math.hypot(aimX - startX, aimY - startY));
            return;
        }
        for (Hero hero : heroes) {
            if (distanceTo(hero) > type.attackRange + MELEE_SLACK) continue;
            if (!hasClearLine(hero)) continue; // a spear does not reach through a wall
            float toHero = MathUtils.atan2(hero.getY() - enemy.getY(), hero.getX() - enemy.getX()) * MathUtils.radiansToDegrees;
            if (Math.abs(angleBetween(toHero, aimAngle)) > MELEE_ARC / 2f) continue;
            hero.takeDamage(type.damage, enemy.getX(), enemy.getY());
        }
    }

    private void startSearch() {
        state = State.SEARCH;
        searchTimer = SEARCH_TIME;
        lookTimer = 0f;
        path.clear();
    }

    private void search(float deltaSeconds, ArrayList<Hero> heroes) {
        if (seenHero(heroes) != null) {
            state = State.NOTICING;
            notice(deltaSeconds, heroes);
            return;
        }
        searchTimer -= deltaSeconds;
        lookTimer -= deltaSeconds;
        if (lookTimer <= 0f) {
            enemy.setLookAngle(MathUtils.random(360f));
            lookTimer = SEARCH_LOOK_INTERVAL;
        }
        if (searchTimer <= 0f) startReturn();
    }

    private void startReturn() {
        state = State.RETURN;
        awareness = 0f;
        stuckTimer = 0f;
        path = planPath(currentTile(), nearestPatrolTile());
    }

    private void returnHome(float deltaSeconds, ArrayList<Hero> heroes) {
        if (seenHero(heroes) != null) {
            state = State.NOTICING;
            notice(deltaSeconds, heroes);
            return;
        }
        if (path.isEmpty() || followPath(enemy.type.patrolSpeed, deltaSeconds)) {
            path.clear();
            state = State.PATROL;
            startPause();
        }
    }

    /**
     * Called when this robot is hit and survives. It is stunned for a moment, and an attack it
     * had not yet struck with is called off. A strike already under way finishes. Does nothing
     * if the robot was staggered too recently.
     */
    public void stagger() {
        if (staggerGuard > 0f) return;
        staggerTimer = STAGGER_TIME;
        staggerGuard = STAGGER_GUARD;
        if (state == State.ATTACK && !struck) {
            enemy.setAttackFrame(Enemy.NOT_ATTACKING);
            cooldown = STAGGER_COOLDOWN;
            state = State.CHASE;
            repathTimer = 0f;
        }
    }

    /**
     * Called when this robot is hit and survives, or a robot near it starts chasing: unless it
     * is already after someone, it starts chasing toward (x, y).
     */
    public void alertAt(float x, float y) {
        if (state == State.CHASE || state == State.ATTACK) return;
        lastSeenX = x;
        lastSeenY = y;
        startChase();
    }

    /**
     * Walks along path, a list of tiles, dropping each one as the robot gets to it. Returns
     * true when the path is finished, or when the robot has got no nearer the next tile for
     * STUCK_TIME and gives up on it.
     *
     * A tile counts as reached from NODE_REACH away, not only at its very middle. Robots keep
     * each other apart, so several heading for the same tile can never all stand on its middle.
     */
    private boolean followPath(float speed, float deltaSeconds) {
        if (path.isEmpty()) return true;
        GridPoint2 next = path.get(0);
        float nodeX = tileCenterX(next.x);
        float nodeY = tileFeetY(next.y);
        if (path != trackedPath || !next.equals(trackedNode)) {
            // a new tile to head for: start watching for headway afresh
            trackedPath = path;
            trackedNode = next;
            nearestYet = Float.MAX_VALUE;
            stuckTimer = 0f;
        }
        boolean arrived = enemy.moveToward(nodeX, nodeY, speed, deltaSeconds);
        float distance = (float) Math.hypot(nodeX - enemy.getX(), nodeY - enemy.getY());
        if (arrived || distance <= NODE_REACH) {
            path.remove(0);
            stuckTimer = 0f;
            return path.isEmpty();
        }
        if (distance < nearestYet - HEADWAY) {
            nearestYet = distance;
            stuckTimer = 0f;
        } else {
            stuckTimer += deltaSeconds;
        }
        if (stuckTimer > STUCK_TIME) {
            path.clear();
            stuckTimer = 0f;
            return true;
        }
        return false;
    }

    /** The shortest route between two tiles over open floor, without the tile the robot is already past. */
    private ArrayList<GridPoint2> planPath(GridPoint2 from, GridPoint2 to) {
        ArrayList<GridPoint2> route = Pathfinder.findPath(from, to, this::isOpen, searchCosts);
        searchTime = System.nanoTime();
        skipTileBehind(route);
        return route;
    }

    /**
     * A new path starts at the tile the robot is on. If the robot is already past that
     * tile's center toward the second tile, drop the first so it doesn't back up.
     */
    private void skipTileBehind(ArrayList<GridPoint2> route) {
        if (route.size() < 2) return;
        float firstX = tileCenterX(route.get(0).x);
        float firstY = tileFeetY(route.get(0).y);
        float towardX = tileCenterX(route.get(1).x) - firstX;
        float towardY = tileFeetY(route.get(1).y) - firstY;
        if ((enemy.getX() - firstX) * towardX + (enemy.getY() - firstY) * towardY > 0f) route.remove(0);
    }

    /**
     * Picks a random tile in the patrol area, preferring one at least PATROL_MIN_DISTANCE
     * tiles away, and plans the route to it.
     */
    private void choosePatrolPath() {
        GridPoint2 current = currentTile();
        GridPoint2 target = null;
        for (int attempt = 0; attempt < TARGET_ATTEMPTS; attempt++) {
            GridPoint2 candidate = patrolArea.get(MathUtils.random(patrolArea.size() - 1));
            int distance = Math.abs(candidate.x - current.x) + Math.abs(candidate.y - current.y);
            if (distance >= PATROL_MIN_DISTANCE) {
                target = candidate;
                break;
            }
            if (target == null && distance > 0) target = candidate;
        }
        path = target == null ? new ArrayList<>() : planPath(current, target);
        stuckTimer = 0f;
    }

    private void startPause() {
        pauseTimer = MathUtils.random(PATROL_PAUSE_MIN, PATROL_PAUSE_MAX);
        path.clear();
        enemy.setLookAngle(mostOpenDirection());
    }

    /** The direction with the most floor before something solid. Picked at random on a tie. */
    private float mostOpenDirection() {
        GridPoint2 tile = currentTile();
        ArrayList<Float> best = new ArrayList<>();
        int bestDistance = -1;
        for (int i = 0; i < LOOK_DIRECTIONS.length; i++) {
            int distance = 0;
            while (!tileMap.isSolid(tile.x + LOOK_OFFSETS[i][0] * (distance + 1), tile.y + LOOK_OFFSETS[i][1] * (distance + 1))) {
                distance++;
            }
            if (distance > bestDistance) {
                best.clear();
                bestDistance = distance;
            }
            if (distance == bestDistance) best.add(LOOK_DIRECTIONS[i]);
        }
        return best.get(MathUtils.random(best.size() - 1));
    }

    /** The nearest hero this robot can see, in its cone or its close circle. Null if it sees none. */
    private Hero seenHero(ArrayList<Hero> heroes) {
        Hero nearest = null;
        for (Hero hero : heroes) {
            if (!canSee(hero)) continue;
            if (nearest == null || distanceTo(hero) < distanceTo(nearest)) nearest = hero;
        }
        return nearest;
    }

    /**
     * The nearest hero a robot that is already alert can keep track of: any hero within
     * CHASE_SIGHT_RANGE with no wall in between, whichever way the robot is looking.
     */
    private Hero trackedHero(ArrayList<Hero> heroes) {
        Hero nearest = null;
        for (Hero hero : heroes) {
            if (distanceTo(hero) > CHASE_SIGHT_RANGE || !hasClearLine(hero)) continue;
            if (nearest == null || distanceTo(hero) < distanceTo(nearest)) nearest = hero;
        }
        return nearest;
    }

    private boolean canSee(Hero hero) {
        float distance = distanceTo(hero);
        if (distance > VISION_RANGE) return false;
        if (distance > NEAR_RANGE) {
            float toHero = MathUtils.atan2(hero.getY() - enemy.getY(), hero.getX() - enemy.getX()) * MathUtils.radiansToDegrees;
            if (Math.abs(angleBetween(toHero, enemy.getLookAngle())) > VISION_ANGLE / 2f) return false;
        }
        return hasClearLine(hero);
    }

    private boolean hasClearLine(Hero hero) {
        return tileMap.hasClearLine(enemy.getX(), enemy.getY(), hero.getX(), hero.getY());
    }

    /** Whether this robot is close enough to (x, y), with no wall in between, to notice a fight there. */
    public boolean isNear(float x, float y) {
        return Math.hypot(x - enemy.getX(), y - enemy.getY()) <= ALERT_RANGE
                && tileMap.hasClearLine(enemy.getX(), enemy.getY(), x, y);
    }

    /** The difference between two directions in degrees, from -180 to 180. */
    private static float angleBetween(float a, float b) {
        return ((a - b) % 360f + 540f) % 360f - 180f;
    }

    private float distanceTo(Hero hero) {
        return (float) Math.hypot(hero.getX() - enemy.getX(), hero.getY() - enemy.getY());
    }

    private boolean isOpen(GridPoint2 tile) {
        return !tileMap.isSolid(tile.x, tile.y);
    }

    private boolean isHome() {
        return patrolArea.contains(currentTile());
    }

    /** The tile of the patrol area closest to the robot, counting tiles up/down/left/right. */
    private GridPoint2 nearestPatrolTile() {
        GridPoint2 from = currentTile();
        GridPoint2 nearest = homeTile;
        for (GridPoint2 tile : patrolArea) {
            if (Math.abs(tile.x - from.x) + Math.abs(tile.y - from.y)
                    < Math.abs(nearest.x - from.x) + Math.abs(nearest.y - from.y)) {
                nearest = tile;
            }
        }
        return nearest;
    }

    private GridPoint2 currentTile() {
        return tileOf(enemy.getX(), enemy.getY());
    }

    private static GridPoint2 tileOf(float x, float y) {
        return new GridPoint2((int) Math.floor(x / TileMap.TILE_SIZE), (int) Math.floor(y / TileMap.TILE_SIZE));
    }

    private static float tileCenterX(int col) {
        return col * TileMap.TILE_SIZE + TileMap.TILE_SIZE / 2f;
    }

    /** Where a robot's feet are when it stands in the middle of a row of tiles. */
    private static float tileFeetY(int row) {
        return row * TileMap.TILE_SIZE + TileMap.TILE_SIZE / 2f;
    }
}
