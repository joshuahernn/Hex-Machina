/** Multipliers on the original enemy stats. Only the host advances the tier during a run. */
public enum PartyDifficulty {
    //   Players   Robot HP   Boss HP   Damage   Attack rate   Boss tempo   Pursuit
    SOLO(1,         1.20f,     1.25f,    1.15f,   1.15f,        1.08f,       1.10f),
    DUO(2,          1.65f,     2.25f,    1.25f,   1.25f,        1.14f,       1.15f),
    TRIO(3,         2.00f,     3.25f,    1.35f,   1.35f,        1.20f,       1.20f);

    // Speed up enemy attacks without speeding up the rest of the game.
    public static final float ATTACK_SPEED = 3f;

    public final int players;
    public final float robotHealth;
    public final float bossHealth;
    public final float damage;
    public final float attackRate;
    public final float bossRate;
    public final float pursuit;

    PartyDifficulty(int players, float robotHealth, float bossHealth, float damage,
                    float attackRate, float bossRate, float pursuit) {
        this.players = players;
        this.robotHealth = robotHealth;
        this.bossHealth = bossHealth;
        this.damage = damage;
        this.attackRate = attackRate * ATTACK_SPEED;
        this.bossRate = bossRate;
        this.pursuit = pursuit;
    }

    public static PartyDifficulty forSize(int players) {
        if (players >= 3) return TRIO;
        if (players == 2) return DUO;
        return SOLO;
    }
}
