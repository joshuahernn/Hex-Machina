import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.GridPoint2;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.FloatArray;
import com.badlogic.gdx.utils.IntSet;

import java.util.ArrayList;

/**
 * 2D level layout loaded from a text file, one character per tile. The map can be any size.
 *
 * The first line of the file is the top row of the map. Row 0 is the bottom row, so tile
 * (col, row) covers x col * TILE_SIZE and y row * TILE_SIZE upward.
 *
 * Walls are taller than a tile: each wall piece is WALL_PIECE_HEIGHT tall and is drawn
 * WALL_LIFT above its tile, so its stone top overlaps the row behind it and its brick face
 * hangs into the row in front. Rows are therefore drawn back to front (top of the screen
 * first), with everything standing in a row drawn right after that row's walls.
 *
 * The brick face is as tall as a hero. This means a wall's top covers the whole floor tile behind it.
 * Whatever is on that tile (a hero, a robot, a shot in flight, a dropped weapon) can be
 * reported with revealBehind: a round window of the wall then turns see-through over it and
 * follows it for as long as it is there, so nothing is lost behind a wall.
 */
public class TileMap {
    public static final int TILE_SIZE = 32;

    public static final char WALL = '#';
    public static final char TORCH_WALL = 'T';
    public static final char FLOOR = '.';
    public static final char PLAYER_SPAWN = 'P';
    public static final char ARENA = 'A'; // Entering this floor saves the room as a checkpoint.
    public static final char RESPAWN = 'R'; // Arena spawn slots in player order, left to right.
    public static final char BARREL = 'B';
    public static final char CRATE = 'K';
    public static final char CHEST = 'C';
    public static final char ENEMY_SPAWN = 'E';
    public static final char BOSS_SPAWN = 'M';
    public static final char GATE = 'G';
    public static final char EXIT = 'X';

    public static final int WALL_PIECE_HEIGHT = 80;
    public static final int WALL_LIFT = 32;
    private static final int WALL_TOP_DEPTH = 24; // How much of a wall piece is the stone top. The rest is brick face.
    private static final int WALL_BASE = 8; // The brick face comes down this far below the bottom of the wall's tile.
    // A wall with something behind it has a window over that thing. The wall is at its most see-through at the very middle of the window and fades back gradually
    // to solid at the window's edge, which is REVEAL_EDGE beyond the size of the object. The window is drawn in squares REVEAL_CELL across, (small enough for the fade to look smooth).
    private static final float REVEALED_ALPHA = 0.42f; // Never fully clear so the thing reads as under the wall, not in front of it.
    private static final float REVEAL_EDGE = 18f;
    private static final int REVEAL_CELL = 2;
    private static final int WINDOW_VALUES = 5; // What is kept for each window: the x and y of its middle, how solid the wall stays there, and how far it reaches sideways and up and down.
    private static final float PROP_WINDOW_HEIGHT = 14f; // The window over a prop: how high above the bottom of its tile its middle is,
    private static final float PROP_WINDOW_RADIUS = 18f; // and the size of the prop.
    private static final int TORCH_RAISE = 8; // A torch hangs this far above the foot of its wall face.
    private static final int WALL_SHEET_COLUMNS = 9;
    private static final int WALL_SHEET_ROWS = 4;
    private static final int CRACKED_FLOOR_ONE_IN = 8;
    private static final float TORCH_GLOW_Y = 19f; // flame height above the bottom of the torch's tile
    private static final float EDGE_EPSILON = 0.001f;
    private static final float GATE_OPEN_TIME = 1.6f; // Seconds an unlocked gate takes to rise.
    private static final float GATE_UNLATCH = 0.25f; // The share of that it spends shuddering in place before it starts to move.
    private static final int GATE_TEETH = 7; // How much of a raised gate still hangs below the lintel: the points along its foot.
    private static final float GATE_SHAKE = 2.5f; // How hard a gate shakes the view as it comes unlatched and as it stops, in map pixels.
    // A door (gate or exit) fills the wall face it stands in from the floor to the wall line.
    private static final int DOOR_HEIGHT = 48;
    private static final int DOOR_JAMB = 4; // The stone at each side of a door's opening: a gate's leaves hang inside it.
    private static final int GATE_TOP_ROWS = WALL_TOP_DEPTH + DOOR_JAMB; // How much of the wall piece stays over an open doorway: its stone top and a lintel.
    // A prop blocks only the part of its tile its drawing stands on: the empty strips at its
    // sides and in front of it can be walked through. It blocks all the way to the back of
    // its tile, because a character there would be drawn on top of it.
    private static final float PROP_SIDE_GAP = 6f;
    private static final float CHEST_SIDE_GAP = 5f; // a chest is a little wider than a barrel or crate
    private static final float PROP_FRONT_GAP = 2f;
    private static final Color CHEST_SPENT = new Color(0.45f, 0.45f, 0.5f, 1f);
    private static final Color EXIT_SEALED = new Color(0.3f, 0.32f, 0.38f, 1f); // the exit's light is out until the last boss falls
    private static final float EXIT_LIGHT_TIME = 1.5f; // seconds the exit takes to light up once it opens
    private final Color exitTint = new Color();

