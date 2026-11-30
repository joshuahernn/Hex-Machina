/**
 * The kinds of robot. Everything that differs between them lives here, so adding a kind is
 * one line plus its three sprite sheets in resources/enemies (standing, walk, attack).
 *
 * A melee robot closes in and strikes whatever is within its attack range. A ranged one stops
 * at its hold distance while it can see its target, and fires a shot.
 *
 * An attack has three parts: the wind-up, the strike, and the recovery.
 */
public enum EnemyType {
    LANCER("enemies/robot_lancer", 110f, 40f, 28f, 62f,
            30f, 0f, 0.45f, 0.22f, 0.4f, 0.7f, 12f, null, null, 0f),
    GUNNER("enemies/robot_gunner", 70f, 40f, 26f, 50f,
            6f * TileMap.TILE_SIZE, 4.5f * TileMap.TILE_SIZE, 0.6f, 0.12f, 0.5f, 2.2f, 16f,
            EffectType.ROCKET, EffectType.BLAST, 150f),
    CASTER("enemies/robot_caster", 55f, 55f, 26f, 54f,
            6.5f * TileMap.TILE_SIZE, 4f * TileMap.TILE_SIZE, 0.6f, 0.12f, 0.45f, 1.8f, 10f,
            EffectType.ORB_ENEMY, EffectType.BURST_MAGENTA, 170f);

    public final String spriteFile; // standing: one row of 8 frames, one per facing
    public final String walkFile;   // walking: the same 8 facings across, the steps of the cycle down
    public final String attackFile; // attacking: the 8 facings across, 4 frames down, each 80x80
    public final float maxHealth;
    public final float maxShield; // 0 = this kind has no shield, and shows no shield bar
    public final float patrolSpeed; // map pixels per second
    public final float chaseSpeed;
    public final float attackRange; // an attack starts when the target is this close
    public final float holdDistance; // a ranged robot comes no closer than this while it can see its target
    public final float windupTime;
    public final float strikeTime;
    public final float recoverTime;
    public final float cooldown; // seconds after an attack before the next can start
    public final float damage;
    public final EffectType shot; // what a ranged robot fires; null = it strikes in melee
    public final EffectType shotImpact;
    public final float shotSpeed;

    EnemyType(String sprite, float maxHealth, float maxShield, float patrolSpeed, float chaseSpeed,
              float attackRange, float holdDistance, float windupTime, float strikeTime, float recoverTime,
              float cooldown, float damage, EffectType shot, EffectType shotImpact, float shotSpeed) {
        spriteFile = sprite + ".png";
        walkFile = sprite + "_walk.png";
        attackFile = sprite + "_attack.png";
        this.maxHealth = maxHealth;
        this.maxShield = maxShield;
        this.patrolSpeed = patrolSpeed;
        this.chaseSpeed = chaseSpeed;
        this.attackRange = attackRange;
        this.holdDistance = holdDistance;
        this.windupTime = windupTime;
        this.strikeTime = strikeTime;
        this.recoverTime = recoverTime;
        this.cooldown = cooldown;
        this.damage = damage;
        this.shot = shot;
        this.shotImpact = shotImpact;
        this.shotSpeed = shotSpeed;
    }

    public boolean isRanged() {
        return shot != null;
    }
}
