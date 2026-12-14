import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;

/**
 * One robot on the map: where it is, which way it looks, its health and shield, and how it is
 * drawn. What it decides to do is EnemyAI's job, this class only carries the orders out.
 *
 * Like a hero, (x, y) is the middle of its feet in map pixels, a box at the feet is what walls
 * stop, and it has 8 facings. It plays its walk cycle while it moves, faster the faster it
 * goes, and its attack frames while it attacks.
 *
 * Damage drains the shield before health. A shield that has not been hit for a while refills.
 */
public class Enemy {
    /** A kind of robot's sprite sheets, cut into frames. Loaded once and shared by every robot of that kind. */
    public static class Art {
        private final Texture standing;
        private final Texture walk;
        private final Texture attack;
        private final TextureRegion[] standingFrames = new TextureRegion[FACINGS];
        private final TextureRegion[][] walkFrames; // [facing][step]
        private final TextureRegion[][] attackFrames; // [facing][frame]

        public Art(EnemyType type) {
            standing = new Texture(Gdx.files.internal(type.spriteFile));
            walk = new Texture(Gdx.files.internal(type.walkFile));
            attack = new Texture(Gdx.files.internal(type.attackFile));
            int steps = walk.getHeight() / FRAME_HEIGHT;
            int attackSteps = attack.getHeight() / ATTACK_FRAME_SIZE;
            walkFrames = new TextureRegion[FACINGS][steps];
            attackFrames = new TextureRegion[FACINGS][attackSteps];
            for (int facing = 0; facing < FACINGS; facing++) {
                standingFrames[facing] = new TextureRegion(standing, facing * FRAME_WIDTH, 0, FRAME_WIDTH, FRAME_HEIGHT);
                for (int step = 0; step < steps; step++) {
                    walkFrames[facing][step] = new TextureRegion(walk, facing * FRAME_WIDTH, step * FRAME_HEIGHT, FRAME_WIDTH, FRAME_HEIGHT);
                }
                for (int step = 0; step < attackSteps; step++) {
                    attackFrames[facing][step] = new TextureRegion(attack, facing * ATTACK_FRAME_SIZE, step * ATTACK_FRAME_SIZE,
                            ATTACK_FRAME_SIZE, ATTACK_FRAME_SIZE);
                }
            }
        }

        public void dispose() {
            standing.dispose();
            walk.dispose();
            attack.dispose();
        }
    }

    // attack frames, in the order they are on the sheet
    public static final int NOT_ATTACKING = -1;
    public static final int WINDUP_START = 0;
    public static final int WINDUP_HELD = 1;
    public static final int STRIKE = 2;
    public static final int RECOVER = 3;

    public static final float HIT_RADIUS = 9f; // How close to its feet a blow or shot has to land to hit it.
    public static final float CHEST_HEIGHT = 22f; // Height of the middle of its body above the feet.
    public static final float BODY_HALF_WIDTH = 8f; // A shot hits the body as it is drawn: this far either side of its middle,
    public static final float BODY_HEIGHT = 40f; // and from its feet up to this high.
    private static final int FACINGS = 8;
    private static final int FRAME_WIDTH = 32;
    private static final int FRAME_HEIGHT = 48;
    private static final float FEET_OFFSET = 4f; // Empty rows under the feet in the sprite (the shadow).
    // An attack frame is bigger than the others, so a leveled spear fits: the usual figure sits this far inside it.
    private static final int ATTACK_FRAME_SIZE = 80;
    private static final float ATTACK_INSET_X = 24f; // from the frame's left edge to the figure's
    private static final float ATTACK_INSET_Y = 16f; // from the frame's bottom edge to the figure's
    // The part of the robot that walls stop: a box around the feet.
    private static final float HITBOX_WIDTH = 12f;
    private static final float HITBOX_HEIGHT = 8f;
    private static final float ARRIVED_DISTANCE = 1.5f; // Closer to a spot than this counts as being on it.
    private static final float SHIELD_REFILL_DELAY = 4f; // Seconds without being hit before the shield starts to refill.
    private static final float SHIELD_REFILL_RATE = 12f; // Shield points per second once it does.
    // Knockback: a hit shoves the robot away from where it came from, quickly at first and easing to a stop.
    private static final float KNOCKBACK_PER_DAMAGE = 0.5f; // Map pixels it is shoved for each point of damage,
    private static final float KNOCKBACK_MIN = 3f; // but never less than this
    private static final float KNOCKBACK_MAX = 14f; // or more than this.
    private static final float KNOCKBACK_EASE = 0.07f; // Seconds for the shove to lose about two thirds of its speed.
    private static final float HURT_FLASH_TIME = 0.12f; // Seconds a robot shows white after it is hit.
    private static final float HURT_FLASH = 0.7f; // How strongly.
    private static final int BAR_WIDTH = 20;
    private static final float BAR_GAP = 1f; // Between the top of the figure and the first bar, and between bars.
    private static final Color HEALTH_COLOR = new Color(0xd92a2aff);
    private static final Color SHIELD_COLOR = new Color(0x3df0ffff);
    private static final Color AWARENESS_COLOR = new Color(0xffc247ff);
    // Column of the sprite sheets for each 45 degrees counterclockwise from east: e, ne, n, nw, w, sw, s, se.
    private static final int[] COLUMN_BY_ANGLE = {6, 5, 4, 3, 2, 1, 0, 7};