    /** Draws whatever stands in one row of the map (players, enemies). */
    public interface RowDrawer {
        void drawRow(int row);
    }

    private char[][] tiles;
    private int cols;
    private int rows;
    private final ArrayList<GridPoint2> playerSpawns = new ArrayList<>();
    private final ArrayList<ArrayList<GridPoint2>> checkpointSpawns = new ArrayList<>();
    private int[][] checkpoints;
    private final ArrayList<GridPoint2> enemySpawns = new ArrayList<>();
    private final ArrayList<GridPoint2> bossSpawns = new ArrayList<>();
    // left tile of each two-tile-wide gate, in the order the party reaches them (bottom of the map first)
    private final ArrayList<GridPoint2> gates = new ArrayList<>();
    private GridPoint2 exit; // the left tile of the dungeon exit, or null if the map has none
    private float exitLit = -1f; // seconds since the exit opened and began to light up, or -1 while it is sealed
    private boolean[][] revealWanted; // a wall tile that a window reported since the last draw reaches
    private final FloatArray windows = new FloatArray(); // the windows reported since the last draw, WINDOW_VALUES numbers each
    private final FloatArray nearWindows = new FloatArray(); // the ones that reach the wall tile being drawn
    private boolean[][] gateOpen; // unlocked: its doors are swinging open, or have
    private float[][] gateSlide; // seconds it has been rising; it can be walked through after GATE_OPEN_TIME

    private final Texture floorTexture;
    private final Texture crackedFloorTexture;
    private final Texture wallsTexture;
    private final Texture barrelTexture;
    private final Texture crateTexture;
    private final Texture chestTexture;
    private final Texture openChestTexture;
    private final ArrayList<GridPoint2> chests = new ArrayList<>();
    private final IntSet openedChests = new IntSet();
    private boolean hasChestSnapshot;
    private final Texture torchTexture;
    private final Texture torchGlowTexture;
    private final Texture gateTexture;
    private final Texture exitTexture;
    private final TextureRegion[] gateFrames = new TextureRegion[2]; // the stone frame with a dark opening: left half, right half
    private final TextureRegion[] gateBars = new TextureRegion[2]; // the iron gate that closes each half
    private final TextureRegion[] exitHalves = new TextureRegion[2];
    private final TextureRegion torchGlow; // the glow, cut off at the top of the torch's wall face
    private final TextureRegion[][] wallPieces; // [row in the sheet][column in the sheet]

    public TileMap(String mapFile) {
        floorTexture = new Texture(Gdx.files.internal("tiles/floor.png"));
        crackedFloorTexture = new Texture(Gdx.files.internal("tiles/floor_cracked.png"));
        wallsTexture = new Texture(Gdx.files.internal("tiles/walls.png"));
        barrelTexture = new Texture(Gdx.files.internal("objects/barrel.png"));
        crateTexture = new Texture(Gdx.files.internal("objects/crate.png"));
        chestTexture = new Texture(Gdx.files.internal("objects/chest_closed.png"));
        openChestTexture = Gdx.files.internal("objects/chest_open.png").exists()
                ? new Texture(Gdx.files.internal("objects/chest_open.png")) : null;
        torchTexture = new Texture(Gdx.files.internal("objects/torch.png"));
        torchGlowTexture = new Texture(Gdx.files.internal("objects/torch_glow.png"));
        // The light must not reach the top of the wall the torch hangs on, or the floor behind
        // it, so only the part of the glow below the top edge of the brick face is kept.
        int glowRadius = torchGlowTexture.getHeight() / 2;
        int hiddenRows = glowRadius - (int) (TILE_SIZE + WALL_LIFT - WALL_TOP_DEPTH - TORCH_GLOW_Y);
        torchGlow = new TextureRegion(torchGlowTexture, 0, hiddenRows,
                torchGlowTexture.getWidth(), torchGlowTexture.getHeight() - hiddenRows);

        gateTexture = new Texture(Gdx.files.internal("tiles/gate.png"));
        exitTexture = new Texture(Gdx.files.internal("tiles/exit.png"));
        for (int half = 0; half < 2; half++) {
            // gate.png holds the frame, and under it the gate itself on nothing
            gateFrames[half] = new TextureRegion(gateTexture, half * TILE_SIZE, 0, TILE_SIZE, DOOR_HEIGHT);
            gateBars[half] = new TextureRegion(gateTexture, half * TILE_SIZE, DOOR_HEIGHT, TILE_SIZE, DOOR_HEIGHT);
            exitHalves[half] = new TextureRegion(exitTexture, half * TILE_SIZE, 0, TILE_SIZE, DOOR_HEIGHT);
        }

        wallPieces = new TextureRegion[WALL_SHEET_ROWS][WALL_SHEET_COLUMNS];
        for (int sheetRow = 0; sheetRow < WALL_SHEET_ROWS; sheetRow++) {
            for (int sheetColumn = 0; sheetColumn < WALL_SHEET_COLUMNS; sheetColumn++) {
                wallPieces[sheetRow][sheetColumn] = new TextureRegion(wallsTexture,
                        sheetColumn * TILE_SIZE, sheetRow * WALL_PIECE_HEIGHT, TILE_SIZE, WALL_PIECE_HEIGHT);
            }
        }
        load(mapFile);
    }

