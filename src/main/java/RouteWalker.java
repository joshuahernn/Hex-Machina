import com.badlogic.gdx.math.GridPoint2;

import java.util.ArrayList;
import java.util.HashMap;

/**
 * Something that finds its way over the tiles with Pathfinder (a robot or boss), as the paths
 * cheat sees it.
 */
public interface RouteWalker {
    /** The tiles it means to walk through, from where it is to the end. Empty if it is not following a route. */
    ArrayList<GridPoint2> getPath();

    /** Step costs (from the tile it searched from) of every tile its latest route search reached. */
    HashMap<GridPoint2, Integer> getSearchCosts();

    /** When it last searched for a route, in System.nanoTime(). */
    long getSearchTime();
}
