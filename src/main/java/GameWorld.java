import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.IntMap;
import com.badlogic.gdx.utils.IntSet;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Iterator;
import java.util.function.Consumer;

/**
 * The loose things on the map that are not part of the tile map or a hero: weapons lying on
 * the floor, arrows and bolts in flight, effects playing (slashes, impacts), and the robots.
 *
 * It also settles who hits whom. Heroes' melee blows (getMeleeHits) and shots damage robots;
 * robots' shots damage heroes. During co-op the host runs the robots and resolves hits.
 */
public class GameWorld {
    /**
     * A weapon lying on the floor. (x, y) is its middle, in map pixels, and it points
     * `rotation` degrees (0 = right, counterclockwise): the way it was aimed when dropped.
     */
    public static class DroppedWeapon {
        public final int id; // the host's number for it, so a joined player can say which one they mean
        public final Weapon weapon;
        public final float x;
        public final float y;
        public final float rotation;

        DroppedWeapon(int id, Weapon weapon, float x, float y, float rotation) {
            this.id = id;
            this.weapon = weapon;
            this.x = x;
            this.y = y;
            this.rotation = rotation;
        }
    }

    /** One effect playing at a spot, turned to face `rotation` degrees (0 = right, counterclockwise). */
    private static class Effect {
        final EffectType type;
        final float x;
        final float y;
        final float rotation;
        final boolean behindHeroes; // on the far side of whoever made it, so drawn before the heroes in its row
        final boolean mirrored; // flipped top to bottom about its pivot, before it is turned
        float time;

        Effect(EffectType type, float x, float y, float rotation, boolean behindHeroes, boolean mirrored) {
            this.type = type;
            this.x = x;
            this.y = y;
            this.rotation = rotation;
            this.behindHeroes = behindHeroes;
            this.mirrored = mirrored;
        }
    }

    /** An arrow or bolt in flight. (x, y) is the spot on the floor underneath it. */
    private static class Projectile {
        final EffectType sprite;
        final EffectType trail; // drawn streaming out behind the sprite; null = none
        final EffectType impact;
        final float damage;
        final float velocityX;
        final float velocityY;
        final float rotation;
        float x;
        float y;
        float distanceLeft;
        float time;
        final float startHeight;
        final float levelDistance;
        final float climbRotation;
        boolean hostile; // fired by a robot: it hits heroes, not robots

        /** How far it has flown, in map pixels. */
        float flown() {
            return PROJECTILE_RANGE - distanceLeft;
        }

        /**
         * How far above the floor it is drawn. It leaves from startHeight and comes down to
         * FLIGHT_HEIGHT evenly over levelDistance, so on screen it flies in one straight line from
         * where it left to where it was aimed.
         */
        float height() {
            if (flown() >= levelDistance) return FLIGHT_HEIGHT;
            return startHeight + (FLIGHT_HEIGHT - startHeight) * flown() / levelDistance;
        }

        /** The way it points on screen: along that straight line, then along the floor. */
        float drawnRotation() {
            return flown() >= levelDistance ? rotation : climbRotation;
        }

        Projectile(EffectType sprite, EffectType trail, EffectType impact, float damage, float x, float y, float rotation, float speed,
                   float startHeight, float levelDistance) {
            this.startHeight = startHeight;
            this.levelDistance = Math.max(MIN_LEVEL_DISTANCE, levelDistance);
            climbRotation = MathUtils.atan2(MathUtils.sinDeg(rotation) * this.levelDistance + FLIGHT_HEIGHT - startHeight,
                    MathUtils.cosDeg(rotation) * this.levelDistance) * MathUtils.radiansToDegrees;
            this.sprite = sprite;
            this.trail = trail;
            this.impact = impact;
            this.damage = damage;
            this.x = x;
            this.y = y;
            this.rotation = rotation;
            velocityX = MathUtils.cosDeg(rotation) * speed;
            velocityY = MathUtils.sinDeg(rotation) * speed;
            distanceLeft = PROJECTILE_RANGE;
        }
    }

    /** Where a melee blow landed: a circle, and the damage anything inside it takes. */
    public static class MeleeHit {
        public final float x;
        public final float y;
        public final float radius;
        public final float damage;
        public final SoundCue impact;

        MeleeHit(float x, float y, float radius, float damage, SoundCue impact) {
            this.x = x;
            this.y = y;
            this.radius = radius;
            this.damage = damage;
            this.impact = impact;
        }
    }

    public static final float FLIGHT_HEIGHT = 18f; // How far above the floor arrows and bolts are drawn.
    private static final float PROJECTILE_RANGE = 14 * TileMap.TILE_SIZE;
    private static final float PROJECTILE_STEP = 4f; // Flight is checked against walls every this many pixels.
    private static final float MIN_LEVEL_DISTANCE = 32f; // A shot never comes down to flight height more sharply than over this far.
    private static final float SHOT_HEAD_ROOM = 5f; // This much of a shot behind its middle always shows: the back of its head.
    // Of every six map spawns, use three solo, one more in a duo and the last two in a trio.
    private static final int[] SPAWN_TIER = {3, 1, 2, 1, 3, 1};
    private static final float JOIN_SAFE_RADIUS = 4f * TileMap.TILE_SIZE;
    private static final Color PATH_COLOR = new Color(0xff5a4a48); // the paths cheat: a tint on each tile of a route
    private static final int PATH_INSET = 2; // left clear at each edge of a tinted tile, so the tiles can be counted
    private static final float ENEMY_SPACING = 14f; // Robots closer together than this ease apart,
    private static final float SPACING_SPEED = 30f; // this fast, in map pixels per second.
    // Which kind of robot a spawn gets: a roll from ROLL_SIDES, fixed by where the spawn is.
    // Chances for lancers, gunners, and casters.
    private static final int ROLL_SIDES = 20;
    private static final float EARLY_LANCERS = 13f; // at the bottom of the map: 65% lancers, 25% gunners, 10% casters
    private static final float EARLY_GUNNERS = 5f;
    private static final float LATE_LANCERS = 6f; // at the top: 30% lancers, 35% gunners, 35% casters
    private static final float LATE_GUNNERS = 7f;
    private static final float TRAIL_SETBACK = 5f; // A trail's bright head sits this far behind the projectile's tip.
    // The round window a wall in front of something is drawn see-through with: how far out it is clearest.
    // a hero or robot: an oval the shape of a standing body, with its middle at the middle of the body
    private static final float BODY_WINDOW_WIDTH = 32f; // how far it reaches to either side,
    private static final float BODY_WINDOW_TALL = 50f; // and above and below.
    private static final float BODY_WINDOW_HEIGHT = 20f; // Its middle is this high above their feet.
    private static final float SHOT_WINDOW = 4f; // a shot in flight: a small window,
    private static final float SHOT_WINDOW_LENGTH = 56f; // The window runs back along the shot this far at most,
    private static final float SHOT_WINDOW_STEP = 12f; // as a row of round windows this far apart.
    private static final float SHOT_WINDOW_SOLID = 0.55f; // and the wall stays this solid in it, so the shot shows dimly, under the stone
    private static final float DROP_WINDOW = 15f; // a weapon lying on the floor
    private static final float EFFECT_WINDOW_SHARE = 0.3f; // an effect playing: this much of its frame's longer side,
    private static final float EFFECT_WINDOW_MIN = 8f; // but no less than this
    private static final float EFFECT_WINDOW_MAX = 30f; // or more than this
    private static final float EFFECT_MAKER_RANGE = 48f; // An effect this close to a hero counts as that hero's.

