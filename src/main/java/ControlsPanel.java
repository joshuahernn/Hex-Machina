import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;

/**
 * The game controls, middle right side of the screen, so a new player can see how to play.
 * It is shown when a game starts, and C hides it and brings it back.
 */
public class ControlsPanel {
    private static final float MARGIN = 4f; // map pixels between the panel and the edge of the view
    private static final float PADDING = 6f;
    private static final Color FILL = new Color(0x0e101a99); // see-through, so a robot behind the panel can be seen
    private static final float COLUMN_GAP = 8f; // between the longest key and what the keys do
    private static final int LINE_HEIGHT = 12; // a little more than the console's, so the keys are easy to tell apart
    private static final String TITLE = "CONTROLS";
    private static final String TOGGLE_KEY = "(C)"; // the key that hides and shows the panel, in its top right corner
    // a key and what it does; an empty pair leaves a gap between groups
    private static final float GROUP_GAP = 4f;
    private static final String BLOCK_KEY = "R click";
    private static final String[][] CONTROLS = {
            {"WASD", "move"},
            {"Mouse", "aim"},
            {},
            {"L click", "attack"},
            {"Hold L", "heavy attack"},
            {BLOCK_KEY, "block"},
            {},
            {"E", "use/pick up"},
            {"Q", "drop"},
            {},
            {"H", "host game"},
            {"J", "find game"},
            {"F11", "fullscreen"},
            {"~", "console"},
            {"Esc", "menu"},
    };

    private final HUD hud;
    private final HudArt art;
    private boolean shown = true; // a new player can't know which key brings it up, so it starts out shown

    public ControlsPanel(HUD hud) {
        this.hud = hud;
        this.art = hud.art;
    }

    public void toggle() {
        shown = !shown;
    }

    public void draw(SpriteBatch batch, Hero player) {
        if (!shown) return;
        // a two-handed weapon puts the shield on the hero's back, where it can't block
        boolean canBlock = player.getOffHand() != null && (player.getWeapon() == null || !player.getWeapon().twoHanded);
        float keyWidth = 0f;
        float actionWidth = 0f;
        float height = PADDING + LINE_HEIGHT + GROUP_GAP + PADDING;
        for (String[] control : CONTROLS) {
            if (control.length == 0) {
                height += GROUP_GAP;
                continue;
            }
            // measured even when it is not shown, so the panel is as wide for every hero
            keyWidth = Math.max(keyWidth, art.width(control[0]));
            actionWidth = Math.max(actionWidth, art.width(control[1]));
            if (isShown(control, canBlock)) height += LINE_HEIGHT;
        }
        height -= LINE_HEIGHT - HudArt.CAP_HEIGHT; // no line follows the last one

        float width = PADDING + keyWidth + COLUMN_GAP + actionWidth + PADDING;
        float x = hud.getViewWidth() - MARGIN - width;
        float y = Math.round((hud.getViewHeight() - height) / 2f);
        art.panel(batch, x, y, width, height, FILL);
        float lineY = y + height - PADDING;
        art.text(batch, TITLE, x + PADDING, lineY, HudArt.TEXT);
        art.text(batch, TOGGLE_KEY, x + width - PADDING - art.width(TOGGLE_KEY), lineY, HudArt.ACCENT);
        lineY -= LINE_HEIGHT + GROUP_GAP;
        for (String[] control : CONTROLS) {
            if (control.length == 0) {
                lineY -= GROUP_GAP;
                continue;
            }
            if (!isShown(control, canBlock)) continue;
            art.text(batch, control[0], x + PADDING, lineY, HudArt.ACCENT);
            art.text(batch, control[1], x + PADDING + keyWidth + COLUMN_GAP, lineY, HudArt.TEXT);
            lineY -= LINE_HEIGHT;
        }
    }

    /** Only a hero with a shield in hand is told how to block. */
    private static boolean isShown(String[] control, boolean canBlock) {
        return canBlock || !control[0].equals(BLOCK_KEY);
    }
}
