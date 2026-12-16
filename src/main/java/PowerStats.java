/**
 * The buffs one hero is carrying. Permanent upgrades stack (up to MAX_STACKS), a shield soaks
 * damage until it is gone, and a potion lasts POTION_TIME seconds. All of it is lost when the
 * hero dies (Hero.applyHit), as the design doc says.
 *
 * The host needs a guest's damage multiplier for combat, and their stacks and shield
 * to leave pickups on the floor when the guest is already at the limit.
 */
public class PowerStats {
    public static final int MAX_STACKS = 5;
    public static final float DAMAGE_PER_STACK = 0.15f;
    public static final float SPEED_PER_STACK = 0.08f;
    public static final float HASTE_PER_STACK = 0.10f; // how much faster the attack cooldown runs, per stack
    public static final float SHIELD_AMOUNT = 30f;
    public static final float MAX_SHIELD = 60f;
    public static final float RAGE_FACTOR = 1.5f;
    public static final float SWIFT_FACTOR = 1.35f;
    public static final float POTION_TIME = 15f;
    /** The most damage multiplier a legitimate hero can have: Networking throws away anything above it. */
    public static final float MAX_DAMAGE_MULTIPLIER = (1f + MAX_STACKS * DAMAGE_PER_STACK) * RAGE_FACTOR;

    private int damageStacks;
    private int speedStacks;
    private int hasteStacks;
    private float shield;
    private float rageTime;
    private float swiftTime;
    private float remoteDamage = -1f; // set on the host for the joined player's hero: their multiplier, as they sent it

    public void update(float deltaSeconds) {
        rageTime = Math.max(0f, rageTime - deltaSeconds);
        swiftTime = Math.max(0f, swiftTime - deltaSeconds);
    }

    /** Whether picking this up would do anything. (The medkit is Hero's: it depends on health.) */
    public boolean canUse(Powerup powerup) {
        switch (powerup) {
            case SHIELD:
                return shield < MAX_SHIELD;
            case DAMAGE_UP:
                return damageStacks < MAX_STACKS;
            case SPEED_UP:
                return speedStacks < MAX_STACKS;
            case HASTE_UP:
                return hasteStacks < MAX_STACKS;
            default:
                return true;
        }
    }

    public void apply(Powerup powerup) {
        if (!canUse(powerup)) return;
        switch (powerup) {
            case SHIELD:
                shield = Math.min(MAX_SHIELD, shield + SHIELD_AMOUNT);
                break;
            case DAMAGE_UP:
                damageStacks++;
                break;
            case SPEED_UP:
                speedStacks++;
                break;
            case HASTE_UP:
                hasteStacks++;
                break;
            case RAGE_POTION:
                rageTime = POTION_TIME;
                break;
            case SWIFT_POTION:
                swiftTime = POTION_TIME;
                break;
            default:
                break;
        }
    }

    /** The shield takes what it can of a hit; returns the damage left over for health. */
    public float absorb(float damage) {
        float soaked = Math.min(shield, damage);
        shield -= soaked;
        return damage - soaked;
    }

    public void reset() {
        damageStacks = speedStacks = hasteStacks = 0;
        shield = rageTime = swiftTime = 0f;
        remoteDamage = -1f;
    }

    public float damageMultiplier() {
        if (remoteDamage > 0f) return remoteDamage;
        return (1f + damageStacks * DAMAGE_PER_STACK) * (rageTime > 0f ? RAGE_FACTOR : 1f);
    }

    public float speedMultiplier() {
        return (1f + speedStacks * SPEED_PER_STACK) * (swiftTime > 0f ? SWIFT_FACTOR : 1f);
    }

    /** How fast the attack cooldown runs: 1 normally. */
    public float attackRateMultiplier() {
        return 1f + hasteStacks * HASTE_PER_STACK;
    }

    public static boolean isValid(PlayerState state) {
        return state.damageMultiplier >= 1f && state.damageMultiplier <= MAX_DAMAGE_MULTIPLIER + 0.001f
                && state.damageStacks >= 0 && state.damageStacks <= MAX_STACKS
                && state.speedStacks >= 0 && state.speedStacks <= MAX_STACKS
                && state.hasteStacks >= 0 && state.hasteStacks <= MAX_STACKS
                && state.shield >= 0f && state.shield <= MAX_SHIELD;
    }

    public void applyRemoteState(PlayerState state) {
        remoteDamage = state.damageMultiplier;
        damageStacks = state.damageStacks;
        speedStacks = state.speedStacks;
        hasteStacks = state.hasteStacks;
        shield = state.shield;
    }

    public int getDamageStacks() { return damageStacks; }
    public int getSpeedStacks() { return speedStacks; }
    public int getHasteStacks() { return hasteStacks; }
    public float getShield() { return shield; }
    public float getRageTime() { return rageTime; }
    public float getSwiftTime() { return swiftTime; }
}