    private static final float PICKUP_RADIUS = 16f; // walk this close to a powerup to take it
    private static final int PICKUP_HEIGHT = 14; // how high above the floor an icon floats
    private static final float PICKUP_BOB = 2f;
    private static final float PICKUP_BOB_RATE = 4f;
    private static final int ICON_ROW = 2;
    // where loot lands round a chest or a dead boss, from its middle: the first free spot is used
    private static final float[][] LOOT_SPOTS = {{0, -26}, {-22, -22}, {22, -22}, {0, 26}, {-30, 0}, {30, 0}};
    private static final float LOOT_CLEARANCE = 8f;
    private static final float LOOT_SPACING = 14f;
    private static final Color ICON_OUTLINE = new Color(0x12131fff);
    private static final Color ICON_SHADOW = new Color(0f, 0f, 0f, 0.35f);
    private static final Color ICON_SHINE = new Color(1f, 1f, 1f, 0.55f);

    private final ArrayList<EnemyWorldState.FloorPowerup> pickups = new ArrayList<>();
    private int nextPickupId;
    private Consumer<LootMessage> lootSender = message -> {};
    private float clock;

    private final TileMap tileMap;
    private final EnumMap<EffectType, Texture> effectTextures = new EnumMap<>(EffectType.class);
    private final EnumMap<EffectType, TextureRegion[]> effectFrames = new EnumMap<>(EffectType.class);
    private final EnumMap<Weapon, Texture> groundTextures = new EnumMap<>(Weapon.class);
    private final ArrayList<DroppedWeapon> droppedWeapons = new ArrayList<>();
    private int nextWeaponId;
    private Consumer<WeaponMessage> weaponRequests = message -> {}; // how a joined player's game asks the host about floor weapons
    private final ArrayList<Projectile> projectiles = new ArrayList<>();
    private final ArrayList<Effect> effects = new ArrayList<>();
    private final ArrayList<MeleeHit> meleeHits = new ArrayList<>();
    private final EnumMap<EnemyType, Enemy.Art> enemyArt = new EnumMap<>(EnemyType.class);
    private final ArrayList<EnemyAI> enemies = new ArrayList<>();
    private final IntMap<Enemy> replicaRobots = new IntMap<>();
    private final IntSet liveRobotIds = new IntSet();
    private EnemyWorldState replicaState; // null while this world runs its own robots
    private final ArrayList<Hero> heroes = new ArrayList<>();
    private final ArrayList<Hero> seenHeroes = new ArrayList<>(); // the heroes robots can see: all but the invisible (the invis cheat)
    private final Texture pixelTexture; // one white pixel, stretched and tinted to draw the bars
    private final DetectionZone detectionZone;
    private final BossRoster bosses;
    private PartyDifficulty difficulty;

    /** A world for a hero playing alone. */
    public GameWorld(TileMap tileMap) {
        this(tileMap, 1);
    }

    /** A party can start together or grow as heroes join. */
    public GameWorld(TileMap tileMap, int partySize) {
        this.tileMap = tileMap;
        difficulty = PartyDifficulty.forSize(partySize);
        detectionZone = new DetectionZone(tileMap);
        Pixmap whitePixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        whitePixel.setColor(1f, 1f, 1f, 1f);
        whitePixel.fill();
        pixelTexture = new Texture(whitePixel);
        whitePixel.dispose();
        for (EnemyType type : EnemyType.values()) enemyArt.put(type, new Enemy.Art(type));
        spawnEnemies(0);
        bosses = new BossRoster(tileMap, this);
        for (EffectType type : EffectType.values()) {
            Texture texture = new Texture(Gdx.files.internal(type.file));
            TextureRegion[] frames = new TextureRegion[type.frames];
            for (int i = 0; i < type.frames; i++) {
                frames[i] = new TextureRegion(texture, (i % type.columns) * type.frameWidth,
                        (i / type.columns) * type.frameHeight, type.frameWidth, type.frameHeight);
            }
            effectTextures.put(type, texture);
            effectFrames.put(type, frames);
        }
        for (Weapon weapon : Weapon.values()) {
            groundTextures.put(weapon, new Texture(Gdx.files.internal(weapon.groundFile)));
        }

    }

    /**
     * Puts a robot on the map's enemy spawns: all of them for a party of 3, fewer for a smaller one.
     * The entity kind is fixed by where the spawn is, so a level is the same every run.
     * Mostly lancers near the start, with more gunners and casters further into the map.
     */
    private void spawnEnemies(int previousSize) {
        int index = 0;
        for (GridPoint2 spawn : tileMap.getEnemySpawns()) {
            int tier = SPAWN_TIER[index++ % SPAWN_TIER.length];
            if (tier <= previousSize || tier > difficulty.players) continue;
            if (previousSize > 0) {
                // Never drop reinforcements on a hero or reuse a live summon's ID.
                float x = (spawn.x + 0.5f) * TileMap.TILE_SIZE;
                float y = (spawn.y + 0.5f) * TileMap.TILE_SIZE;
                Hero nearest = nearestHero(x, y);
                if (nearest != null && Math.hypot(nearest.getX() - x, nearest.getY() - y) < JOIN_SAFE_RADIUS) continue;
                if (hasEnemy(spawn.y * tileMap.getCols() + spawn.x)) continue;
            }
            float progress = spawn.y / (float) tileMap.getRows(); // 0 at the bottom of the map, where the party starts
            int roll = Math.floorMod(spawn.x * 31 + spawn.y * 17, ROLL_SIDES);
            int lancers = Math.round(MathUtils.lerp(EARLY_LANCERS, LATE_LANCERS, progress));
            int gunners = Math.round(MathUtils.lerp(EARLY_GUNNERS, LATE_GUNNERS, progress));
            EnemyType type = roll < lancers ? EnemyType.LANCER : roll < lancers + gunners ? EnemyType.GUNNER : EnemyType.CASTER;
            Enemy enemy = new Enemy(type, enemyArt.get(type), tileMap, spawn, difficulty);
            enemies.add(new EnemyAI(enemy, tileMap, this));
        }
    }

