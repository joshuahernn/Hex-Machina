import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.IntMap;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Iterator;

/**
 * The bosses of a level, and the keys they drop. GameWorld owns one of these and hands it the
 * frame's work. It runs the fights, settles the heroes' hits on the bosses, and draws them.
 *
 * The map's boss spawns are taken from the bottom of the map up, one per stage, and so are its
 * gates. The boss at spawn 0 guards gate 0. A boss that is destroyed leaves a key where it
 * stood, and the gate opens when a hero picks the key up.
 *
 * In co-op the host runs the fights. The other players get the bosses, keys and open gates in
 * the host's updates (capture and apply) and so they only draw them.
 */
public class BossRoster {
    // Which boss each stage has, from the bottom of the map up. A stage past the end of this has none yet.
    private static final BossType[] STAGE_BOSSES = {BossType.WARDEN, BossType.BOMBARD, BossType.ARCHON};
    private static final float KEY_PICKUP_RANGE = 16f;
    // The round window a wall in front of a boss or a key is drawn see-through with:
    // how far out it is clearest, and how high above the feet (or the floor) its middle is.
    private static final float BOSS_WINDOW_WIDTH = 54f; // A boss's window is an oval the shape of its body: how far it reaches to either side,
    private static final float BOSS_WINDOW_TALL = 72f; // and above and below.
    private static final float BOSS_WINDOW_HEIGHT = 32f;
    private static final float KEY_WINDOW = 12f;
    private static final float KEY_WINDOW_HEIGHT = 6f;
    private static final float KEY_WAIT = 1f; // Seconds a key lies there before it can be picked up, so it is seen to drop.
    private static final float KEY_BOB = 2f; // A key on the floor drifts up and down this many pixels,
    private static final float KEY_BOB_TIME = 1.2f; // once every this many seconds, so it catches the eye.
    private static final int DEATH_BLASTS = 6; // A destroyed boss goes up in this many blasts,
    private static final float DEATH_BLAST_GAP = 0.12f; // this far apart,
    private static final float DEATH_BLAST_SPREAD = 20f; // scattered this far across its body.

    /** A blast still to come where a boss was destroyed. */
    private static class PendingBlast {
        float delay;
        final float x;
        final float y;

        PendingBlast(float delay, float x, float y) {
            this.delay = delay;
            this.x = x;
            this.y = y;
        }
    }

    private final TileMap tileMap;
    private final GameWorld world;
    private final ArenaMusic music = new ArenaMusic();
    private final EnumMap<BossType, Boss.Art> art = new EnumMap<>(BossType.class);
    private final Texture keyTexture;
    private final ArrayList<GridPoint2> spawns = new ArrayList<>();
    private final ArrayList<Boss> bosses = new ArrayList<>(); // the fights this computer runs
    private final ArrayList<BossState.Key> keys = new ArrayList<>();
    private final ArrayList<PendingBlast> blasts = new ArrayList<>();
    private final ArrayList<Hero> seenHeroes = new ArrayList<>(); // the heroes a boss can see: all but the invisible (the invis cheat)
    // what the host last sent, while this computer only draws the fights
    private boolean replica;
    private final IntMap<Boss> replicaBosses = new IntMap<>();
    private final ArrayList<Boss> replicaShown = new ArrayList<>();
    private BossState.Key[] replicaKeys = {};
    private float time;

    public BossRoster(TileMap tileMap, GameWorld world) {
        this.tileMap = tileMap;
        this.world = world;
        keyTexture = new Texture(Gdx.files.internal("objects/boss_key.png"));
        spawns.addAll(tileMap.getBossSpawns());
        spawns.sort((a, b) -> Integer.compare(a.y, b.y));
        for (int stage = 0; stage < spawns.size() && stage < STAGE_BOSSES.length; stage++) {
            bosses.add(create(STAGE_BOSSES[stage], stage));
        }
    }

    private Boss create(BossType type, int stage) {
        if (!art.containsKey(type)) art.put(type, new Boss.Art(type));
        switch (type) {
            case BOMBARD:
                return new BombardBoss(stage, art.get(type), tileMap, world, spawns.get(stage));
            case ARCHON:
                return new ArchonBoss(stage, art.get(type), tileMap, world, spawns.get(stage));
            case WARDEN:
            default:
                return new WardenBoss(stage, art.get(type), tileMap, world, spawns.get(stage));
        }
    }

    /** The bosses to draw and to stop shots on: this computer's own, or the host's. */
    private ArrayList<Boss> shown() {
        return replica ? replicaShown : bosses;
    }

    /** How many bosses are still standing. */
    public int getBossCount() {
        return shown().size();
    }

    void scaleHealth(PartyDifficulty before, PartyDifficulty after) {
        for (Boss boss : bosses) {
            boss.scaleHealth(before, after);
        }
    }

    /** The boss from the map's `stage`th boss spawn, or null if it is gone. */
    public Boss getBoss(int stage) {
        for (Boss boss : shown()) {
            if (boss.id == stage) return boss;
        }
        return null;
    }