    private void load(String mapFile) {
        ArrayList<String> lines = new ArrayList<>();
        for (String line : Gdx.files.internal(mapFile).readString().split("\\r?\\n")) {
            if (!line.isEmpty()) lines.add(line);
        }
        if (lines.isEmpty()) {
            throw new IllegalArgumentException(mapFile + ": the map is empty");
        }

        rows = lines.size();
        cols = lines.get(0).length();
        tiles = new char[rows][cols];
        checkpoints = new int[rows][cols];
        gateOpen = new boolean[rows][cols];
        gateSlide = new float[rows][cols];
        revealWanted = new boolean[rows][cols];
        for (int i = 0; i < rows; i++) {
            String line = lines.get(i);
            if (line.length() != cols) {
                throw new IllegalArgumentException(mapFile + ": line " + (i + 1) + " has " + line.length() + " tiles, expected " + cols);
            }
            int row = rows - 1 - i;
            for (int col = 0; col < cols; col++) {
                char c = line.charAt(col);
                switch (c) {
                    case WALL:
                    case TORCH_WALL:
                    case FLOOR:
                    case ARENA:
                    case RESPAWN:
                    case BARREL:
                    case CRATE:
                    case CHEST:
                    case GATE:
                    case EXIT:
                        tiles[row][col] = c;
                        break;
                    case ENEMY_SPAWN:
                        enemySpawns.add(new GridPoint2(col, row));
                        tiles[row][col] = FLOOR;
                        break;
                    case BOSS_SPAWN:
                        bossSpawns.add(new GridPoint2(col, row));
                        tiles[row][col] = ARENA;
                        break;
                    case PLAYER_SPAWN:
                        playerSpawns.add(new GridPoint2(col, row));
                        tiles[row][col] = FLOOR;
                        break;
                    default:
                        throw new IllegalArgumentException(mapFile + ": unknown tile '" + c + "' on line " + (i + 1) + ", column " + (col + 1));
                }
            }
        }
        if (playerSpawns.isEmpty()) {
            throw new IllegalArgumentException(mapFile + ": missing player spawn '" + PLAYER_SPAWN + "'");
        }
        // The bottom-up scan reaches each arena before its gate. Zero means no checkpoint.
        for (int row = 0; row < rows; row++) {
            for (int col = 0; col < cols; col++) {
                char tile = tiles[row][col];
                if (tile == CHEST) chests.add(new GridPoint2(col, row));
                if (tile == ARENA || tile == RESPAWN) {
                    int stage = gates.size();
                    while (checkpointSpawns.size() <= stage) checkpointSpawns.add(new ArrayList<>());
                    if (tile == RESPAWN) checkpointSpawns.get(stage).add(new GridPoint2(col, row));
                    checkpoints[row][col] = stage + 1;
                    tiles[row][col] = FLOOR;
                }
                if ((tile == TORCH_WALL || tile == GATE || tile == EXIT) && isWall(col, row - 1)) {
                    throw new IllegalArgumentException(mapFile + ": '" + tile + "' on line " + (rows - row)
                            + ", column " + (col + 1) + " needs floor below it, because it is drawn on a wall face");
                }
                if ((tile == GATE || tile == EXIT) && !isDoorTile(tile, col - 1, row) && !isDoorTile(tile, col + 1, row)) {
                    throw new IllegalArgumentException(mapFile + ": '" + tile + "' must be 2 tiles wide (line "
                            + (rows - row) + ", column " + (col + 1) + ")");
                }
                if (tile == GATE && !isDoorTile(GATE, col - 1, row)) gates.add(new GridPoint2(col, row));
                if (tile == EXIT && !isDoorTile(EXIT, col - 1, row)) exit = new GridPoint2(col, row);
            }
        }
    }

    public int getCols() {
        return cols;
    }

    public int getRows() {
        return rows;
    }

    public float getWidth() {
        return cols * TILE_SIZE;
    }

    public float getHeight() {
        return rows * TILE_SIZE;
    }

    public ArrayList<GridPoint2> getPlayerSpawns() {
        return playerSpawns;
    }

    public int checkpointAt(float x, float y) {
        int col = (int) Math.floor(x / TILE_SIZE);
        int row = rowAt(y);
        if (col < 0 || col >= cols || row < 0 || row >= rows) return 0;
        return checkpoints[row][col];
    }

