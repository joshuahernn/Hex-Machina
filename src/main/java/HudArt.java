import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;

/**
 * Art that the HUD uses: the pixel font (ui/hexfont, drawn by make_hud.py), a white pixel
 * stretched and tinted into panels and bars, and the colors. Everything is drawn in map pixels,
 * on the same pixel grid as the game's art, so the HUD is as crisp as the sprites.
 *
 * A panel is a dark see-through box with a stone-colored edge, lit along its top and left and
 * shaded along its bottom and right, like the wall tops.
 */
public class HudArt {
    public static final int LINE_HEIGHT = 10; // map pixels from the top of one line of text to the next
    public static final int CAP_HEIGHT = 7; // how tall a capital or a digit is
    public static final Color TEXT = new Color(0xccd2e4ff);
    public static final Color DIM_TEXT = new Color(0x8088a0ff);
    public static final Color ACCENT = new Color(0x60e2ecff); // headings and the line being typed: the cyan of the staffs
    public static final Color HEALTH = new Color(0x5ac54fff); // the same green as the bar over a hero's head
    private static final Color HEALTH_BACK = new Color(0x28161aff);
    private static final Color FILL = new Color(0x0e101ad6);
    private static final Color OUTLINE = new Color(0x06070cff);
    private static final Color EDGE_LIT = new Color(0x546080ff);
    private static final Color EDGE_SHADE = new Color(0x22283cff);
    private static final Color SLOT = new Color(0x1a1e2cff);
    private static final float BAR_SHINE = 0.2f; // how much lighter the top row of a filled bar is

    public final BitmapFont font;
    public final Texture pixel;
    private final GlyphLayout layout = new GlyphLayout();
    private final Color shine = new Color();

    public HudArt() {
        font = new BitmapFont(Gdx.files.internal("ui/hexfont.fnt"));
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        font.setUseIntegerPositions(true);
        Pixmap whitePixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        whitePixel.setColor(Color.WHITE);
        whitePixel.fill();
        pixel = new Texture(whitePixel);
        whitePixel.dispose();
    }

    /** A filled box with its bottom-left corner at (x, y). */
    public void box(SpriteBatch batch, float x, float y, float width, float height, Color color) {
        batch.setColor(color);
        batch.draw(pixel, x, y, width, height);
        batch.setColor(Color.WHITE);
    }

    /** A panel: the dark box with a stone edge that everything on the HUD sits in. */
    public void panel(SpriteBatch batch, float x, float y, float width, float height) {
        box(batch, x + 1, y + 1, width - 2, height - 2, OUTLINE);
        panel(batch, x, y, width, height, FILL);
    }

    /** A panel filled with a color of its own. The map shows through a see-through one. */
    public void panel(SpriteBatch batch, float x, float y, float width, float height, Color fill) {
        box(batch, x, y, width, 1, OUTLINE);
        box(batch, x, y + height - 1, width, 1, OUTLINE);
        box(batch, x, y + 1, 1, height - 2, OUTLINE);
        box(batch, x + width - 1, y + 1, 1, height - 2, OUTLINE);
        box(batch, x + 1, y + 1, width - 2, height - 2, fill);
        box(batch, x + 1, y + height - 2, width - 2, 1, EDGE_LIT);
        box(batch, x + 1, y + 1, 1, height - 2, EDGE_LIT);
        box(batch, x + 1, y + 1, width - 2, 1, EDGE_SHADE);
        box(batch, x + width - 2, y + 1, 1, height - 2, EDGE_SHADE);
    }

    /** A sunken square in a panel that a picture sits in: a face, a weapon, a key. */
    public void slot(SpriteBatch batch, float x, float y, float width, float height) {
        box(batch, x, y, width, height, EDGE_SHADE);
        box(batch, x + 1, y + 1, width - 2, height - 2, SLOT);
    }

    /** A bar filled `share` of the way (0 to 1) in color, with a lighter top row. */
    public void bar(SpriteBatch batch, float x, float y, float width, float height, float share, Color color) {
        box(batch, x, y, width, height, OUTLINE);
        box(batch, x + 1, y + 1, width - 2, height - 2, HEALTH_BACK);
        float filled = Math.round((width - 2) * Math.max(0f, Math.min(1f, share)));
        if (filled <= 0f) return;
        box(batch, x + 1, y + 1, filled, height - 2, color);
        shine.set(color).lerp(Color.WHITE, BAR_SHINE);
        box(batch, x + 1, y + height - 2, filled, 1, shine);
    }

    /** Draws text with the top of its capitals at y. Returns where the text ends. */
    public float text(SpriteBatch batch, String text, float x, float y, Color color) {
        font.setColor(color);
        layout.setText(font, text);
        font.draw(batch, layout, x, y);
        return x + layout.width;
    }

    /** How many map pixels wide the text is drawn. */
    public float width(String text) {
        layout.setText(font, text);
        return layout.width;
    }

    public void dispose() {
        font.dispose();
        pixel.dispose();
    }
}
