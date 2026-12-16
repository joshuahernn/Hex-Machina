import com.badlogic.gdx.math.MathUtils;

import java.util.ArrayList;

/**
 * What chests, robots and bosses drop. Only the host rolls: the result goes on the floor and
 * reaches everyone else in the host's updates. Every number to tune is at the top.
 */
public final class LootTable {
    /** One thing that lands on the floor: a weapon or a powerup. */
    public static final class Drop {
        public final Weapon weapon;
        public final Powerup powerup;

        private Drop(Weapon weapon, Powerup powerup) {
            this.weapon = weapon;
            this.powerup = powerup;
        }
    }

    private static final float CHEST_WEAPON_CHANCE = 0.4f; // otherwise the chest's main item is a powerup
    private static final float CHEST_BONUS_CHANCE = 0.3f; // and this often there is a second powerup
    private static final float TIER_3_EARLY = 0.15f; // a chest at the bottom of the map holds a machina weapon this often,
    private static final float TIER_3_LATE = 0.6f; // and one at the top this often. Otherwise it is a hex weapon.
    // what a robot leaves: first a roll for whether it drops anything, by kind, then a roll for what
    private static final float LANCER_DROP_CHANCE = 0.12f;
    private static final float GUNNER_DROP_CHANCE = 0.16f;
    private static final float CASTER_DROP_CHANCE = 0.20f; // the frailest, so the best odds
    // the shares of those drops, in order; whatever is left over is a medkit
    private static final float ROBOT_UPGRADE_SHARE = 0.10f; // rare: a permanent upgrade (damage, speed or attack speed)
    private static final float ROBOT_POTION_SHARE = 0.20f;
    private static final float ROBOT_SHIELD_SHARE = 0.25f;
    private static final Powerup[] UPGRADES = {Powerup.DAMAGE_UP, Powerup.SPEED_UP, Powerup.HASTE_UP};

    private LootTable() {
    }

    /** progress is 0 at the bottom of the map, where the party starts, and 1 at the top. */
    public static ArrayList<Drop> chest(float progress) {
        ArrayList<Drop> drops = new ArrayList<>();
        if (MathUtils.random() < CHEST_WEAPON_CHANCE) drops.add(new Drop(weapon(progress), null));
        else drops.add(new Drop(null, powerup()));
        if (MathUtils.random() < CHEST_BONUS_CHANCE) drops.add(new Drop(null, powerup()));
        return drops;
    }

    /** What a robot drops after a surviving hit, or null for nothing. */
    public static Drop robot(EnemyType type) {
        float chance = switch (type) {
            case GUNNER -> GUNNER_DROP_CHANCE;
            case CASTER -> CASTER_DROP_CHANCE;
            default -> LANCER_DROP_CHANCE;
        };
        if (MathUtils.random() >= chance) return null;
        float roll = MathUtils.random();
        if (roll < ROBOT_UPGRADE_SHARE) return new Drop(null, UPGRADES[MathUtils.random(UPGRADES.length - 1)]);
        roll -= ROBOT_UPGRADE_SHARE;
        if (roll < ROBOT_POTION_SHARE) return new Drop(null, MathUtils.randomBoolean() ? Powerup.RAGE_POTION : Powerup.SWIFT_POTION);
        roll -= ROBOT_POTION_SHARE;
        if (roll < ROBOT_SHIELD_SHARE) return new Drop(null, Powerup.SHIELD);
        return new Drop(null, Powerup.MEDKIT);
    }

    /** A boss always leaves an upgrade, a shield and a medkit. */
    public static ArrayList<Drop> boss() {
        ArrayList<Drop> drops = new ArrayList<>();
        drops.add(new Drop(null, UPGRADES[MathUtils.random(UPGRADES.length - 1)]));
        drops.add(new Drop(null, Powerup.SHIELD));
        drops.add(new Drop(null, Powerup.MEDKIT));
        return drops;
    }

    private static Weapon weapon(float progress) {
        float machina = MathUtils.lerp(TIER_3_EARLY, TIER_3_LATE, MathUtils.clamp(progress, 0f, 1f));
        int tier = MathUtils.random() < machina ? 3 : 2;
        ArrayList<Weapon> candidates = new ArrayList<>();
        for (Weapon weapon : Weapon.values()) {
            if (weapon.tier == tier) candidates.add(weapon);
        }
        return candidates.get(MathUtils.random(candidates.size() - 1));
    }

    private static Powerup powerup() {
        int total = 0;
        for (Powerup powerup : Powerup.values()) total += powerup.weight;
        int roll = MathUtils.random(total - 1);
        for (Powerup powerup : Powerup.values()) {
            roll -= powerup.weight;
            if (roll < 0) return powerup;
        }
        return Powerup.MEDKIT;
    }
}