    /** Where boss `stage` (0 is the first) stood at the start, whether or not it is still there. */
    public GridPoint2 getSpawn(int stage) {
        return spawns.get(stage);
    }

    /** The boss the party is fighting (one that is awake), or else the next one they will reach; null if none is left. */
    public Boss nextBoss() {
        Boss next = null;
        for (Boss boss : shown()) {
            if (boss.isAwake()) return boss;
            if (next == null || boss.id < next.id) next = boss;
        }
        return next;
    }

    /** The killboss cheat: the boss is destroyed at the next update, and drops its key as if it had been beaten. */
    public void defeat(Boss boss) {
        if (!replica) boss.takeDamage(boss.getHealth());
    }

    /** Guests can hear a hit without changing the boss's health. */
    public boolean touchesBoss(GameWorld.MeleeHit hit, Hero striker) {
        for (Boss boss : shown()) {
            if (touchesBoss(boss, hit, striker)) return true;
        }
        return false;
    }

    private boolean touchesBoss(Boss boss, GameWorld.MeleeHit hit, Hero striker) {
        if (Math.hypot(boss.getX() - hit.x, boss.getY() - hit.y) > Boss.HIT_RADIUS + hit.radius) return false;
        return striker == null || tileMap.hasClearLine(striker.getX(), striker.getY(), boss.getX(), boss.getY());
    }

    /**
     * Call once a frame on the computer that runs the fights
     */
    public void update(float deltaSeconds, ArrayList<Hero> heroes, ArrayList<GameWorld.MeleeHit> meleeHits) {
        for (GameWorld.MeleeHit hit : meleeHits) {
            // a blow comes from the hero nearest to where it landed, and does not reach through a wall
            Hero striker = world.nearestHero(hit.x, hit.y);
            for (Boss boss : bosses) {
                if (!touchesBoss(boss, hit, striker)) continue;
                hit.impact.playAt(hit.x, hit.y);
                boss.takeDamage(hit.damage);
            }
        }
        seenHeroes.clear();
        for (Hero hero : heroes) {
            if (!hero.isHidden()) seenHeroes.add(hero);
        }
        for (Iterator<Boss> it = bosses.iterator(); it.hasNext(); ) {
            Boss boss = it.next();
            if (boss.getHealth() <= 0f) {
                destroyed(boss);
                it.remove();
            } else {
                boss.update(deltaSeconds, seenHeroes);
            }
        }
        for (Iterator<BossState.Key> it = keys.iterator(); it.hasNext(); ) {
            BossState.Key key = it.next();
            key.wait = Math.max(0f, key.wait - deltaSeconds);
            if (key.wait > 0f) continue;
            for (Hero hero : heroes) {
                if (Math.hypot(hero.getX() - key.x, hero.getY() - key.y) > KEY_PICKUP_RANGE) continue;
                if (key.gate < tileMap.getGates().size()) tileMap.openGate(tileMap.getGates().get(key.gate));
                SoundCue.BOSS_KEY.play();
                world.playEffect(EffectType.READY_EMBER, key.x, key.y + GameWorld.FLIGHT_HEIGHT, 0f);
                it.remove();
                break;
            }
        }
    }

    /** Call once a frame on every computer: a wall with a boss or a key behind it is drawn see-through. */
    public void revealWalls() {
        for (Boss boss : shown()) {
            tileMap.revealBody(boss.getX(), boss.getY(), BOSS_WINDOW_HEIGHT, BOSS_WINDOW_WIDTH, BOSS_WINDOW_TALL);
            boss.revealLoose();
        }
        if (replica) {
            for (BossState.Key key : replicaKeys) tileMap.revealBehind(key.x, key.y, KEY_WINDOW_HEIGHT, KEY_WINDOW);
        } else {
            for (BossState.Key key : keys) tileMap.revealBehind(key.x, key.y, KEY_WINDOW_HEIGHT, KEY_WINDOW);
        }
    }

    /** Call once a frame on every computer for the boss sounds and destruction effects. */
    public void updateEffects(float deltaSeconds) {
        time += deltaSeconds;
        BossType arena = null;
        float intensity = 0f;
        for (Boss boss : shown()) {
            boss.updateSounds();
            float nearby = boss.battleIntensity();
            if (nearby > intensity) {
                arena = boss.type;
                intensity = nearby;
            }
        }
        music.update(arena, intensity, deltaSeconds);
        for (Iterator<PendingBlast> it = blasts.iterator(); it.hasNext(); ) {
            PendingBlast blast = it.next();
            blast.delay -= deltaSeconds;
            if (blast.delay > 0f) continue;
            world.playEffect(EffectType.BLAST, blast.x, blast.y, 0f);
            it.remove();
        }
    }

    /** A destroyed boss leaves its loot and key on the floor. */
    private void destroyed(Boss boss) {
        world.dropBossLoot(boss.getX(), boss.getY());
        scatterBlasts(boss);
        BossState.Key key = new BossState.Key();
        key.x = boss.getX();
        key.y = boss.getY();
        key.gate = boss.id;
        key.wait = KEY_WAIT;
        keys.add(key);
    }