    public final EnemyType type;
    private final int spawnId;
    private final Art art;
    private final TileMap tileMap;
    private float x;
    private float y;
    private float lookAngle = -90f; // Degrees the robot looks toward: 0 = east, counterclockwise.
    private float health;
    private float shield;
    private float maxHealth;
    private float maxShield;
    private float sinceHit;
    private float hurtTimer;
    private boolean moving;
    private float walkTime;
    private final WalkCycle walk = new WalkCycle();
    private float displayX, displayY, displayWalkTime;
    private float blendTime;
    private boolean receivedSnapshot;
    private int attackFrame = NOT_ATTACKING;
    private float awareness; // 0 to 1, shown as a third bar while the robot is noticing someone
    private float knockbackX; // the speed it is still being shoved at, in map pixels per second
    private float knockbackY;

    public Enemy(EnemyType type, Art art, TileMap tileMap, GridPoint2 spawnTile, PartyDifficulty difficulty) {
        this.type = type;
        spawnId = spawnTile.y * tileMap.getCols() + spawnTile.x;
        this.art = art;
        this.tileMap = tileMap;
        x = spawnTile.x * TileMap.TILE_SIZE + TileMap.TILE_SIZE / 2f;
        y = tileMap.standingY(spawnTile.x, spawnTile.y, HITBOX_HEIGHT);
        displayX = x;
        displayY = y;
        health = maxHealth = type.maxHealth * difficulty.robotHealth;
        shield = maxShield = type.maxShield * difficulty.robotHealth;
        sinceHit = SHIELD_REFILL_DELAY;
    }

    /** Keep the percentage left in each bar, including an empty shield. */
    void scaleTo(PartyDifficulty difficulty) {
        float healthLeft = health / maxHealth;
        float shieldLeft = maxShield > 0f ? shield / maxShield : 0f;
        maxHealth = type.maxHealth * difficulty.robotHealth;
        maxShield = type.maxShield * difficulty.robotHealth;
        health = healthLeft * maxHealth;
        shield = shieldLeft * maxShield;
    }

    public EnemyWorldState.Robot snapshot(boolean zoneShown, boolean noticing) {
        EnemyWorldState.Robot state = new EnemyWorldState.Robot();
        state.id = spawnId;
        state.type = type;
        state.x = x;
        state.y = y;
        state.lookAngle = lookAngle;
        state.health = health;
        state.shield = shield;
        state.hurtTime = hurtTimer;
        state.awareness = awareness;
        state.moving = moving;
        state.walkTime = walkTime;
        state.attackFrame = attackFrame;
        state.zoneShown = zoneShown;
        state.noticing = noticing;
        return state;
    }

    public void applySnapshot(EnemyWorldState.Robot state) {
        // Only smooth ordinary steps. Show spawns and attacks at their exact position immediately.
        boolean step = receivedSnapshot && state.attackFrame == NOT_ATTACKING
                && Math.hypot(state.x - x, state.y - y) < TileMap.TILE_SIZE;
        blendTime = step ? 1f / Networking.UPDATES_PER_SECOND : 0f;
        receivedSnapshot = true;
        x = state.x;
        y = state.y;
        lookAngle = state.lookAngle;
        health = state.health;
        shield = state.shield;
        hurtTimer = state.hurtTime;
        awareness = state.awareness;
        moving = state.moving;
        walkTime = state.walkTime;
        setAttackFrame(state.attackFrame);
    }

