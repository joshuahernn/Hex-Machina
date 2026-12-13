import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.InputProcessor;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.TimeUtils;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;

/**
 * The HUD and Command Console, reimplemented from Rebound.
 *
 * The HUD contains a Console that can be opened/closed with the
 * tilde. When the console is open, it receives keystrokes and
 * acts as a command line interface. When the console is closed, it ignores
 * keystrokes. Escape and a left click close it too.
 *
 * The game polls the keyboard with Gdx.input.isKeyPressed(), which sees keys
 * whether the console is open or not, so the game ignores its keys while
 * blocksKeys() is true. The HUD puts its own InputAdapter in front of
 * whatever input processor was there, and puts that one back on dispose().
 *
 * Two types of Command objects can be registered with the HUD:
 * HUDActionCommand instances tell the HUD how to process text entered into the console.
 * HUDViewCommand instances tell the HUD how/when to access data for visualization.
 *
 * In each case, Command objects are registered with a keyword.
 * HUDActionCommand keyword indicates the word that will invoke this command at the console
 * HUDViewCommand keyword indicates the text label associated with the data being visualized
 *
 * Typing a command's name and then ? ("boss ?") prints its help instead of running it.
 *
 * Unlike in Rebound, this HUD is drawn over the map in map pixels (the same pixel grid as the game's art)
 * with the pixel font from HudArt. The console is a panel across the top of the view. Older console lines scroll off its top.
 */
public class HUD {
    final static String PROMPT = "> ";
    final static String HELP_HINT = "<cmd> ? explains a command";
    final static int DATA_REFRESH_INTERVAL = 100; // 100ms
    public static final int VISIBLE_LINES = 5; // lines of the console shown, the one being typed included
    public static final float PADDING = 5f;
    public static final float DATA_COLUMN = 0.36f; // the share of the width the typing side takes; the data is to its right
    public static final float CURSOR_BLINK = 0.5f; // seconds the cursor is shown, then hidden
    public static final int MAX_LINE_LENGTH = 60;
    private static final char TOGGLE_KEY = '`';

    public final HudArt art;
    private final OrthographicCamera camera = new OrthographicCamera();
    private float viewWidth;
    private float viewHeight;
    private int linesbuffered;
    private boolean open;
    private boolean closedThisFrame;
    private Deque<String> consoleLines;
    private StringBuilder currentLine;
    private HashMap<String, HUDActionCommand> knownCommands;
    private HashMap<String, HUDViewCommand> hudData;
    private long lastDataRefresh;
    private ArrayList<String[]> hudDataColumns;
    private final InputProcessor previousProcessor;