    public GridPoint2 checkpointSpawn(int checkpoint, int playerIndex) {
        if (checkpoint < 1 || checkpoint > checkpointSpawns.size()) return null;
        ArrayList<GridPoint2> spawns = checkpointSpawns.get(checkpoint - 1);
        if (spawns.isEmpty()) return null;
        return spawns.get(playerIndex % spawns.size());
    }

    public ArrayList<GridPoint2> getEnemySpawns() {
        return enemySpawns;
    }

    public ArrayList<GridPoint2> getBossSpawns() {
        return bossSpawns;
    }

    /** The left tile of each gate, in the order the party reaches them. */
    public ArrayList<GridPoint2> getGates() {
        return gates;
    }

    /** The left tile of the dungeon exit, or null if the map has none. */
    public GridPoint2 getExit() {
        return exit;
    }

    public void openExit() {
        if (exit == null || exitLit >= 0f) return;
        exitLit = 0f;
        MapCamera.shakeAt((exit.x + 1) * TILE_SIZE, (exit.y + 0.5f) * TILE_SIZE, GATE_SHAKE);
    }

    public boolean isExitOpen() {
        return exitLit >= 0f;
    }

    private boolean isDoorTile(char door, int col, int row) {
        if (col < 0 || col >= cols || row < 0 || row >= rows) return false;
        return tiles[row][col] == door;
    }

    /** Whether its doors are open or on their way. */
    public boolean isGateUnlocked(GridPoint2 gate) {
        return gateOpen[gate.y][gate.x];
    }

    /**
     * Unlocks both tiles of the gate.
     */
    public void openGate(GridPoint2 gate) {
        if (isGateUnlocked(gate)) return;
        SoundCue.STONE_GATE.playAt((gate.x + 1f) * TILE_SIZE, (gate.y + 0.5f) * TILE_SIZE);
        gateOpen[gate.y][gate.x] = true;
        if (isDoorTile(GATE, gate.x + 1, gate.y)) gateOpen[gate.y][gate.x + 1] = true;
    }

    /** Opens the first gate that is still closed. Returns false if every gate is already open. */
    public boolean openNextGate() {
        for (GridPoint2 gate : gates) {
            if (!gateOpen[gate.y][gate.x]) {
                openGate(gate);
                return true;
            }
        }
        return false;
    }

    public char getTile(int col, int row) {
        return tiles[row][col];
    }

    /** Tiles outside the map count as wall. A closed gate and the exit are walls too. */
    public boolean isWall(int col, int row) {
        if (col < 0 || col >= cols || row < 0 || row >= rows) return true;
        char tile = tiles[row][col];
        if (tile == GATE) return !(gateOpen[row][col] && gateSlide[row][col] >= GATE_OPEN_TIME);
        return tile == WALL || tile == TORCH_WALL || tile == EXIT;
    }

    /** Whether the tile is a wall or holds a prop (a barrel, crate or chest). Routes go round these tiles. */
    public boolean isSolid(int col, int row) {
        if (isWall(col, row)) return true;
        char tile = tiles[row][col];
        return tile == BARREL || tile == CRATE || tile == CHEST;
    }

    /** Where a character's feet are when it stands in a tile. */
    public float standingY(int col, int row, float hitboxHeight) {
        return row * TILE_SIZE + TILE_SIZE / 2f - hitboxHeight / 2f;
    }

    /**
     * Reports something standing on the floor at (x, y). If a wall stands in front of it (to
     * its south), a round window of the wall is drawn see-through over it, clearest at the center and fading
     * gradually to solid a little beyond radius. Call every frame for as long as the thing is there.
     */
    public void revealBehind(float x, float y, float height, float radius) {
        revealBehind(x, y, height, radius, REVEALED_ALPHA);
    }

    /**
     * The same, with the wall left solid at the middle of the window. A window that
     * leaves the wall fairly solid shows the thing dimly, plainly underneath the stone.
     */
    public void revealBehind(float x, float y, float height, float radius, float solid) {
        revealBody(x, y, height, radius + REVEAL_EDGE, radius + REVEAL_EDGE, solid);
    }

    /**
     * The same for something taller than it is wide, (a character, entity, or boss).
     * The window is oval reaching `reachX` to either side of its middle and `reachY` above and below it.
     */
    public void revealBody(float x, float y, float height, float reachX, float reachY) {
        revealBody(x, y, height, reachX, reachY, REVEALED_ALPHA);
    }

    private void revealBody(float x, float y, float height, float reachX, float reachY, float solid) {
        int row = rowAt(y);
        if (row < 1 || row >= rows) return;
        int colMin = Math.max(0, (int) Math.floor((x - reachX) / TILE_SIZE));
        int colMax = Math.min(cols - 1, (int) Math.floor((x + reachX) / TILE_SIZE));
        boolean covered = false;
        for (int col = colMin; col <= colMax; col++) {
            if (isWall(col, row)) continue;
            if (isOpenGate(col, row)) {
                // in a doorway: the wall over the doorway is over it
                revealWanted[row][col] = true;
                covered = true;
            }
            if (standsAsWall(col, row - 1)) {
                revealWanted[row - 1][col] = true;
                covered = true;
            }
        }
        if (covered) windows.addAll(x, y + height, solid, reachX, reachY);
    }

