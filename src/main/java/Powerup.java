import com.badlogic.gdx.graphics.Color;

/**
 * Everything a chest, a robot or a boss can leave on the floor besides a weapon. What each one
 * does is PowerStats's job (and Hero.applyPowerup for the medkit); this holds the numbers for
 * showing it and for the loot table. The icons are drawn in code (GameWorld.drawPickup) from
 * `shape` and `color`, so there is no art to add.
 */
public enum Powerup {
    MEDKIT("Medkit", "+40 health", 30, Shape.CROSS, 0xd92a2aff),
    SHIELD("Shield", "+30 shield", 20, Shape.SHIELD, 0x3df0ffff),
    DAMAGE_UP("Power Core", "+15% damage", 12, Shape.GEM, 0xff8a2aff),
    SPEED_UP("Speed Coil", "+8% move speed", 10, Shape.GEM, 0x5ac54fff),
    HASTE_UP("Haste Cell", "+10% attack speed", 10, Shape.GEM, 0xffc247ff),
    RAGE_POTION("Rage Potion", "x1.5 damage, 15s", 9, Shape.FLASK, 0xff5a4aff),
    SWIFT_POTION("Swift Potion", "x1.35 speed, 15s", 9, Shape.FLASK, 0x9cff7aff);

    /** An icon is these widths from the top down, each row ICON_ROW pixels tall. Even widths keep it on the pixel grid. */
    public enum Shape {
        CROSS(8, 8, 8, 8, 8),
        SHIELD(8, 8, 8, 6, 4, 2),
        GEM(2, 6, 8, 6, 2),
        FLASK(4, 4, 8, 8, 8, 6);

        public final int[] rows;

        Shape(int... rows) {
            this.rows = rows;
        }
    }

    public final String displayName;
    public final String description;
    public final int weight; // how often a chest picks it, against the others
    public final Shape shape;
    public final Color color;

    Powerup(String displayName, String description, int weight, Shape shape, int rgba) {
        this.displayName = displayName;
        this.description = description;
        this.weight = weight;
        this.shape = shape;
        this.color = new Color(rgba);
    }
}
