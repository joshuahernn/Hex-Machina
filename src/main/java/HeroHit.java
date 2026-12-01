/** A robot hit resolved by the host, including the direction of the attacker at impact. */
public class HeroHit {
    public float damage;
    public float direction;
    public boolean blocked;

    public boolean isValid() {
        return Float.isFinite(damage) && damage > 0f && Float.isFinite(direction);
    }
}