    /**
     * Whether a width x height box centered on (centerX, centerY) touches a wall or a prop.
     * A wall fills its tile; a prop fills only the part of its tile it stands on.
     * Sitting exactly flush against either does not count as touching it.
     */
    public boolean overlapsSolid(float centerX, float centerY, float width, float height) {
        float left = centerX - width / 2f;
        float right = centerX + width / 2f - EDGE_EPSILON;
        float bottom = centerY - height / 2f;
        float top = centerY + height / 2f - EDGE_EPSILON;
        int colMin = (int) Math.floor(left / TILE_SIZE);
        int colMax = (int) Math.floor(right / TILE_SIZE);
        int rowMin = (int) Math.floor(bottom / TILE_SIZE);
        int rowMax = (int) Math.floor(top / TILE_SIZE);
        if (touchesOpenGate(left, right, bottom, top)) return true;
        for (int row = rowMin; row <= rowMax; row++) {
            for (int col = colMin; col <= colMax; col++) {
                if (isWall(col, row)) return true;
                if (!isSolid(col, row)) continue;
                float sideGap = tiles[row][col] == CHEST ? CHEST_SIDE_GAP : PROP_SIDE_GAP;
                if (right >= col * TILE_SIZE + sideGap && left < (col + 1) * TILE_SIZE - sideGap
                        && top >= row * TILE_SIZE + PROP_FRONT_GAP) return true;
            }
        }
        return false;
    }

    /**
     * Whether a box touches the solid parts of an open gate.
     */
    private boolean touchesOpenGate(float left, float right, float bottom, float top) {
        for (GridPoint2 gate : gates) {
            if (!isOpenGate(gate.x, gate.y)) continue;
            float gateLeft = gate.x * TILE_SIZE;
            float gateRight = gateLeft + 2 * TILE_SIZE;
            float gateBottom = gate.y * TILE_SIZE;
            if (top < gateBottom || bottom >= gateBottom + TILE_SIZE) continue;
            if (right >= gateLeft && left < gateLeft + DOOR_JAMB) return true;
            if (right >= gateRight - DOOR_JAMB && left < gateRight) return true;
        }
        return false;
    }

    /** Whether the point (x, y) is inside a wall's tile. */
    public boolean isWallAt(float x, float y) {
        return isWall((int) Math.floor(x / TILE_SIZE), rowAt(y));
    }

    /**
     * Whether a wall stops a shot that is over the floor point (x, y) and drawn flightHeight
     * above it. Props never do bc they are low enough to fly over.
     */
    public boolean stopsShot(float x, float y, float flightHeight) {
        return isWallAt(x, y) && !isDrawnOnWallTop(x, y, y + flightHeight);
    }

    /**
     * Whether something over the floor point (x, y) is drawn & hidden by a wall
     */
    public boolean isDrawnOnWallTop(float x, float y, float drawnY) {
        int col = (int) Math.floor(x / TILE_SIZE);
        int row = rowAt(y);
        if (!isWall(col, row) || isWall(col, row + 1)) return false;
        return drawnY >= row * TILE_SIZE + TILE_SIZE + WALL_LIFT - WALL_TOP_DEPTH;
    }

    public boolean hasClearLine(float fromX, float fromY, float toX, float toY) {
        float distance = (float) Math.hypot(toX - fromX, toY - fromY);
        for (float traveled = 0; traveled <= distance; traveled += 1f) {
            float t = distance == 0 ? 0 : traveled / distance;
            int col = (int) Math.floor((fromX + (toX - fromX) * t) / TILE_SIZE);
            int row = (int) Math.floor((fromY + (toY - fromY) * t) / TILE_SIZE);
            if (isWall(col, row)) return false;
        }
        return true;
    }

    public static int rowAt(float y) {
        return (int) Math.floor(y / TILE_SIZE);
    }

    /**
     * 0 = floor beside the wall, 1 = wall beside it, 2 = wall beside it but floor diagonally
     * below on that side (only when the wall itself has a wall below).
     */
    private int sideState(int sideCol, int row, boolean wallBelow) {
        if (!standsAsWall(sideCol, row)) return 0;
        return wallBelow && !standsAsWall(sideCol, row - 1) ? 2 : 1;
    }

    private boolean standsAsWall(int col, int row) {
        return isWall(col, row) || isOpenGate(col, row);
    }

    private boolean isOpenGate(int col, int row) {
        return col >= 0 && col < cols && row >= 0 && row < rows && tiles[row][col] == GATE && !isWall(col, row);
    }