    public int spawnEnemy(EnemyType type, GridPoint2 tile) {
        if (tileMap.isSolid(tile.x, tile.y)) return -1;
        Enemy enemy = new Enemy(type, enemyArt.get(type), tileMap, tile, difficulty);
        if (hasEnemy(enemy.getId())) return -1;
        EnemyAI ai = new EnemyAI(enemy, tileMap, this);
        enemies.add(ai);
        Hero nearest = nearestSeenHero(enemy.getX(), enemy.getY());
        if (nearest != null) ai.alertAt(nearest.getX(), nearest.getY());
        return enemy.getId();
    }

    /** Whether the robot with this id is still standing on the computer that runs the robots. */
    public boolean hasEnemy(int id) {
        for (EnemyAI ai : enemies) {
            if (ai.getEnemy().getId() == id) return true;
        }
        return false;
    }

    /** Tells the world about a hero. robots can then look for, chase and hurt the heroes. */
    public void addHero(Hero hero) {
        heroes.add(hero);
    }

    public void removeHero(Hero hero) {
        heroes.remove(hero);
    }

    public PartyDifficulty getDifficulty() {
        return replicaState == null ? difficulty : PartyDifficulty.forSize(replicaState.partySize);
    }

    /** Count the full roster once per frame. Leaving or rejoining a slot never lowers or stacks the tier. */
    private void scaleToParty() {
        if (heroes.size() <= difficulty.players) return;
        PartyDifficulty previous = difficulty;
        difficulty = PartyDifficulty.forSize(heroes.size());
        for (EnemyAI ai : enemies) ai.getEnemy().scaleTo(difficulty);
        bosses.scaleHealth(previous, difficulty);
        spawnEnemies(previous.players);
    }

    /** The level's bosses and the keys they drop. */
    public BossRoster getBosses() {
        return bosses;
    }

    /** How many robots are still standing. */
    public int getEnemyCount() {
        return replicaState == null ? enemies.size() : replicaState.robots.length;
    }

    private Enemy visibleEnemy(int index) {
        if (replicaState == null) return enemies.get(index).getEnemy();
        return replicaRobots.get(replicaState.robots[index].id);
    }

    /** Hide the solo encounter on joining. Resume it if the host disconnects. */
    public void setEnemyReplica(boolean enabled) {
        if (enabled == (replicaState != null)) return;
        replicaState = enabled ? new EnemyWorldState() : null;
        replicaRobots.clear();
        bosses.setReplica(enabled);
        detectionZone.clear();
        meleeHits.clear();
        // Shots from the previous encounter must not hit anyone in the new one.
        projectiles.clear();
        // The host's list arrives with its first update. When the host is gone, what it last sent stays.
        if (enabled) {
            droppedWeapons.clear();
            pickups.clear();
            tileMap.beginChestSync();
        }
    }

    public EnemyWorldState captureEnemyState() {
        if (replicaState != null) return replicaState;
        EnemyWorldState state = new EnemyWorldState();
        state.partySize = difficulty.players;
        state.robots = new EnemyWorldState.Robot[enemies.size()];
        for (int i = 0; i < enemies.size(); i++) {
            EnemyAI ai = enemies.get(i);
            state.robots[i] = ai.getEnemy().snapshot(ai.isZoneShown(), ai.isNoticing());
        }
        ArrayList<EnemyWorldState.Shot> shots = new ArrayList<>();
        for (Projectile projectile : projectiles) {
            if (!projectile.hostile) continue;
            EnemyWorldState.Shot shot = new EnemyWorldState.Shot();
            shot.sprite = projectile.sprite;
            shot.x = projectile.x;
            shot.y = projectile.y;
            shot.height = projectile.height();
            shot.rotation = projectile.drawnRotation();
            shot.flown = projectile.flown();
            shot.time = projectile.time;
            shot.behindHeroes = projectile.velocityY > 0f;
            shots.add(shot);
        }
        state.shots = shots.toArray(new EnemyWorldState.Shot[0]);
        bosses.capture(state);
        state.weapons = new EnemyWorldState.FloorWeapon[droppedWeapons.size()];
        for (int i = 0; i < state.weapons.length; i++) {
            DroppedWeapon dropped = droppedWeapons.get(i);
            EnemyWorldState.FloorWeapon weapon = new EnemyWorldState.FloorWeapon();
            weapon.id = dropped.id;
            weapon.weapon = dropped.weapon;
            weapon.x = dropped.x;
            weapon.y = dropped.y;
            weapon.rotation = dropped.rotation;
            state.weapons[i] = weapon;
        }

        state.powerups = pickups.toArray(new EnemyWorldState.FloorPowerup[0]);
        state.chests = tileMap.getOpenedChests();
        return state;
    }

    public void applyEnemyState(EnemyWorldState state) {
        if (replicaState == null) return;
        int cols = tileMap.getCols();
        for (EnemyWorldState.Robot robot : state.robots) {
            if (robot.id >= cols * tileMap.getRows()) return;
        }
        for (int chest : state.chests) {
            if (chest >= cols * tileMap.getRows()) return;
        }
        detectionZone.clear();
        liveRobotIds.clear();
        for (EnemyWorldState.Robot robot : state.robots) {
            liveRobotIds.add(robot.id);
            Enemy enemy = replicaRobots.get(robot.id);
            if (enemy == null || enemy.type != robot.type) {
                GridPoint2 spawn = new GridPoint2(robot.id % cols, robot.id / cols);
                enemy = new Enemy(robot.type, enemyArt.get(robot.type), tileMap, spawn, PartyDifficulty.forSize(state.partySize));
                replicaRobots.put(robot.id, enemy);
            } else if (state.partySize != replicaState.partySize) {
                enemy.scaleTo(PartyDifficulty.forSize(state.partySize));
            }
            enemy.applySnapshot(robot);
            if (robot.zoneShown) detectionZone.add(robot.x, robot.y, robot.lookAngle, robot.noticing);
        }
        // Only IDs in this update are drawn or hit. A missing robot has died on the host.
        for (EnemyWorldState.Robot previous : replicaState.robots) {
            if (!liveRobotIds.contains(previous.id)) {
                replicaRobots.remove(previous.id);
                SoundCue.ROBOT_DEFEAT.playAt(previous.x, previous.y);
            }
        }
        replicaState = state;
        bosses.apply(state);
        droppedWeapons.clear();
        for (EnemyWorldState.FloorWeapon weapon : state.weapons) {
            droppedWeapons.add(new DroppedWeapon(weapon.id, weapon.weapon, weapon.x, weapon.y, weapon.rotation));
            nextWeaponId = Math.max(nextWeaponId, weapon.id + 1);
        }

        pickups.clear();
        for (EnemyWorldState.FloorPowerup pickup : state.powerups) {
            pickups.add(pickup);
            nextPickupId = Math.max(nextPickupId, pickup.id + 1);
        }
        tileMap.setOpenedChests(state.chests);
    }

