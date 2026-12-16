/**
 * The kinds of boss, one per stage of a level. The shared stuff between bosses lives here:
 * what each one does in a fight is its own class (WardenBoss, BombardBoss, ArchonBoss).
 *
 * A boss's sheets are drawn by make_boss.py: every frame is 160x152 with the middle of its feet
 * 80 from the left and 40 from the bottom.
 */
public enum BossType {
    WARDEN("enemies/boss_warden", 1000f, 40f, EnemyType.LANCER, EnemyType.GUNNER),
    BOMBARD("enemies/boss_bombard", 1000f, 30f, EnemyType.LANCER),
    ARCHON("enemies/boss_archon", 1000f, 34f, EnemyType.LANCER, EnemyType.CASTER);

    public final String spriteFile; // standing: one row of 8 frames, one per facing
    public final String walkFile;   // walking: the same 8 facings across, the steps of the cycle down
    public final String attackFile; // attacking: the 8 facings across, one pose per row
    public final float maxHealth;
    public final float walkSpeed; // map pixels per second

    private final EnemyType[] minions;

    BossType(String sprite, float maxHealth, float walkSpeed, EnemyType... minions) {
        spriteFile = sprite + ".png";
        walkFile = sprite + "_walk.png";
        attackFile = sprite + "_attack.png";
        this.maxHealth = maxHealth;
        this.walkSpeed = walkSpeed;
        this.minions = minions;
    }

    EnemyType minionAt(int index) {
        return minions[index % minions.length];
    }
}