    /**
     * Make a HUD
     *
     * @param linesbuffd - number of lines of data buffered
     */
    public HUD(int linesbuffd) {
        art = new HudArt();
        linesbuffered = linesbuffd;
        currentLine = new StringBuilder(MAX_LINE_LENGTH);
        consoleLines = new ArrayDeque<>();
        knownCommands = new LinkedHashMap<>(10);
        hudData = new LinkedHashMap<>(10);
        hudDataColumns = new ArrayList<>();

        // create a new InputAdapter to allow the HUD to get commands etc...
        InputAdapter inputAdapter = new InputAdapter() {
            public boolean keyDown(int keycode) {
                if (open && keycode == Input.Keys.ESCAPE) {
                    toggleConsole();
                    return true;
                }
                return open;
            }

            public boolean keyTyped(char character) {
                if (character == TOGGLE_KEY) {
                    toggleConsole();
                    return true;
                }
                if (!open) return false;
                if (character == '\n' || character == '\r') {
                    runLine();
                } else if (character == '\b') {
                    if (currentLine.length() > 0) currentLine.setLength(currentLine.length() - 1);
                } else if (character >= ' ' && character < 127 && currentLine.length() < MAX_LINE_LENGTH) {
                    currentLine.append(character);
                }
                return true;
            }

            public boolean touchDown(int screenX, int screenY, int pointer, int button) {
                if (!open || button != Input.Buttons.LEFT) return false;
                toggleConsole();
                return true;
            }
        };

        lastDataRefresh = TimeUtils.millis() - DATA_REFRESH_INTERVAL;
        previousProcessor = Gdx.input.getInputProcessor();
        if (previousProcessor != null) {
            // run input first through the hud's input adapter, then through the old one
            InputMultiplexer multiplexer = new InputMultiplexer();
            multiplexer.addProcessor(inputAdapter);
            multiplexer.addProcessor(previousProcessor);
            Gdx.input.setInputProcessor(multiplexer);
        } else {
            Gdx.input.setInputProcessor(inputAdapter);
        }
        resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight(), MapCamera.ZOOM);
        print(HELP_HINT);
    }

    /** When the line is ended, see if a valid command was issued... */
    private void runLine() {
        String cmd = currentLine.toString().trim();
        currentLine.setLength(0);
        if (cmd.isEmpty()) return;
        String[] words = cmd.split("[ \t]+");
        boolean helpWanted = cmd.endsWith("?"); // "boss ?", or "boss?"
        String name = helpWanted && words[0].endsWith("?") ? words[0].substring(0, words[0].length() - 1) : words[0];
        HUDActionCommand callback = knownCommands.get(name.toLowerCase());
        String result;
        if (name.isEmpty()) result = HELP_HINT;
        else if (callback == null) result = "unknown command \"" + name + "\"";
        else result = helpWanted ? name + " - " + callback.help(words) : callback.execute(words);
        print(PROMPT + cmd);
        for (String line : result.split("\n")) print(line);
    }

    /** Adds a line to the console, as if a command had answered it. */
    public void print(String line) {
        // a line too long for the typing side goes on to the next one, so it doesn't run into the data
        StringBuilder fitted = new StringBuilder();
        for (String word : line.split(" ")) {
            if (fitted.length() > 0 && art.width(fitted + " " + word) > getTypingWidth()) {
                consoleLines.add(fitted.toString());
                fitted.setLength(0);
            }
            if (fitted.length() > 0) fitted.append(' ');
            fitted.append(word);
        }
        consoleLines.add(fitted.toString());
        while (consoleLines.size() >= linesbuffered) {
            consoleLines.removeFirst();
        }
    }

    public boolean isOpen() {
        return open;
    }

    public boolean blocksKeys() {
        return open || closedThisFrame;
    }

    /** Call when the window changes size. scale is how many window pixels one map pixel is. */
    public void resize(int width, int height, int scale) {
        viewWidth = width / (float) scale;
        viewHeight = height / (float) scale;
        camera.setToOrtho(false, viewWidth, viewHeight);
        camera.update();
    }

    /** The view's size, in map pixels. */
    public float getViewWidth() {
        return viewWidth;
    }

    public float getViewHeight() {
        return viewHeight;
    }

    /** Starts drawing the HUD. */
    public void project(SpriteBatch batch) {
        batch.setProjectionMatrix(camera.combined);
    }

    /** How wide the side of the console that is typed on is, in map pixels. */
    private float getTypingWidth() {
        return viewWidth * DATA_COLUMN - 2 * PADDING;
    }

    /** The height of the console panel, in map pixels. */
    public float getConsoleHeight() {
        return VISIBLE_LINES * HudArt.LINE_HEIGHT + 2 * PADDING;
    }

    /**
     * Call this method after all other items on the screen have been drawn.
     */
    public void draw(SpriteBatch batch) {
        closedThisFrame = false;
        float consoleHeight = getConsoleHeight();
        float top = viewHeight - PADDING;
        if (open) {
            art.panel(batch, 0, viewHeight - consoleHeight, viewWidth, consoleHeight);
            int skip = Math.max(0, consoleLines.size() - (VISIBLE_LINES - 1));
            float y = top;
            for (String line : consoleLines) {
                if (skip-- > 0) continue;
                art.text(batch, line, PADDING, y, line.startsWith(PROMPT) ? HudArt.DIM_TEXT : HudArt.TEXT);
                y -= HudArt.LINE_HEIGHT;
            }
            boolean cursorShown = (TimeUtils.millis() / (long) (CURSOR_BLINK * 1000)) % 2 == 0;
            String typed = currentLine.toString();
            while (typed.length() > 1 && art.width(PROMPT + typed + "_") > getTypingWidth()) typed = typed.substring(1); // keep the end in view
            art.text(batch, PROMPT + typed + (cursorShown ? "_" : ""), PADDING, top - (VISIBLE_LINES - 1) * HudArt.LINE_HEIGHT, HudArt.ACCENT);
        }
        // refresh HUD Data every 100ms...
        if (TimeUtils.millis() - lastDataRefresh > DATA_REFRESH_INTERVAL) {
            lastDataRefresh = TimeUtils.millis();
            hudDataColumns.clear();
            for (String k : hudData.keySet()) {
                HUDViewCommand vc = hudData.get(k);
                if (!vc.isVisible(open)) continue;
                hudDataColumns.add(new String[]{k, vc.execute(open)});
            }
        }
        // draw HUD Data every frame, one column per view (label on top, value wrapped below)...
        float dataLeft = Math.round(viewWidth * DATA_COLUMN);
        float columnWidth = (viewWidth - PADDING - dataLeft) / Math.max(1, hudDataColumns.size());
        for (int i = 0; i < hudDataColumns.size(); i++) {
            float left = Math.round(dataLeft + i * columnWidth);
            art.text(batch, hudDataColumns.get(i)[0], left, top, HudArt.ACCENT);
            art.font.setColor(HudArt.TEXT);
            art.font.draw(batch, hudDataColumns.get(i)[1], left, top - HudArt.LINE_HEIGHT, columnWidth - PADDING, Align.left, true);
        }
    }

    /**
     * Register a new command executed from the HUD Console
     */
    public boolean registerAction(String cmd, HUDActionCommand cmdcallback) {
        if (knownCommands.containsKey(cmd)) {
            return false;
        }
        knownCommands.put(cmd, cmdcallback);
        return true;
    }

    /**
     * Register a new visual item in the HUD (something you can see)
     */
    public boolean registerView(String key, HUDViewCommand viewcallback) {
        if (hudData.containsKey(key)) {
            return false;
        }
        hudData.put(key, viewcallback);
        return true;
    }

    /**
     * Toggle the console open/closed and force HUDData to refresh
     */
    public boolean toggleConsole() {
        open = !open;
        if (!open) closedThisFrame = true;
        hudDataColumns.clear();
        lastDataRefresh -= DATA_REFRESH_INTERVAL;
        return open;
    }

    /**
     * For all registered HUDViewCommands, set the visibility as specified
     */
    public void setDataVisibility(HUDViewCommand.Visibility v) {
        for (HUDViewCommand c : hudData.values()) {
            c.vis = v;
        }
    }

    /** Hands the keyboard back to whatever had it before the HUD. */
    public void dispose() {
        Gdx.input.setInputProcessor(previousProcessor);
        art.dispose();
    }
}