    /** Fires a robot's shot from the floor spot (x, y) toward `rotation` degrees. It hits heroes, not robots. */
    public void fireEnemyProjectile(EffectType sprite, EffectType impact, float damage, float x, float y, float rotation, float speed,
                                    float startHeight, float levelDistance) {
        Projectile projectile = new Projectile(sprite, null, impact, damage, x, y, rotation, speed, startHeight, levelDistance);
        projectile.hostile = true;
        projectiles.add(projectile);
    }

    /** A robot has started chasing toward (x, y): every calm robot near enough to notice goes too. */
    public void alertEnemiesNear(EnemyAI source, float x, float y) {
        for (EnemyAI other : enemies) {
            if (other != source && other.isNear(source.getEnemy().getX(), source.getEnemy().getY())) other.alertAt(x, y);
        }
    }

    /** The hero nearest to (x, y), or null if the world knows of none. */
    public Hero nearestHero(float x, float y) {
        Hero nearest = null;
        for (Hero hero : heroes) {
            if (nearest == null || Math.hypot(hero.getX() - x, hero.getY() - y) < Math.hypot(nearest.getX() - x, nearest.getY() - y)) {
                nearest = hero;
            }
        }
        return nearest;
    }

    /** The nearest hero that robots and bosses can see, or null if there is none. */
    public Hero nearestSeenHero(float x, float y) {
        Hero nearest = null;
        for (Hero hero : heroes) {
            if (hero.isHidden()) continue;
            if (nearest == null || Math.hypot(hero.getX() - x, hero.getY() - y) < Math.hypot(nearest.getX() - x, nearest.getY() - y)) {
                nearest = hero;
            }
        }
        return nearest;
    }

    /**
     * The clear cheat: destroys every robot.
     */
    public int destroyAllEnemies() {
        if (replicaState != null) return 0;
        int destroyed = enemies.size();
        for (EnemyAI ai : enemies) {
            SoundCue.ROBOT_DEFEAT.playAt(ai.getEnemy().getX(), ai.getEnemy().getY());
            playEffect(EffectType.BLAST, ai.getEnemy().getX(), ai.getEnemy().getY() + Enemy.CHEST_HEIGHT, 0f);
        }
        enemies.clear();
        return destroyed;
    }

    public void drawPaths(SpriteBatch batch, HudArt art, float x, float y, float reachX, float reachY) {
        if (replicaState != null) return;
        ArrayList<RouteWalker> bySearchTime = new ArrayList<>(enemies);
        for (int stage = 0; stage < tileMap.getBossSpawns().size(); stage++) {
            if (bosses.getBoss(stage) != null) bySearchTime.add(bosses.getBoss(stage));
        }
        bySearchTime.removeIf(walker -> walker.getPath().isEmpty());
        bySearchTime.sort((a, b) -> Long.compare(a.getSearchTime(), b.getSearchTime()));
        HashMap<GridPoint2, Integer> costs = new HashMap<>();
        for (RouteWalker walker : bySearchTime) {
            costs.putAll(walker.getSearchCosts());
            for (GridPoint2 tile : walker.getPath()) {
                art.box(batch, tile.x * TileMap.TILE_SIZE + PATH_INSET, tile.y * TileMap.TILE_SIZE + PATH_INSET,
                        TileMap.TILE_SIZE - 2 * PATH_INSET, TileMap.TILE_SIZE - 2 * PATH_INSET, PATH_COLOR);
            }
        }
        for (GridPoint2 tile : costs.keySet()) {
            float middleX = (tile.x + 0.5f) * TileMap.TILE_SIZE;
            float middleY = (tile.y + 0.5f) * TileMap.TILE_SIZE;
            if (Math.abs(middleX - x) > reachX || Math.abs(middleY - y) > reachY) continue;
            String cost = Integer.toString(costs.get(tile));
            art.text(batch, cost, Math.round(middleX - art.width(cost) / 2f), middleY + HudArt.CAP_HEIGHT / 2f, HudArt.TEXT);
        }
    }

    /**
     * Damages a robot with a blow or shot that came from (fromX, fromY), which knocks it back.
     * If it survives it goes after whoever is nearest; if not it is taken off the map with a
     * burst. Returns true if it was destroyed.
     */
    private boolean damageEnemy(EnemyAI ai, float damage, float fromX, float fromY) {
        Enemy enemy = ai.getEnemy();
        if (enemy.takeDamage(damage, fromX, fromY)) {
            SoundCue.ROBOT_DEFEAT.playAt(enemy.getX(), enemy.getY());
            playEffect(EffectType.BLAST, enemy.getX(), enemy.getY() + Enemy.CHEST_HEIGHT, 0f);
            return true;
        }
        // Only surviving hits roll for a powerup.
        LootTable.Drop drop = LootTable.robot(enemy.type);
        if (drop != null) dropPowerup(drop.powerup, enemy.getX(), enemy.getY());
        ai.stagger();
        Hero nearest = nearestSeenHero(enemy.getX(), enemy.getY());
        if (nearest != null) ai.alertAt(nearest.getX(), nearest.getY());
        return false;
    }

    public int shotRow(float x, float y) {
        return TileMap.rowAt(y) + (tileMap.isWallAt(x, y) ? 1 : 0);
    }

