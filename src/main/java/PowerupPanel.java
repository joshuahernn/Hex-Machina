import com.badlogic.gdx.graphics.g2d.SpriteBatch;

/**
 * The HUD's view of your buffs: a small panel above the "you" panel listing what is active, and
 * a banner that shows for a moment when you pick something up.
 */
public class PowerupPanel {
    private static final float MARGIN = 4f;
    private static final float PADDING = 5f;
    private static final float BOTTOM = 44f; // above StatusPanels' "you" panel (MARGIN + its height + a gap)
    private static final float TOAST_Y = 52f;
    private static final float TOAST_TIME = 2.5f;

    private final HUD hud;
    private final HudArt art;
    private final String[] lines = new String[6];
    private String toast;
    private float toastLeft;

    public PowerupPanel(HUD hud) {
        this.hud = hud;
        this.art = hud.art;
    }

    /** Shows the pickup banner. Hero calls this through its powerup listener. */
    public void announce(Powerup powerup) {
        toast = "+ " + powerup.displayName + "  " + powerup.description;
        toastLeft = TOAST_TIME;
    }

    public void update(float deltaSeconds) {
        toastLeft = Math.max(0f, toastLeft - deltaSeconds);
    }

    public void draw(SpriteBatch batch, Hero player) {
        PowerStats stats = player.getPowers();
        int count = 0;
        if (stats.getDamageStacks() > 0) lines[count++] = "DAMAGE +" + Math.round(stats.getDamageStacks() * PowerStats.DAMAGE_PER_STACK * 100f) + "%";
        if (stats.getSpeedStacks() > 0) lines[count++] = "SPEED +" + Math.round(stats.getSpeedStacks() * PowerStats.SPEED_PER_STACK * 100f) + "%";
        if (stats.getHasteStacks() > 0) lines[count++] = "ATK SPD +" + Math.round(stats.getHasteStacks() * PowerStats.HASTE_PER_STACK * 100f) + "%";
        if (stats.getShield() > 0f) lines[count++] = "SHIELD " + Math.round(stats.getShield());
        if (stats.getRageTime() > 0f) lines[count++] = "RAGE " + (int) Math.ceil(stats.getRageTime()) + "s";
        if (stats.getSwiftTime() > 0f) lines[count++] = "SWIFT " + (int) Math.ceil(stats.getSwiftTime()) + "s";
        if (count > 0) {
            float textWidth = 0f;
            for (int i = 0; i < count; i++) textWidth = Math.max(textWidth, art.width(lines[i]));
            float width = Math.round(textWidth + 2 * PADDING);
            float height = 2 * PADDING + count * HudArt.LINE_HEIGHT - (HudArt.LINE_HEIGHT - HudArt.CAP_HEIGHT);
            art.panel(batch, MARGIN, BOTTOM, width, height);
            float lineY = BOTTOM + height - PADDING;
            for (int i = 0; i < count; i++) {
                art.text(batch, lines[i], MARGIN + PADDING, lineY, HudArt.ACCENT);
                lineY -= HudArt.LINE_HEIGHT;
            }
        }
        if (toastLeft > 0f && toast != null) {
            float width = Math.round(art.width(toast) + 2 * PADDING);
            float height = 2 * PADDING + HudArt.CAP_HEIGHT;
            float x = Math.round((hud.getViewWidth() - width) / 2f);
            art.panel(batch, x, TOAST_Y, width, height);
            art.text(batch, toast, x + PADDING, TOAST_Y + height - PADDING, HudArt.TEXT);
        }
    }
}
