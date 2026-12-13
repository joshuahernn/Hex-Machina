import com.badlogic.gdx.math.GridPoint2;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.function.Predicate;

/**
 * Finds the shortest route between two tiles with a breadth-first search, moving
 * up/down/left/right and only through tiles that are "walkable".
 */
public class Pathfinder {
    private static final int[][] NEIGHBOR_OFFSETS = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};

    /**
     * The route from one tile to another, including both ends. Empty if either
     * end isn't walkable or there is no route.
     */
    public static ArrayList<GridPoint2> findPath(GridPoint2 from, GridPoint2 to, Predicate<GridPoint2> walkable) {
        return findPath(from, to, walkable, new HashMap<>());
    }

    /**
     * Same as findPath(from, to, walkable), also filling costs with the step count from "from"
     * of every tile the search reached.
     */
    public static ArrayList<GridPoint2> findPath(GridPoint2 from, GridPoint2 to, Predicate<GridPoint2> walkable,
                                                 HashMap<GridPoint2, Integer> costs) {
        ArrayList<GridPoint2> path = new ArrayList<>();
        costs.clear();
        if (!walkable.test(from) || !walkable.test(to)) return path;

        HashMap<GridPoint2, GridPoint2> cameFrom = new HashMap<>();
        ArrayDeque<GridPoint2> frontier = new ArrayDeque<>();
        cameFrom.put(from, from);
        costs.put(from, 0);
        frontier.add(from);
        while (!frontier.isEmpty() && !cameFrom.containsKey(to)) {
            GridPoint2 current = frontier.poll();
            for (int[] offset : NEIGHBOR_OFFSETS) {
                GridPoint2 neighbor = new GridPoint2(current.x + offset[0], current.y + offset[1]);
                if (!cameFrom.containsKey(neighbor) && walkable.test(neighbor)) {
                    cameFrom.put(neighbor, current);
                    costs.put(neighbor, costs.get(current) + 1);
                    frontier.add(neighbor);
                }
            }
        }
        if (!cameFrom.containsKey(to)) return path;

        GridPoint2 step = to;
        while (!step.equals(from)) {
            path.add(step);
            step = cameFrom.get(step);
        }
        path.add(from);
        Collections.reverse(path);
        return path;
    }

    /**
     * Every walkable tile that can be reached.
     * Used for the area a robot patrols round its spawn.
     */
    public static ArrayList<GridPoint2> tilesWithin(GridPoint2 from, int steps, Predicate<GridPoint2> walkable) {
        ArrayList<GridPoint2> reached = new ArrayList<>();
        if (!walkable.test(from)) return reached;
        HashMap<GridPoint2, Integer> distance = new HashMap<>();
        ArrayDeque<GridPoint2> frontier = new ArrayDeque<>();
        distance.put(from, 0);
        frontier.add(from);
        while (!frontier.isEmpty()) {
            GridPoint2 current = frontier.poll();
            reached.add(current);
            if (distance.get(current) == steps) continue;
            for (int[] offset : NEIGHBOR_OFFSETS) {
                GridPoint2 neighbor = new GridPoint2(current.x + offset[0], current.y + offset[1]);
                if (!distance.containsKey(neighbor) && walkable.test(neighbor)) {
                    distance.put(neighbor, distance.get(current) + 1);
                    frontier.add(neighbor);
                }
            }
        }
        return reached;
    }
}
