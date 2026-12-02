import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.MathUtils;

/**
 * The floor the robots can see, drawn as a faint tint so a hero can tell where it is safe to
 * walk. Each robot sees a cone ahead of it plus a small circle round it, both cut off by walls.
 *
 * Like Rebound's VisionCone it is also built from rays: each one walks outward from a robot until
 * it reaches a wall or the end of its range. But instead of triangles the rays mark small squares
 * of one grid laid over the whole map. Every robot marks the same grid, so where two zones overlap
 * the floor is tinted once, not twice. This prevents a room full of robots from turning into a bright blur.
 * The squares are drawn a map row at a time, so the tint goes under the walls and characters of each row
 * like everything else on the floor.
 */
public class DetectionZone {
    private static final int CELL = 8; // The zones are made of squares this many map pixels across.
    private static final int CELLS_PER_TILE = TileMap.TILE_SIZE / CELL;
    private static final float RAY_STEP = 4f; // A ray is checked against walls every this many pixels.
    private static final float CONE_RAY_SPACING = 2f; // Degrees between a cone's rays: close enough to leave no gaps at its far end.
    private static final float CIRCLE_RAY_SPACING = 6f;
    // what a square of the grid holds
    private static final byte UNSEEN = 0;
    private static final byte WATCHED = 1; // a calm robot can see it
    private static final byte NOTICED = 2; // a robot that is noticing someone can see it
    private static final Color WATCHED_COLOR = new Color(0.72f, 0.82f, 1f, 0.07f);
    private static final Color NOTICED_COLOR = new Color(1f, 0.76f, 0.28f, 0.15f);

    private final TileMap tileMap;
    private final byte[][] cells; // [row][column], counted in squares from the map's bottom-left corner

    public DetectionZone(TileMap tileMap) {
        this.tileMap = tileMap;
        cells = new byte[tileMap.getRows() * CELLS_PER_TILE][tileMap.getCols() * CELLS_PER_TILE];
    }

    /** Forgets every zone. Call once a frame, before adding the robots' zones again. */
    public void clear() {
        for (byte[] row : cells) java.util.Arrays.fill(row, UNSEEN);
    }

    /**
     * Adds the zone of a robot standing at (x, y) and looking toward lookAngle degrees.
     * noticing zones are drawn stronger, and win where they overlap a calm robot's.
     */
    public void add(float x, float y, float lookAngle, boolean noticing) {
        byte mark = noticing ? NOTICED : WATCHED;
        for (float angle = -EnemyAI.VISION_ANGLE / 2f; angle <= EnemyAI.VISION_ANGLE / 2f; angle += CONE_RAY_SPACING) {
            castRay(x, y, lookAngle + angle, EnemyAI.VISION_RANGE, mark);
        }
        for (float angle = 0f; angle < 360f; angle += CIRCLE_RAY_SPACING) {
            castRay(x, y, angle, EnemyAI.NEAR_RANGE, mark);
        }
    }

    /** Marks every square a ray crosses, from the robot outward, until it meets a wall or runs out. */
    private void castRay(float x, float y, float angle, float range, byte mark) {
        float directionX = MathUtils.cosDeg(angle);
        float directionY = MathUtils.sinDeg(angle);
        for (float distance = 0f; distance <= range; distance += RAY_STEP) {
            float pointX = x + directionX * distance;
            float pointY = y + directionY * distance;
            if (tileMap.isWall(MathUtils.floor(pointX / TileMap.TILE_SIZE), MathUtils.floor(pointY / TileMap.TILE_SIZE))) return;
            int col = MathUtils.floor(pointX / CELL);
            int row = MathUtils.floor(pointY / CELL);
            if (cells[row][col] < mark) cells[row][col] = mark;
        }
    }

    /** Draws the zones in one row of the map. pixel is simply a 1x1 white texture. */
    public void drawRow(SpriteBatch batch, Texture pixel, int mapRow) {
        if (mapRow < 0 || mapRow >= tileMap.getRows()) return;
        for (int row = mapRow * CELLS_PER_TILE; row < (mapRow + 1) * CELLS_PER_TILE; row++) {
            byte[] line = cells[row];
            // each unbroken run of squares of one kind is drawn as one bar
            int start = 0;
            for (int col = 1; col <= line.length; col++) {
                if (col < line.length && line[col] == line[start]) continue;
                if (line[start] != UNSEEN) {
                    batch.setColor(line[start] == NOTICED ? NOTICED_COLOR : WATCHED_COLOR);
                    batch.draw(pixel, start * CELL, row * CELL, (col - start) * CELL, CELL);
                }
                start = col;
            }
        }
        batch.setColor(Color.WHITE);
    }
}