    private TextureRegion wallPiece(int col, int row) {
        boolean wallAbove = standsAsWall(col, row + 1);
        boolean wallBelow = standsAsWall(col, row - 1);
        int sheetColumn = sideState(col - 1, row, wallBelow) * 3 + sideState(col + 1, row, wallBelow);
        int sheetRow = (wallBelow ? 2 : 0) + (wallAbove ? 1 : 0);
        return wallPieces[sheetRow][sheetColumn];
    }

    public int chestId(int col, int row) {
        return row * cols + col;
    }

    /** Only the first opening of a chest grants loot. */
    public boolean openChest(int col, int row) {
        return openChest(col, row, true);
    }

    private boolean openChest(int col, int row, boolean playSound) {
        if (col < 0 || col >= cols || row < 0 || row >= rows) return false;
        if (tiles[row][col] != CHEST || !openedChests.add(chestId(col, row))) return false;
        if (playSound) SoundCue.CHEST_LID.playAt((col + 0.5f) * TILE_SIZE, (row + 0.5f) * TILE_SIZE);
        return true;
    }

    /** The closed chest nearest (x, y) within range of its middle, or null. */
    public GridPoint2 nearestClosedChest(float x, float y, float range) {
        GridPoint2 nearest = null;
        float nearestDistance = range;
        for (GridPoint2 chest : chests) {
            if (openedChests.contains(chestId(chest.x, chest.y))) continue;
            float distance = (float) Math.hypot((chest.x + 0.5f) * TILE_SIZE - x, (chest.y + 0.5f) * TILE_SIZE - y);
            if (distance <= nearestDistance) {
                nearest = chest;
                nearestDistance = distance;
            }
        }
        return nearest == null ? null : new GridPoint2(nearest);
    }

    /** The ids of every opened chest, for the host's update. */
    public int[] getOpenedChests() {
        int[] ids = new int[openedChests.size];
        int next = 0;
        for (GridPoint2 chest : chests) {
            int id = chestId(chest.x, chest.y);
            if (openedChests.contains(id)) ids[next++] = id;
        }
        return ids;
    }

    /** Joining a game replaces solo chest progress and skips sounds for earlier openings. */
    public void beginChestSync() {
        openedChests.clear();
        hasChestSnapshot = false;
    }

    public void setOpenedChests(int[] ids) {
        for (int id : ids) {
            openChest(id % cols, id / cols, hasChestSnapshot);
        }
        hasChestSnapshot = true;
    }

    private Texture propTexture(int col, int row) {
        switch (tiles[row][col]) {
            case BARREL:
                return barrelTexture;
            case CRATE:
                return crateTexture;
            case CHEST:
                return openChestTexture != null && openedChests.contains(chestId(col, row)) ? openChestTexture : chestTexture;
            default:
                return null;
        }
    }

    private void drawOpenDoor(SpriteBatch batch, int col, int row, float x, float y) {
        int half = isDoorTile(GATE, col - 1, row) ? 1 : 0;
        TextureRegion frame = gateFrames[half];
        int postX = half == 0 ? 0 : TILE_SIZE - DOOR_JAMB;
        batch.draw(gateTexture, x + postX, y, DOOR_JAMB, DOOR_HEIGHT,
                frame.getRegionX() + postX, frame.getRegionY(), DOOR_JAMB, DOOR_HEIGHT, false, false);
    }

    private void drawGateOverhead(SpriteBatch batch, int col, int row, float x, float y, float progress) {
        TextureRegion piece = wallPiece(col, row);
        float pieceY = y + TILE_SIZE + WALL_LIFT - WALL_PIECE_HEIGHT;
        drawBars(batch, isDoorTile(GATE, col - 1, row) ? 1 : 0, x, y - WALL_BASE, progress);
        if (revealWanted[row][col]) {
            drawRevealedRows(batch, piece, col, row, x, pieceY, GATE_TOP_ROWS);
        } else {
            batch.draw(piece.getTexture(), x, pieceY + WALL_PIECE_HEIGHT - GATE_TOP_ROWS, TILE_SIZE, GATE_TOP_ROWS,
                    piece.getRegionX(), piece.getRegionY(), TILE_SIZE, GATE_TOP_ROWS, false, false);
        }
    }

    private void drawBars(SpriteBatch batch, int half, float x, float y, float progress) {
        TextureRegion bars = gateBars[half];
        int opening = DOOR_HEIGHT - DOOR_JAMB; // the height of the doorway under the lintel
        int shudder = 0;
        float climbed = 0f;
        if (progress > 0f && progress < GATE_UNLATCH) {
            shudder = (int) (progress / GATE_UNLATCH * 8f) % 2; // up a pixel and back, four times
        } else if (progress >= GATE_UNLATCH) {
            climbed = (progress - GATE_UNLATCH) / (1f - GATE_UNLATCH);
            climbed = climbed * climbed * (3f - 2f * climbed);
        }
        int raised = shudder + Math.round((opening - GATE_TEETH) * climbed);
        int shown = opening - raised; // the rows of the gate still below the lintel: its lowest ones
        batch.draw(gateTexture, x, y + raised, TILE_SIZE, shown,
                bars.getRegionX(), bars.getRegionY() + DOOR_HEIGHT - shown, TILE_SIZE, shown, false, false);
    }

