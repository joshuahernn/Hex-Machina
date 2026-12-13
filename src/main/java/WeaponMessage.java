/**
 * How players share weapons on the floor. The host keeps the
 * only real list, and sends it in every EnemyWorldState. A joined player asks for changes to it.
 * A weapon is only theirs once the host gives it, so two players can't pick up the same one.
 */
public class WeaponMessage {
    public enum Kind {
        DROP, // joined player to host: put this weapon on the floor
        TAKE, // joined player to host: may I have the weapon with this id?
        GIVE // host to joined player: yes, it is off the floor and in your hand
    }

    public Kind kind;
    public int id; // TAKE
    public Weapon weapon; // DROP and GIVE
    public float x, y, rotation; // DROP

    public static WeaponMessage drop(Weapon weapon, float x, float y, float rotation) {
        WeaponMessage message = new WeaponMessage();
        message.kind = Kind.DROP;
        message.weapon = weapon;
        message.x = x;
        message.y = y;
        message.rotation = rotation;
        return message;
    }

    public static WeaponMessage take(int id) {
        WeaponMessage message = new WeaponMessage();
        message.kind = Kind.TAKE;
        message.id = id;
        return message;
    }

    public static WeaponMessage give(Weapon weapon) {
        WeaponMessage message = new WeaponMessage();
        message.kind = Kind.GIVE;
        message.weapon = weapon;
        return message;
    }

    public boolean isValid() {
        if (kind == null || (kind != Kind.TAKE && weapon == null)) return false;
        return Float.isFinite(x) && Float.isFinite(y) && Float.isFinite(rotation);
    }

    /** Whether the player with this number may be sent this: only the host gives, only a joined player asks. */
    public boolean isFor(int playerId) {
        if (kind == Kind.GIVE) return Networking.isClient(playerId);
        return playerId == Networking.HOST_PLAYER_ID;
    }
}