     private int effectRow(Effect effect) {
        float floorY = effect.y - FLIGHT_HEIGHT;
        int row = TileMap.rowAt(floorY);
        if (!tileMap.isWallAt(effect.x, floorY) || tileMap.isWallAt(effect.x, floorY + TileMap.TILE_SIZE)) return row;
        if (tileMap.isDrawnOnWallTop(effect.x, floorY, effect.y)) return row + 1;
        Hero maker = nearestHero(effect.x, effect.y);
        boolean madeFromBehind = maker != null && TileMap.rowAt(maker.getY()) > row
                && Math.hypot(maker.getX() - effect.x, maker.getY() - floorY) <= EFFECT_MAKER_RANGE;
        return madeFromBehind ? row + 1 : row;
    }

    /** Has the wall in front of a shot drawn see-through round it. */
    public void revealShot(EffectType sprite, float x, float y, float height, float rotation, float flown) {
        // (x, y) is the shot's tip, and the rest of it trails behind: an arrow's shaft, a bolt's long glowing
        // tail. One round window on the tip would leave the tail under solid stone, so a row of them is laid
        // back along the shot, as far as it is drawn, to make one long window the shape of the shot.
        float floorY = y;
        if (tileMap.isWallAt(x, y)) floorY = (TileMap.rowAt(y) + 1) * TileMap.TILE_SIZE; // it counts as over the tile behind that wall
        float length = Math.min(Math.min(sprite.pivotX, flown + SHOT_HEAD_ROOM), SHOT_WINDOW_LENGTH);
        float alongX = MathUtils.cosDeg(rotation);
        float alongY = MathUtils.sinDeg(rotation);
        for (float back = 0f; back <= length; back += SHOT_WINDOW_STEP) {
            tileMap.revealBehind(x - alongX * back, floorY, y + height - alongY * back - floorY, SHOT_WINDOW, SHOT_WINDOW_SOLID);
        }
    }

    /**
     * Leaves a weapon on the floor at (x, y), pointing rotation degrees (0 = right, counterclockwise).
     * For a joined player it is the host that does this, so it shows up with the host's next update.
     */
    public void dropWeapon(Weapon weapon, float x, float y, float rotation) {
        if (replicaState != null) {
            weaponRequests.accept(WeaponMessage.drop(weapon, x, y, rotation));
            return;
        }
        droppedWeapons.add(new DroppedWeapon(nextWeaponId++, weapon, x, y, rotation));
    }

    public void setWeaponRequests(Consumer<WeaponMessage> requests) {
        weaponRequests = requests;
    }

    /**
     * On the host: carries out what a joined player asked about a floor weapon. Returns the weapon
     * that is now theirs, or null if there is nothing to give (it was a drop, or the weapon is gone).
     */
    public Weapon answerWeaponRequest(WeaponMessage request) {
        if (request.kind == WeaponMessage.Kind.DROP) {
            boolean onMap = request.x >= 0f && request.x < tileMap.getWidth() && request.y >= 0f && request.y < tileMap.getHeight();
            if (onMap) dropWeapon(request.weapon, request.x, request.y, request.rotation);
            return null;
        }
        for (DroppedWeapon dropped : droppedWeapons) {
            if (dropped.id != request.id) continue;
            droppedWeapons.remove(dropped);
            return dropped.weapon;
        }
        return null;
    }

    /** Whether a dropped weapon already lies within range of (x, y). */
    public boolean hasWeaponNear(float x, float y, float range) {
        for (DroppedWeapon dropped : droppedWeapons) {
            if (Math.hypot(dropped.x - x, dropped.y - y) < range) return true;
        }
        return false;
    }

    /**
     * Takes the nearest dropped weapon within range of (x, y) off the floor and returns it,
     * or returns null if there is none. For a joined player it returns null too and asks the host,
     * whose answer comes a moment later (GameScreen).
     */
    public Weapon takeNearestWeapon(float x, float y, float range) {
        DroppedWeapon nearest = null;
        float nearestDistance = range;
        for (DroppedWeapon dropped : droppedWeapons) {
            float distance = (float) Math.hypot(dropped.x - x, dropped.y - y);
            if (distance <= nearestDistance) {
                nearest = dropped;
                nearestDistance = distance;
            }
        }
        if (nearest == null) return null;
        if (replicaState != null) {
            weaponRequests.accept(WeaponMessage.take(nearest.id));
            return null;
        }
        droppedWeapons.remove(nearest);
        return nearest.weapon;
    }

    public void playEffect(EffectType type, float x, float y, float rotation) {
        playEffect(type, x, y, rotation, false);
    }

    /** For an effect on the far side of the hero who made it, heroes in its row are drawn over it. */
    public void playEffect(EffectType type, float x, float y, float rotation, boolean behindHeroes) {
        playEffect(type, x, y, rotation, behindHeroes, false);
    }

    /**
     * With the effect flipped top to bottom before it is turned to rotation.
     * a slash drawn sweeping downward stays sweeping downward when it is turned round to point left.
     */
    public void playEffect(EffectType type, float x, float y, float rotation, boolean behindHeroes, boolean mirrored) {
        effects.add(new Effect(type, x, y, rotation, behindHeroes, mirrored));
    }

    public void fireProjectile(EffectType sprite, EffectType trail, EffectType impact, float damage, float x, float y, float rotation, float speed,
                               float startHeight, float levelDistance) {
        projectiles.add(new Projectile(sprite, trail, impact, damage, x, y, rotation, speed, startHeight, levelDistance));
    }

    /** Records where a melee blow landed this frame. */
    public void addMeleeHit(float x, float y, float radius, float damage, SoundCue impact) {
        meleeHits.add(new MeleeHit(x, y, radius, damage, impact));
    }

    /** The melee blows that landed since the last update. */
    public ArrayList<MeleeHit> getMeleeHits() {
        return meleeHits;
    }

    /** Call once a frame, before the heroes update. */
    public void update(float deltaSeconds) {
        clock += deltaSeconds;
        if (replicaState == null) {
            scaleToParty();
            bosses.update(deltaSeconds, heroes, meleeHits);
        }
        resolveMelee();
        if (replicaState == null) {
            updateEnemies(deltaSeconds);
            collectPickups();
        }
        for (int i = 0; i < getEnemyCount(); i++) visibleEnemy(i).animate(deltaSeconds);
        bosses.updateEffects(deltaSeconds);
        updateEffectsAndProjectiles(deltaSeconds);
        revealWalls();
    }