    private void drawWallPiece(SpriteBatch batch, int col, int row, float x, float y) {
        TextureRegion piece = wallPiece(col, row);
        boolean inMap = col >= 0 && col < cols && row >= 0 && row < rows;
        if (!inMap || !revealWanted[row][col]) {
            batch.draw(piece, x, y);
            return;
        }
        int solidRows = WALL_PIECE_HEIGHT - WALL_LIFT;
        batch.draw(piece.getTexture(), x, y, TILE_SIZE, solidRows,
                piece.getRegionX(), piece.getRegionY() + WALL_LIFT, TILE_SIZE, solidRows, false, false);
        drawRevealedRows(batch, piece, col, row, x, y, WALL_LIFT);
    }

    private void drawRevealedRows(SpriteBatch batch, TextureRegion piece, int col, int row, float x, float y, int rowCount) {
        revealWanted[row][col] = false;
        float coverBottom = y + WALL_PIECE_HEIGHT - rowCount;
        // only the windows that reach these rows need looking at for each square
        nearWindows.clear();
        for (int i = 0; i < windows.size; i += WINDOW_VALUES) {
            float windowX = windows.get(i);
            float windowY = windows.get(i + 1);
            float reachX = windows.get(i + 3);
            float reachY = windows.get(i + 4);
            if (windowX + reachX > x && windowX - reachX < x + TILE_SIZE && windowY + reachY > coverBottom && windowY - reachY < coverBottom + rowCount) {
                nearWindows.addAll(windowX, windowY, windows.get(i + 2), reachX, reachY);
            }
        }
        for (int cellY = 0; cellY < rowCount; cellY += REVEAL_CELL) {
            for (int cellX = 0; cellX < TILE_SIZE; cellX += REVEAL_CELL) {
                float alpha = windowAlpha(x + cellX + REVEAL_CELL / 2f, coverBottom + cellY + REVEAL_CELL / 2f);
                batch.setColor(1f, 1f, 1f, alpha);
                batch.draw(piece.getTexture(), x + cellX, coverBottom + cellY, REVEAL_CELL, REVEAL_CELL,
                        piece.getRegionX() + cellX, piece.getRegionY() + rowCount - REVEAL_CELL - cellY, REVEAL_CELL, REVEAL_CELL, false, false);
            }
        }
        batch.setColor(1f, 1f, 1f, 1f);
    }

    /** How solid the wall is drawn at a point: as solid as the window says at its middle, rising smoothly to 1 at its edge. */
    private float windowAlpha(float pointX, float pointY) {
        float clearest = 1f;
        for (int i = 0; i < nearWindows.size; i += WINDOW_VALUES) {
            // 0 at the middle, 1 at the window's edge, measured against its reach each way so the window is an oval
            float outward = (float) Math.hypot((pointX - nearWindows.get(i)) / nearWindows.get(i + 3),
                    (pointY - nearWindows.get(i + 1)) / nearWindows.get(i + 4));
            if (outward >= 1f) continue;
            // eased, so it stays clear for a way out from the middle and has no hard edge
            outward *= outward;
            outward = outward * outward * outward * (outward * (outward * 6f - 15f) + 10f);
            clearest = Math.min(clearest, MathUtils.lerp(nearWindows.get(i + 2), 1f, outward));
        }
        return clearest;
    }

    private static int firstVisible(float cameraEdge) {
        return (int) Math.floor(cameraEdge / TILE_SIZE);
    }