    /** Render between host updates without moving the actual hitbox. */
    void animate(float delta) {
        if (blendTime > delta) {
            float progress = delta / blendTime;
            displayX = MathUtils.lerp(displayX, x, progress);
            displayY = MathUtils.lerp(displayY, y, progress);
            displayWalkTime = MathUtils.lerp(displayWalkTime, walkTime, progress);
            blendTime -= delta;
        } else {
            displayX = x;
            displayY = y;
            displayWalkTime = walkTime;
            blendTime = 0f;
        }
        walk.blend(moving, delta);
    }

    /** Call once a frame, before the robot's AI: runs its timers and refills its shield. */
    public void update(float deltaSeconds) {
        moving = false;
        hurtTimer = Math.max(0f, hurtTimer - deltaSeconds);
        sinceHit += deltaSeconds;
        if (sinceHit >= SHIELD_REFILL_DELAY) shield = Math.min(maxShield, shield + SHIELD_REFILL_RATE * deltaSeconds);
        if (knockbackX != 0f || knockbackY != 0f) {
            nudge(knockbackX * deltaSeconds, knockbackY * deltaSeconds);
            float kept = (float) Math.exp(-deltaSeconds / KNOCKBACK_EASE);
            knockbackX *= kept;
            knockbackY *= kept;
            if (Math.abs(knockbackX) < 1f && Math.abs(knockbackY) < 1f) knockbackX = knockbackY = 0f;
        }
    }

    /**
     * Walks toward the middle of the feet being at (targetX, targetY) at 'speed,' turning to look
     * that way. Each axis moves on its own, so a robot pushing diagonally into a wall slides
     * along it. Returns true once it is there.
     */
    public boolean moveToward(float targetX, float targetY, float speed, float deltaSeconds) {
        float toX = targetX - x;
        float toY = targetY - y;
        float distance = (float) Math.hypot(toX, toY);
        if (distance <= ARRIVED_DISTANCE) return true;
        float step = Math.min(distance, speed * deltaSeconds);
        float startX = x;
        float startY = y;
        float nextX = x + toX / distance * step;
        if (!blockedAt(nextX, y)) x = nextX;
        float nextY = y + toY / distance * step;
        if (!blockedAt(x, nextY)) y = nextY;
        lookAngle = MathUtils.atan2(toY, toX) * MathUtils.radiansToDegrees;
        if (x != startX || y != startY) {
            moving = true;
            walkTime += WalkCycle.travel(x - startX, y - startY);
        }
        return false;
    }

    /** Moves the robot by (pushX, pushY) if nothing solid is in the way: robots standing on each other ease apart. */
    public void nudge(float pushX, float pushY) {
        if (!blockedAt(x + pushX, y)) x += pushX;
        if (!blockedAt(x, y + pushY)) y += pushY;
    }

    private boolean blockedAt(float feetX, float feetY) {
        return tileMap.overlapsSolid(feetX, feetY + HITBOX_HEIGHT / 2f, HITBOX_WIDTH, HITBOX_HEIGHT);
    }

    /**
     * Takes damage, shield first, from a blow or shot that came from (fromX, fromY),
     * and is knocked back away from there: further the harder the hit. Walls stop it.
     * Returns true if that destroyed the robot.
     */
    public boolean takeDamage(float amount, float fromX, float fromY) {
        float awayX = x - fromX;
        float awayY = y - fromY;
        float distance = (float) Math.hypot(awayX, awayY);
        if (distance > 0f) {
            // A shove that eases off like this covers its starting speed times KNOCKBACK_EASE in all.
            float speed = MathUtils.clamp(amount * KNOCKBACK_PER_DAMAGE, KNOCKBACK_MIN, KNOCKBACK_MAX) / KNOCKBACK_EASE;
            knockbackX = awayX / distance * speed;
            knockbackY = awayY / distance * speed;
        }
        sinceHit = 0f;
        hurtTimer = HURT_FLASH_TIME;
        float absorbed = Math.min(shield, amount);
        shield -= absorbed;
        health -= amount - absorbed;
        return health <= 0f;
    }