    /**
     * Tells the map where everything is that a wall's top could be covering (heroes, robots,
     * bosses, shots in flight, weapons on the floor, attack effects), so the wall in front of each is drawn
     * see-through and none of them is lost behind it.
     */
    private void revealWalls() {
        for (Hero hero : heroes) tileMap.revealBody(hero.getX(), hero.getY(), BODY_WINDOW_HEIGHT, BODY_WINDOW_WIDTH, BODY_WINDOW_TALL);
        for (int i = 0; i < getEnemyCount(); i++) {
            Enemy enemy = visibleEnemy(i);
            if (enemy != null) tileMap.revealBody(enemy.getX(), enemy.getY(), BODY_WINDOW_HEIGHT, BODY_WINDOW_WIDTH, BODY_WINDOW_TALL);
        }
        bosses.revealWalls();
        for (Projectile projectile : projectiles) {
            revealShot(projectile.sprite, projectile.x, projectile.y, projectile.height(), projectile.drawnRotation(), projectile.flown());
        }
        if (replicaState != null) {
            for (EnemyWorldState.Shot shot : replicaState.shots) revealShot(shot.sprite, shot.x, shot.y, shot.height, shot.rotation, shot.flown);
        }
        for (DroppedWeapon dropped : droppedWeapons) tileMap.revealBehind(dropped.x, dropped.y, 0f, DROP_WINDOW);
        for (EnemyWorldState.FloorPowerup pickup : pickups) tileMap.revealBehind(pickup.x, pickup.y, 0f, DROP_WINDOW);
        // a slash, a burst or an impact: a window as big as the effect is drawn, within reason
        for (Effect effect : effects) {
            float size = Math.max(effect.type.frameWidth, effect.type.frameHeight) * effect.type.scale;
            // the floor it counts as over: the bottom of the row it is drawn with, if that is not its own
            float floorY = effect.y - FLIGHT_HEIGHT;
            int row = effectRow(effect);
            if (row != TileMap.rowAt(floorY)) floorY = row * TileMap.TILE_SIZE;
            tileMap.revealBehind(effect.x, floorY, effect.y - floorY,
                    MathUtils.clamp(size * EFFECT_WINDOW_SHARE, EFFECT_WINDOW_MIN, EFFECT_WINDOW_MAX));
        }
    }

    // Guests check visible contact for sound only. The host still settles all damage.
    private void resolveMelee() {
        for (MeleeHit hit : meleeHits) {
            Hero striker = nearestHero(hit.x, hit.y);
            float fromX = striker == null ? hit.x : striker.getX();
            float fromY = striker == null ? hit.y : striker.getY();
            if (replicaState != null && bosses.touchesBoss(hit, striker)) hit.impact.playAt(hit.x, hit.y);
            for (int i = 0; i < getEnemyCount(); i++) {
                Enemy enemy = visibleEnemy(i);
                if (Math.hypot(enemy.getX() - hit.x, enemy.getY() - hit.y) > Enemy.HIT_RADIUS + hit.radius) continue;
                // A blade does not reach through a wall: nothing on the far side of one is hit.
                if (!tileMap.hasClearLine(fromX, fromY, enemy.getX(), enemy.getY())) continue;
                hit.impact.playAt(hit.x, hit.y);
                if (replicaState == null && damageEnemy(enemies.get(i), hit.damage, fromX, fromY)) {
                    enemies.remove(i);
                    i--;
                }
            }
        }
        meleeHits.clear();
    }

    private void updateEnemies(float deltaSeconds) {
        detectionZone.clear();
        seenHeroes.clear();
        for (Hero hero : heroes) {
            if (!hero.isHidden()) seenHeroes.add(hero);
        }
        for (EnemyAI ai : enemies) {
            Enemy enemy = ai.getEnemy();
            enemy.update(deltaSeconds);
            ai.update(deltaSeconds, seenHeroes);
            if (ai.isZoneShown()) detectionZone.add(enemy.getX(), enemy.getY(), enemy.getLookAngle(), ai.isNoticing());
        }
        // Robots that end up standing on each other ease apart.
        for (int i = 0; i < enemies.size(); i++) {
            for (int j = i + 1; j < enemies.size(); j++) {
                Enemy a = enemies.get(i).getEnemy();
                Enemy b = enemies.get(j).getEnemy();
                float apartX = a.getX() - b.getX();
                float apartY = a.getY() - b.getY();
                float distance = (float) Math.hypot(apartX, apartY);
                if (distance >= ENEMY_SPACING) continue;
                if (distance == 0f) {
                    apartX = 1f;
                    distance = 1f;
                }
                float push = SPACING_SPEED * deltaSeconds / distance;
                a.nudge(apartX * push, apartY * push);
                b.nudge(-apartX * push, -apartY * push);
            }
        }
    }

    private void updateEffectsAndProjectiles(float deltaSeconds) {
        for (Iterator<Effect> it = effects.iterator(); it.hasNext(); ) {
            Effect effect = it.next();
            effect.time += deltaSeconds;
            if (!effect.type.loop && effect.time >= effect.type.duration()) it.remove();
        }

        for (Iterator<Projectile> it = projectiles.iterator(); it.hasNext(); ) {
            Projectile projectile = it.next();
            projectile.time += deltaSeconds;
            float speed = (float) Math.hypot(projectile.velocityX, projectile.velocityY);
            float distance = speed * deltaSeconds;
            boolean stopped = false;
            // Move in short steps so a fast arrow can't skip through a wall.
            for (float moved = 0; moved < distance && !stopped; moved += PROJECTILE_STEP) {
                float step = Math.min(PROJECTILE_STEP, distance - moved);
                float nextX = projectile.x + projectile.velocityX / speed * step;
                float nextY = projectile.y + projectile.velocityY / speed * step;
                if (tileMap.stopsShot(nextX, nextY, FLIGHT_HEIGHT)) {
                    if (projectile.sprite.isArrow()) SoundCue.ARROW_IMPACT.playAt(nextX, nextY);
                    stopped = true;
                } else {
                    boolean hit = hitTarget(projectile, nextX, nextY + projectile.height());
                    if (hit && !projectile.hostile) {
                        SoundCue impact = projectile.sprite.isArrow() ? SoundCue.ARROW_IMPACT : SoundCue.HIT_ON_METAL;
                        impact.playAt(nextX, nextY);
                    }
                    projectile.x = nextX;
                    projectile.y = nextY;
                    projectile.distanceLeft -= step;
                    stopped = hit || projectile.distanceLeft <= 0;
                }
            }
            if (stopped) {
                // The impact sprays back the way the shot came from.
                playEffect(projectile.impact, projectile.x, projectile.y + FLIGHT_HEIGHT, projectile.rotation + 180f);
                it.remove();
            }
        }
    }

