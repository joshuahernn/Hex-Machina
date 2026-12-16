/**
 * The messages players send about chests and powerups. The host owns the chests
 * and the floor. A joined player asks it to open a chest; the host hands them any powerup they
 * walk over (it sees where they are), and their own game applies it.
 */
public class LootMessage {
    public enum Kind {
        OPEN, // joined player to host: open the chest with this id (row * map width + column)
        GIVE  // host to joined player: you picked this powerup up
    }

    public Kind kind;
    public int id; // OPEN
    public Powerup powerup; // GIVE

    public static LootMessage open(int chestId) {
        LootMessage message = new LootMessage();
        message.kind = Kind.OPEN;
        message.id = chestId;
        return message;
    }

    public static LootMessage give(Powerup powerup) {
        LootMessage message = new LootMessage();
        message.kind = Kind.GIVE;
        message.powerup = powerup;
        return message;
    }

    public boolean isValid() {
        if (kind == null) return false;
        return kind == Kind.OPEN ? id >= 0 : powerup != null;
    }

    /** Only the host gives, and only a joined player asks. */
    public boolean isFor(int playerId) {
        if (kind == Kind.GIVE) return Networking.isClient(playerId);
        return playerId == Networking.HOST_PLAYER_ID;
    }
}
