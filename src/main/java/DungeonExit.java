import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.math.GridPoint2;

/**
 * Dungeon exit. Stays sealed until the last boss is destroyed and every gate
 * is open then it lights up, and once every hero in the party is standing on its doorstep the
 * screen fades and the run is over.
 *
 * Every computer works this out for itself from what it sees. The gates and bosses come from the
 * host, so the exit opens for everyone at about the same time.
 */
public class DungeonExit {
    private static final float LEAVE_TIME = 1.2f; // seconds the screen takes to fade out once the party is all at the exit
    private static final Color LIGHT = new Color(0xc6d8dcff); // the pale light at the far end of the exit (as on VictoryScreen)
    private final Color fadeColor = new Color();

    private final TileMap tileMap;
    private final BossRoster bosses;
    private float runTime; // seconds since the run started
    private float leaving = -1f; // seconds since the whole party reached the exit, or -1 while it hasn't
    private int heroesAtExit;
    private int heroCount;

    public DungeonExit(TileMap tileMap, BossRoster bosses) {
        this.tileMap = tileMap;
        this.bosses = bosses;
    }

    /** Count the local player and each connected teammate at the door. */
    public void update(float deltaSeconds, Hero player, Hero[] remoteHeroes) {
        if (leaving < 0f) runTime += deltaSeconds;
        if (!tileMap.isExitOpen() && isCleared()) tileMap.openExit();
        heroCount = 1;
        boolean open = tileMap.isExitOpen();
        heroesAtExit = open && isAtDoorstep(player) ? 1 : 0;
        for (Hero other : remoteHeroes) {
            if (other == null) continue;
            heroCount++;
            if (open && isAtDoorstep(other)) heroesAtExit++;
        }
        // once the whole party is in, they are on their way out: stepping back does not stop it
        if (leaving < 0f && heroesAtExit == heroCount) leaving = 0f;
        if (leaving >= 0f) leaving += deltaSeconds;
    }

    /** Whether the party has gone through the exit and the run is over. */
    public boolean isLeft() {
        return leaving >= LEAVE_TIME;
    }

    /** How far the screen has faded into the exit's light, from 0 to 1. */
    public float getFade() {
        return leaving < 0f ? 0f : Math.min(1f, leaving / LEAVE_TIME);
    }

    /** The exit's light, as see-through as the fade is far from done: drawn over the whole view. */
    public Color getFadeColor() {
        return fadeColor.set(LIGHT.r, LIGHT.g, LIGHT.b, getFade());
    }

    /** Seconds from the start of the run until the party reached the exit. */
    public float getRunTime() {
        return runTime;
    }

    /** What the stage panel says once the exit is open, or null before then. */
    public String getLabel() {
        if (!tileMap.isExitOpen()) return null;
        if (heroCount > 1) return "AT EXIT " + heroesAtExit + "/" + heroCount;
        return "EXIT OPEN";
    }

    /** Every boss destroyed and every gate open. */
    private boolean isCleared() {
        if (tileMap.getExit() == null || bosses.getBossCount() > 0) return false;
        for (GridPoint2 gate : tileMap.getGates()) {
            if (!tileMap.isGateUnlocked(gate)) return false;
        }
        return true;
    }

    /** Whether the hero is standing in the floor tiles right in front of the exit. */
    private boolean isAtDoorstep(Hero hero) {
        GridPoint2 exit = tileMap.getExit();
        float left = exit.x * TileMap.TILE_SIZE;
        float right = left + 2 * TileMap.TILE_SIZE;
        return TileMap.rowAt(hero.getY()) == exit.y - 1 && hero.getX() >= left && hero.getX() < right;
    }
}