    private boolean hitTarget(Projectile projectile, float x, float y) {
        float fromX = projectile.x - projectile.velocityX;
        float fromY = projectile.y - projectile.velocityY;
        if (projectile.hostile) {
            for (Hero hero : heroes) {
                if (hero.isStruckAt(x, y)) {
                    hero.takeDamage(projectile.damage, fromX, fromY);
                    return true;
                }
            }
        } else {
            if (bosses.strikeAt(x, y, projectile.damage, replicaState == null)) return true;
            for (int i = 0; i < getEnemyCount(); i++) {
                if (!visibleEnemy(i).isStruckAt(x, y)) continue;
                if (replicaState == null && damageEnemy(enemies.get(i), projectile.damage, fromX, fromY)) {
                    enemies.remove(i);
                }
                return true;
            }
        }
        return false;
    }

    private void drawFrame(SpriteBatch batch, EffectType type, float time, float x, float y, float rotation) {
        drawFrame(batch, type, time, x, y, rotation, false);
    }

    private void drawFrame(SpriteBatch batch, EffectType type, float time, float x, float y, float rotation, boolean mirrored) {
        TextureRegion[] frames = effectFrames.get(type);
        int frame = (int) (time * type.fps);
        frame = type.loop ? frame % frames.length : Math.min(frame, frames.length - 1);
        float pivotFromBottom = type.frameHeight - type.pivotY;
        batch.draw(frames[frame], Math.round(x - type.pivotX), Math.round(y - pivotFromBottom),
                type.pivotX, pivotFromBottom, type.frameWidth, type.frameHeight, type.scale, mirrored ? -type.scale : type.scale, rotation);
    }

    /**
     * Draws a trail with its head at (x, y), showing
     * no more than length pixels of it behind the head.
     */
    private void drawTrail(SpriteBatch batch, EffectType type, float time, float x, float y, float rotation, float length) {
        TextureRegion frame = effectFrames.get(type)[(int) (time * type.fps) % type.frames];
        int shown = (int) Math.min(type.pivotX, Math.max(0f, length));
        int hidden = type.pivotX - shown;
        float pivotFromBottom = type.frameHeight - type.pivotY;
        // (x, y) is where the head goes; the part that is shown starts `shown` pixels to its left.
        batch.draw(frame.getTexture(), Math.round(x) - shown, Math.round(y - pivotFromBottom), shown, pivotFromBottom,
                type.frameWidth - hidden, type.frameHeight, 1f, 1f, rotation,
                frame.getRegionX() + hidden, frame.getRegionY(), type.frameWidth - hidden, type.frameHeight, false, false);
    }

    /** Draws one frame of a looping effect that something else is timing, like a hero's charge-up. */
    public void drawEffect(SpriteBatch batch, EffectType type, float time, float x, float y, float rotation) {
        drawFrame(batch, type, time, x, y, rotation);
    }

    /**
     * Draws everything in one row of the map that heroes in that row stand in front of: the
     * dropped weapons on the floor, shots flying away up the screen, and effects on the far
     * side of whoever made them. Call before drawing that row's heroes.
     */
    public void drawRowFloor(SpriteBatch batch, int row) {
        // The robots' detection zones are a tint on the floor itself, under everything else.
        detectionZone.drawRow(batch, pixelTexture, row);
        bosses.drawRowFloor(batch, pixelTexture, row);
        for (DroppedWeapon dropped : droppedWeapons) {
            if (TileMap.rowAt(dropped.y) != row) continue;
            // The ground sprites point right; turn each about its middle to the angle it was dropped at.
            Texture texture = groundTextures.get(dropped.weapon);
            float width = texture.getWidth();
            float height = texture.getHeight();
            batch.draw(texture, Math.round(dropped.x - width / 2f), Math.round(dropped.y - height / 2f),
                    width / 2f, height / 2f, width, height, 1f, 1f, dropped.rotation,
                    0, 0, texture.getWidth(), texture.getHeight(), false, false);
        }
        for (EnemyWorldState.FloorPowerup pickup : pickups) {
            if (TileMap.rowAt(pickup.y) == row) drawPickup(batch, pickup);
        }
        drawRowFlying(batch, row, true);
        // A boss stands over what lies on the floor of its row.
        bosses.drawRowBosses(batch, row);
        // Robots are drawn with their row, before heroes. a hero in the same row stands in front.
        for (int i = 0; i < getEnemyCount(); i++) {
            Enemy enemy = visibleEnemy(i);
            if (enemy.getRow() == row) enemy.draw(batch);
        }
    }

    /** Draws the rest of the projectiles and effects in one row of the map. Call after drawing that row's heroes. */
    public void drawRowAir(SpriteBatch batch, int row) {
        drawRowFlying(batch, row, false);
        for (int i = 0; i < getEnemyCount(); i++) {
            Enemy enemy = visibleEnemy(i);
            if (enemy.getRow() == row) enemy.drawBars(batch, pixelTexture);
        }
        bosses.drawRowAir(batch, pixelTexture, row);
    }

    /** Draws the projectiles and effects of one row that go behind that row's heroes, or the ones that go in front. */
    private void drawRowFlying(SpriteBatch batch, int row, boolean behindHeroes) {
        if (replicaState != null) {
            for (EnemyWorldState.Shot shot : replicaState.shots) {
                if (shotRow(shot.x, shot.y) == row && shot.behindHeroes == behindHeroes) {
                    drawTrail(batch, shot.sprite, shot.time, shot.x, shot.y + shot.height,
                            shot.rotation, shot.flown + SHOT_HEAD_ROOM);
                }
            }
        }
        for (Projectile projectile : projectiles) {
            if (shotRow(projectile.x, projectile.y) != row) continue;
            // A shot heading up the screen is going away from the camera, past whoever fired it.
            if ((projectile.velocityY > 0f) != behindHeroes) continue;
            if (projectile.trail != null) {
                // Only as much trail as the shot has flown, so it never reaches back behind the bow.
                drawTrail(batch, projectile.trail, projectile.time,
                        projectile.x - MathUtils.cosDeg(projectile.drawnRotation()) * TRAIL_SETBACK,
                        projectile.y + projectile.height() - MathUtils.sinDeg(projectile.drawnRotation()) * TRAIL_SETBACK,
                        projectile.drawnRotation(), projectile.flown());
            }
            // A shot's own tail grows out behind it as it flies: none of it shows behind where it was fired from.
            drawTrail(batch, projectile.sprite, projectile.time, projectile.x, projectile.y + projectile.height(),
                    projectile.drawnRotation(), projectile.flown() + SHOT_HEAD_ROOM);
        }
        for (Effect effect : effects) {
            // An effect is sorted by the floor under it, not by how high it is drawn.
            if (effect.behindHeroes != behindHeroes || effectRow(effect) != row) continue;
            drawFrame(batch, effect.type, effect.time, effect.x, effect.y, effect.rotation, effect.mirrored);
        }
    }

