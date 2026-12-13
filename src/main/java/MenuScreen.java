import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.FitViewport;

public class MenuScreen extends ScreenAdapter {
    private static final float VIEW_W = 640f;
    private static final float VIEW_H = 360f;

    private final Main game;
    private final FitViewport viewport = new FitViewport(VIEW_W, VIEW_H);
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font = new BitmapFont();

    public MenuScreen(Main game) {
        this.game = game;
    }

    @Override
    public void resize(int width, int height) {
        viewport.update(width, height, true);
    }

    @Override
    public void render(float delta) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ENTER)) {
            SoundCue.MENU_SELECT.play();
            game.setScreen(new GameScreen(game, HeroClass.KNIGHT));
            return;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) Gdx.app.exit();
        if (Gdx.input.isKeyJustPressed(Input.Keys.F)) Main.toggleFullscreen();

        ScreenUtils.clear(0.24f, 0.26f, 0.28f, 1);
        viewport.apply();
        batch.setProjectionMatrix(viewport.getCamera().combined);
        batch.begin();
        font.draw(batch, "Hex Machina", 0, VIEW_H * 0.7f, VIEW_W, Align.center, false);
        font.draw(batch, "Press ENTER to start", 0, VIEW_H * 0.5f, VIEW_W, Align.center, false);
        font.draw(batch, "F: fullscreen (F11 in game)", 0, VIEW_H * 0.4f, VIEW_W, Align.center, false);
        batch.end();
    }

    @Override
    public void hide() {
        dispose();
    }

    @Override
    public void dispose() {
        batch.dispose();
        font.dispose();
    }
}
