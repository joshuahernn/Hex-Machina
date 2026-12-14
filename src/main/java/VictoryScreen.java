import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.FitViewport;

/**
 * Shown when the party walks out of the dungeon exit. Enter goes back to the menu.
 */
public class VictoryScreen extends ScreenAdapter {
    private static final float VIEW_W = 640f;
    private static final float VIEW_H = 360f;
    private static final int TITLE_SCALE = 3;
    private static final float DARKEN_TIME = 1f; // seconds the exit's light takes to fade
    private static final Color LIGHT = new Color(0xc6d8dcff); // the pale light at the far end of the exit
    private static final Color DARK = new Color(0x0e101aff);

    private final Main game;
    private final FitViewport viewport = new FitViewport(VIEW_W, VIEW_H);
    private final SpriteBatch batch = new SpriteBatch();
    private final HudArt art = new HudArt();
    private final String time;
    private final Color background = new Color();
    private float shown;

    public VictoryScreen(Main game, float runSeconds) {
        this.game = game;
        int seconds = Math.round(runSeconds);
        time = String.format("TIME  %d:%02d", seconds / 60, seconds % 60);
        SoundCue.DUNGEON_CLEAR.play();
    }

    @Override
    public void resize(int width, int height) {
        viewport.update(width, height, true);
    }

    @Override
    public void render(float delta) {
        shown += delta;
        if (shown > DARKEN_TIME && Gdx.input.isKeyJustPressed(Input.Keys.ENTER)) {
            SoundCue.DUNGEON_CLEAR.stop();
            SoundCue.MENU_SELECT.play();
            game.setScreen(new MenuScreen(game));
            return;
        }
        float darkness = Math.min(1f, shown / DARKEN_TIME);
        background.set(LIGHT).lerp(DARK, darkness);
        ScreenUtils.clear(background);
        viewport.apply();
        batch.setProjectionMatrix(viewport.getCamera().combined);
        batch.begin();
        if (darkness >= 1f) {
            art.font.getData().setScale(TITLE_SCALE);
            centered("DUNGEON CLEARED", VIEW_H * 0.66f, HudArt.ACCENT);
            art.font.getData().setScale(2);
            centered(time, VIEW_H * 0.48f, HudArt.TEXT);
            centered("press ENTER for the menu", VIEW_H * 0.3f, HudArt.DIM_TEXT);
            art.font.getData().setScale(1);
        }
        batch.end();
    }

    private void centered(String text, float y, Color color) {
        art.text(batch, text, Math.round((VIEW_W - art.width(text)) / 2f), Math.round(y), color);
    }

    @Override
    public void hide() {
        dispose();
    }

    @Override
    public void dispose() {
        batch.dispose();
        art.dispose();
    }
}
