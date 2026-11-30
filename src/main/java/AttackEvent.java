public class AttackEvent {
    public enum Kind {
        RELEASE,   // Mouse1 was released. Start the attack.
        MELEE_HIT, // The sword finished its wind-up.
        BOW_SHOT   // A tapped bow finished its quick draw.
    }

    public Kind kind;
    public boolean heavy;
    public boolean mirrored;
    // The shooter's mouse target in map pixels.
    public float targetX;
    public float targetY;
}