    public void lookToward(float targetX, float targetY) {
        if (targetX != x || targetY != y) lookAngle = MathUtils.atan2(targetY - y, targetX - x) * MathUtils.radiansToDegrees;
    }

    public void setLookAngle(float degrees) {
        lookAngle = degrees;
    }

    public float getLookAngle() {
        return lookAngle;
    }

    /** One of WINDUP_START, WINDUP_HELD, STRIKE, RECOVER, or NOT_ATTACKING. */
    public void setAttackFrame(int frame) {
        // Both AI updates and host snapshots can hold the same frame for several ticks.
        if (frame == attackFrame) return;
        if (type == EnemyType.CASTER && attackFrame == NOT_ATTACKING && (frame == WINDUP_START || frame == WINDUP_HELD)) {
            SoundCue.CASTER.playAt(x, y);
        }
        attackFrame = frame;
        if (frame == STRIKE) {
            if (type == EnemyType.LANCER) SoundCue.LANCER.playAt(x, y);
            if (type == EnemyType.GUNNER) SoundCue.GUNNER.playAt(x, y);
        }
    }

    public void setAwareness(float awareness) {
        this.awareness = awareness;
    }

    /** The number that tells this robot from every other: the tile it spawned on, flattened using the map width. */
    public int getId() {
        return spawnId;
    }

    public float getX() {
        return x;
    }

    public float getY() {
        return y;
    }

    /**
     * Whether a shot drawn at (shotX, shotY) on screen is on the robot's body. A shot is drawn
     * well above the floor spot it is over, so testing that floor spot against the feet let
     * shots pass through the legs of a robot they were plainly aimed at.
     */
    public boolean isStruckAt(float shotX, float shotY) {
        return Math.abs(shotX - x) <= BODY_HALF_WIDTH && shotY >= y && shotY <= y + BODY_HEIGHT;
    }

    public boolean isMoving() {
        return moving;
    }

    public boolean isDead() {
        return health <= 0f;
    }

    /** The map row the robot's feet are in, used to draw it in front of or behind walls. */
    public int getRow() {
        return TileMap.rowAt(displayY);
    }

    private int column() {
        // 360 / 8 = 45 degrees per facing, each reaching 22.5 degrees either side of its center.
        return COLUMN_BY_ANGLE[Math.floorMod(Math.round(lookAngle / 45f), 8)];
    }

    public void draw(SpriteBatch batch) {
        int column = column();
        float drawX = displayX - FRAME_WIDTH / 2f;
        float drawY = displayY - FEET_OFFSET;
        TextureRegion frame;
        if (attackFrame != NOT_ATTACKING) {
            frame = art.attackFrames[column][attackFrame];
            drawX -= ATTACK_INSET_X;
            drawY -= ATTACK_INSET_Y;
        } else {
            walk.sample(displayWalkTime, moving, column == 2 || column == 6);
            frame = moving ? art.walkFrames[column][walk.frame] : art.standingFrames[column];
            drawX += walk.offsetX;
            drawY += walk.offsetY;
        }
        batch.draw(frame, drawX, drawY);
        if (hurtTimer > 0f) {
            // drawn again, added on top, so the robot flashes
            batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
            batch.setColor(1f, 1f, 1f, HURT_FLASH * hurtTimer / HURT_FLASH_TIME);
            batch.draw(frame, drawX, drawY);
            batch.setColor(Color.WHITE);
            batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        }
    }

    /**
     * Draws the bars over the robot's head: health, the shield above it if this kind has one,
     * and a thin third one that fills while the robot is noticing someone.
     */
    public void drawBars(SpriteBatch batch, Texture pixel) {
        float bottom = displayY - FEET_OFFSET + FRAME_HEIGHT + BAR_GAP;
        StatusBar.draw(batch, pixel, displayX, bottom, BAR_WIDTH, health / maxHealth, HEALTH_COLOR);
        bottom += StatusBar.HEIGHT + BAR_GAP;
        if (maxShield > 0f) {
            StatusBar.draw(batch, pixel, displayX, bottom, BAR_WIDTH, shield / maxShield, SHIELD_COLOR);
            bottom += StatusBar.HEIGHT + BAR_GAP;
        }
        if (awareness > 0f && awareness < 1f) {
            StatusBar.draw(batch, pixel, displayX, bottom, BAR_WIDTH, awareness, AWARENESS_COLOR);
        }
    }
}