    private void scatterBlasts(Boss boss) {
        boss.playDefeat();
        float x = boss.getX(), y = boss.getY();
        for (int i = 0; i < DEATH_BLASTS; i++) {
            blasts.add(new PendingBlast(i * DEATH_BLAST_GAP,
                    x + MathUtils.random(-DEATH_BLAST_SPREAD, DEATH_BLAST_SPREAD),
                    y + Boss.CHEST_HEIGHT + MathUtils.random(-DEATH_BLAST_SPREAD, DEATH_BLAST_SPREAD)));
        }
    }

    /**
     * A hero's shot is at (x, y) on screen. If that is on a boss the shot stops there: returns
     * true. It does its damage only if `damages`, which is false on a computer that only draws.
     */
    public boolean strikeAt(float x, float y, float damage, boolean damages) {
        for (Boss boss : shown()) {
            if (!boss.isStruckAt(x, y)) continue;
            if (damages) boss.takeDamage(damage);
            return true;
        }
        return false;
    }

    /** Stops running the fights and draws the host's instead, or goes back to running them. */
    public void setReplica(boolean enabled) {
        if (enabled == replica) return;
        replica = enabled;
        replicaBosses.clear();
        replicaShown.clear();
        replicaKeys = new BossState.Key[0];
    }

    /** Adds the bosses, keys and open gates to an update the host is about to send. */
    public void capture(EnemyWorldState state) {
        state.bosses = new BossState[bosses.size()];
        for (int i = 0; i < bosses.size(); i++) state.bosses[i] = bosses.get(i).snapshot();
        state.keys = keys.toArray(new BossState.Key[0]);
        state.gatesOpen = 0;
        for (GridPoint2 gate : tileMap.getGates()) {
            if (tileMap.isGateUnlocked(gate)) state.gatesOpen++;
        }
    }

    /** Takes the bosses, keys and open gates from an update the host sent. */
    public void apply(EnemyWorldState state) {
        if (!replica) return;
        for (BossState boss : state.bosses) {
            if (boss.id >= spawns.size()) return;
        }
        ArrayList<Boss> before = new ArrayList<>(replicaShown);
        replicaShown.clear();
        for (BossState sent : state.bosses) {
            Boss boss = replicaBosses.get(sent.id);
            if (boss == null || boss.type != sent.type) {
                boss = create(sent.type, sent.id);
                replicaBosses.put(sent.id, boss);
            }
            boss.applySnapshot(sent);
            replicaShown.add(boss);
            before.remove(boss);
        }
        // A boss that is missing from the update was destroyed on the host.
        for (Boss gone : before) {
            scatterBlasts(gone);
            replicaBosses.remove(gone.id);
        }
        // A key leaving the floor means someone in the party collected it.
        for (BossState.Key key : replicaKeys) {
            boolean onFloor = false;
            for (BossState.Key next : state.keys) {
                if (next.gate == key.gate) onFloor = true;
            }
            if (!onFloor) SoundCue.BOSS_KEY.play();
        }
        replicaKeys = state.keys;
        int open = 0;
        for (GridPoint2 gate : tileMap.getGates()) {
            if (tileMap.isGateUnlocked(gate)) open++;
        }
        while (open < state.gatesOpen && tileMap.openNextGate()) open++;
    }

    /**
     * Draws what lies on the floor of one row of the map: the bosses' warnings and the keys.
     * Call before anything that stands on that floor.
     */
    public void drawRowFloor(SpriteBatch batch, Texture pixel, int row) {
        for (Boss boss : shown()) boss.drawWarning(batch, pixel, row);
        if (replica) {
            for (BossState.Key key : replicaKeys) drawKey(batch, key, row);
        } else {
            for (BossState.Key key : keys) drawKey(batch, key, row);
        }
    }

    /**
     * Draws the bosses whose feet are in one row of the map. Call after whatever lies on that
     * row's floor (dropped weapons, say), so a boss stands over it, and before that row's heroes.
     */
    public void drawRowBosses(SpriteBatch batch, int row) {
        for (Boss boss : shown()) {
            if (boss.getRow() == row) boss.draw(batch);
        }
    }

    private void drawKey(SpriteBatch batch, BossState.Key key, int row) {
        if (TileMap.rowAt(key.y) != row) return;
        float bob = KEY_BOB * MathUtils.sin(time / KEY_BOB_TIME * MathUtils.PI2);
        batch.draw(keyTexture, Math.round(key.x - keyTexture.getWidth() / 2f), Math.round(key.y + KEY_BOB + bob));
    }

    /** Draws the health bars of the bosses in one row of the map, over everything else in it. */
    public void drawRowAir(SpriteBatch batch, Texture pixel, int row) {
        for (Boss boss : shown()) {
            boss.drawLoose(batch, row);
            if (boss.getRow() != row) continue;
            boss.drawAttack(batch, pixel);
            boss.drawBar(batch, pixel);
        }
    }

    public void dispose() {
        music.dispose();
        for (Boss.Art sheets : art.values()) sheets.dispose();
        keyTexture.dispose();
    }
}