    /**
     * Draws the part of the map the camera can see. Floor first, then each row from the top of
     * the screen down (that rows, walls, and props, then whatever rowDrawer draws for it), then
     * the torch light.
     */
    public void draw(SpriteBatch batch, OrthographicCamera camera, RowDrawer rowDrawer) {
        // unlocked gates rise a little further each frame
        for (GridPoint2 gate : gates) {
            for (int col = gate.x; col <= gate.x + 1 && col < cols; col++) {
                if (!gateOpen[gate.y][col]) continue;
                float before = gateSlide[gate.y][col];
                gateSlide[gate.y][col] += Gdx.graphics.getDeltaTime();
                // a jolt as it comes unlatched, and another as it stops
                boolean unlatched = before == 0f;
                boolean stopped = before < GATE_OPEN_TIME && gateSlide[gate.y][col] >= GATE_OPEN_TIME;
                if (unlatched || stopped) MapCamera.shakeAt((col + 0.5f) * TILE_SIZE, (gate.y + 0.5f) * TILE_SIZE, GATE_SHAKE);
            }
        }
        if (exitLit >= 0f) exitLit += Gdx.graphics.getDeltaTime();
        exitTint.set(EXIT_SEALED).lerp(Color.WHITE, exitLit < 0f ? 0f : Math.min(1f, exitLit / EXIT_LIGHT_TIME));
        float halfWidth = camera.viewportWidth * camera.zoom / 2f;
        float halfHeight = camera.viewportHeight * camera.zoom / 2f;
        int colMin = firstVisible(camera.position.x - halfWidth);
        int colMax = firstVisible(camera.position.x + halfWidth);
        // walls reach above and below their own tile, so look two rows further each way
        int rowMin = firstVisible(camera.position.y - halfHeight) - 2;
        int rowMax = firstVisible(camera.position.y + halfHeight) + 2;

        for (int row = Math.max(0, rowMin); row <= Math.min(rows - 1, rowMax); row++) {
            for (int col = Math.max(0, colMin); col <= Math.min(cols - 1, colMax); col++) {
                if (isWall(col, row) && tiles[row][col] != GATE) continue; // a gate has floor under it, seen between its bars
                boolean cracked = Math.floorMod(col * 31 + row * 17, CRACKED_FLOOR_ONE_IN) == 0;
                batch.draw(cracked ? crackedFloorTexture : floorTexture, col * TILE_SIZE, row * TILE_SIZE);
            }
        }

        for (int row = rowMax; row >= rowMin; row--) {
            for (int col = colMin; col <= colMax; col++) {
                float x = col * TILE_SIZE;
                float y = row * TILE_SIZE;
                if (isWall(col, row) && row >= 0 && row < rows && col >= 0 && col < cols && tiles[row][col] == GATE) {
                    drawOpenDoor(batch, col, row, x, y - WALL_BASE);
                    drawGateOverhead(batch, col, row, x, y, Math.min(1f, gateOpen[row][col] ? gateSlide[row][col] / GATE_OPEN_TIME : 0f));
                } else if (isWall(col, row)) {
                    drawWallPiece(batch, col, row, x, y + TILE_SIZE + WALL_LIFT - WALL_PIECE_HEIGHT);
                    if (row >= 0 && row < rows && col >= 0 && col < cols) {
                        char tile = tiles[row][col];
                        if (tile == TORCH_WALL) batch.draw(torchTexture, x, y - WALL_BASE + TORCH_RAISE);
                        if (tile == EXIT) {
                            batch.setColor(exitTint);
                            batch.draw(exitHalves[isDoorTile(EXIT, col - 1, row) ? 1 : 0], x, y - WALL_BASE);
                            batch.setColor(Color.WHITE);
                        }
                    }
                } else {
                    if (row >= 0 && row < rows && tiles[row][col] == GATE) drawOpenDoor(batch, col, row, x, y - WALL_BASE);
                    Texture prop = propTexture(col, row);
                    if (prop != null) {
                        boolean spent = openChestTexture == null && prop == chestTexture && openedChests.contains(chestId(col, row));
                        if (spent) batch.setColor(CHEST_SPENT);
                        batch.draw(prop, x, y);
                        if (spent) batch.setColor(Color.WHITE);
                        // a wall in front of a prop covers it: that wall is drawn next, with a window over the prop
                        if (row >= 1 && row < rows) revealBehind(x + TILE_SIZE / 2f, y, PROP_WINDOW_HEIGHT, PROP_WINDOW_RADIUS);
                    }
                }
            }
            if (row >= 0 && row < rows) rowDrawer.drawRow(row);
            // the wall over an open doorway, and the raised gate's points, go over whoever is in the doorway
            for (int col = colMin; col <= colMax; col++) {
                if (isOpenGate(col, row)) drawGateOverhead(batch, col, row, col * TILE_SIZE, row * TILE_SIZE, 1f);
            }
        }

        windows.clear(); // each window lasts one draw. Whatever is still behind a wall reports itself again
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
        float nearestTorch = Float.MAX_VALUE;
        for (int row = Math.max(0, rowMin - 2); row <= Math.min(rows - 1, rowMax + 2); row++) {
            for (int col = Math.max(0, colMin - 3); col <= Math.min(cols - 1, colMax + 3); col++) {
                if (tiles[row][col] != TORCH_WALL) continue;
                nearestTorch = Math.min(nearestTorch, SoundCue.distanceSquared(
                        (col + 0.5f) * TILE_SIZE, row * TILE_SIZE + TORCH_GLOW_Y));
                batch.draw(torchGlow,
                        col * TILE_SIZE + TILE_SIZE / 2f - torchGlow.getRegionWidth() / 2f,
                        row * TILE_SIZE + TORCH_GLOW_Y - torchGlowTexture.getHeight() / 2f);
            }
        }
        SoundCue.updateTorches(nearestTorch, Gdx.graphics.getDeltaTime());
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
    }

    public void dispose() {
        floorTexture.dispose();
        crackedFloorTexture.dispose();
        wallsTexture.dispose();
        barrelTexture.dispose();
        crateTexture.dispose();
        chestTexture.dispose();
        if (openChestTexture != null) openChestTexture.dispose();
        torchTexture.dispose();
        torchGlowTexture.dispose();
        gateTexture.dispose();
        exitTexture.dispose();
    }
}