    public void setLootSender(Consumer<LootMessage> sender) {
        lootSender = sender;
    }

    /** Puts a powerup on the floor. Only the host does: everyone else sees it in the host's update. */
    public void dropPowerup(Powerup powerup, float x, float y) {
        if (replicaState != null) return;
        EnemyWorldState.FloorPowerup pickup = new EnemyWorldState.FloorPowerup();
        pickup.id = nextPickupId++;
        pickup.powerup = powerup;
        pickup.x = x;
        pickup.y = y;
        pickups.add(pickup);
    }

    /** A boss has fallen at (x, y): its loot lands round it. */
    public void dropBossLoot(float x, float y) {
        if (replicaState == null) dropLoot(LootTable.boss(), x, y);
    }

    /** E near a closed chest. The host opens it; a joined player asks the host. */
    public void openNearestChest(float x, float y, float range) {
        GridPoint2 chest = tileMap.nearestClosedChest(x, y, range);
        if (chest == null) return;
        if (replicaState != null) {
            lootSender.accept(LootMessage.open(tileMap.chestId(chest.x, chest.y)));
            return;
        }
        openChest(chest);
    }

    /** On the host: carries out a joined player's request to open a chest. */
    public void answerLootRequest(LootMessage request) {
        if (replicaState != null || request.kind != LootMessage.Kind.OPEN) return;
        int cols = tileMap.getCols();
        if (request.id < 0 || request.id >= cols * tileMap.getRows()) return;
        openChest(new GridPoint2(request.id % cols, request.id / cols));
    }

    private void openChest(GridPoint2 chest) {
        if (!tileMap.openChest(chest.x, chest.y)) return;
        float x = (chest.x + 0.5f) * TileMap.TILE_SIZE;
        float y = (chest.y + 0.5f) * TileMap.TILE_SIZE;
        playEffect(EffectType.READY_EMBER, x, y + FLIGHT_HEIGHT, 0f);
        dropLoot(LootTable.chest(chest.y / (float) tileMap.getRows()), x, y);
    }

    private void dropLoot(ArrayList<LootTable.Drop> drops, float x, float y) {
        for (int i = 0; i < drops.size(); i++) {
            LootTable.Drop drop = drops.get(i);
            float[] spot = lootSpot(x, y, i);
            if (drop.weapon != null) dropWeapon(drop.weapon, spot[0], spot[1], 0f);
            else dropPowerup(drop.powerup, spot[0], spot[1]);
        }
    }

    private float[] lootSpot(float x, float y, int first) {
        for (int i = 0; i < LOOT_SPOTS.length; i++) {
            float[] offset = LOOT_SPOTS[(first + i) % LOOT_SPOTS.length];
            float spotX = x + offset[0];
            float spotY = y + offset[1];
            if (!tileMap.overlapsSolid(spotX, spotY, LOOT_CLEARANCE, LOOT_CLEARANCE) && !hasLootNear(spotX, spotY)) {
                return new float[] {spotX, spotY};
            }
        }
        return new float[] {x, y};
    }

    private boolean hasLootNear(float x, float y) {
        if (hasWeaponNear(x, y, LOOT_SPACING)) return true;
        for (EnemyWorldState.FloorPowerup pickup : pickups) {
            if (Math.hypot(pickup.x - x, pickup.y - y) < LOOT_SPACING) return true;
        }
        return false;
    }

    /** The host awards each pickup once. A remote hero's listener sends it to that player. */
    private void collectPickups() {
        for (Iterator<EnemyWorldState.FloorPowerup> it = pickups.iterator(); it.hasNext(); ) {
            EnemyWorldState.FloorPowerup pickup = it.next();
            for (Hero hero : heroes) {
                if (Math.hypot(hero.getX() - pickup.x, hero.getY() - pickup.y) > PICKUP_RADIUS || !hero.canUse(pickup.powerup)) continue;
                hero.applyPowerup(pickup.powerup);
                it.remove();
                break;
            }
        }
    }

    private void drawPickup(SpriteBatch batch, EnemyWorldState.FloorPowerup pickup) {
        Powerup powerup = pickup.powerup;
        int[] rows = powerup.shape.rows;
        int centerX = Math.round(pickup.x);
        int floorY = Math.round(pickup.y);
        int bottom = floorY + PICKUP_HEIGHT + Math.round(PICKUP_BOB * MathUtils.sin(clock * PICKUP_BOB_RATE + pickup.id));
        int top = bottom + rows.length * ICON_ROW;
        batch.setColor(ICON_SHADOW);
        batch.draw(pixelTexture, centerX - 4, floorY - 1, 8, 2);
        // the outline first, a pixel wider than each row and capped top and bottom, then the fill on top
        batch.setColor(ICON_OUTLINE);
        for (int i = 0; i < rows.length; i++) {
            batch.draw(pixelTexture, centerX - rows[i] / 2 - 1, top - (i + 1) * ICON_ROW, rows[i] + 2, ICON_ROW);
        }
        batch.draw(pixelTexture, centerX - rows[0] / 2, top, rows[0], 1);
        batch.draw(pixelTexture, centerX - rows[rows.length - 1] / 2, bottom - 1, rows[rows.length - 1], 1);
        batch.setColor(powerup.color);
        for (int i = 0; i < rows.length; i++) {
            batch.draw(pixelTexture, centerX - rows[i] / 2, top - (i + 1) * ICON_ROW, rows[i], ICON_ROW);
        }
        if (powerup.shape == Powerup.Shape.CROSS) {
            batch.setColor(Color.WHITE);
            batch.draw(pixelTexture, centerX - 3, top - 3 * ICON_ROW, 6, ICON_ROW);
            batch.draw(pixelTexture, centerX - 1, top - 4 * ICON_ROW, 2, 3 * ICON_ROW);
        } else {
            batch.setColor(ICON_SHINE);
            batch.draw(pixelTexture, centerX - rows[1] / 2 + 1, top - 2 * ICON_ROW, 1, ICON_ROW);
        }
        batch.setColor(Color.WHITE);
    }

    public void dispose() {
        for (Texture texture : effectTextures.values()) texture.dispose();
        for (Texture texture : groundTextures.values()) texture.dispose();
        for (Enemy.Art art : enemyArt.values()) art.dispose();
        bosses.dispose();
        pixelTexture.dispose();
    }
}
