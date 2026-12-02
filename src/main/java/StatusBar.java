import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;

/**
 * A small frame with a fill inside it, used for the health and shield bars over heroes and
 * robots. The fill is cut to the progress (0 to 1), so it shrinks from right to left.
 */
public class StatusBar {
    public static final int HEIGHT = 4; // A bar's height in map pixels, frame included.
    private static final Color FRAME = new Color(0x12131fff);
    private static final Color EMPTY = new Color(0x2b2f42ff);

    /**
     * Draws a bar `width` wide, centered on centerX with its bottom edge at bottomY.
     * `pixel` is a 1x1 white texture.
     */
    public static void draw(SpriteBatch batch, Texture pixel, float centerX, float bottomY, int width, float progress, Color fill) {
        float left = Math.round(centerX) - width / 2;
        float bottom = Math.round(bottomY);
        batch.setColor(FRAME);
        batch.draw(pixel, left, bottom, width, HEIGHT);
        batch.setColor(EMPTY);
        batch.draw(pixel, left + 1, bottom + 1, width - 2, HEIGHT - 2);
        int fillWidth = Math.round((width - 2) * Math.max(0f, Math.min(1f, progress)));
        if (fillWidth > 0) {
            batch.setColor(fill);
            batch.draw(pixel, left + 1, bottom + 1, fillWidth, HEIGHT - 2);
        }
        batch.setColor(Color.WHITE);
    }
}
