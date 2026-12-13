import com.badlogic.gdx.Game;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;

public class Main extends Game {
    private static final int WINDOW_WIDTH = 1920;
    private static final int WINDOW_HEIGHT = 1080;
    private static final int MIN_WIDTH = 960; // the window can't be dragged smaller than this
    private static final int MIN_HEIGHT = 540;

    public static void main(String[] args) {
        var config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Hex Machina");
        config.setWindowedMode(WINDOW_WIDTH, WINDOW_HEIGHT);
        config.setResizable(true);
        config.setWindowSizeLimits(MIN_WIDTH, MIN_HEIGHT, -1, -1);
        new Lwjgl3Application(new Main(), config);
    }

    @Override
    public void create() {
        SoundCue.loadAll();
        setScreen(new MenuScreen(this));
    }

    @Override
    public void dispose() {
        super.dispose();
        SoundCue.disposeAll();
    }

    @Override
    public void render() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.F11)) toggleFullscreen();
        super.render();
    }

    /** Switches between the window and fullscreen: F11 anywhere, F on the menu, or "fullscreen" in the console. */
    public static void toggleFullscreen() {
        if (Gdx.graphics.isFullscreen()) {
            Gdx.graphics.setWindowedMode(WINDOW_WIDTH, WINDOW_HEIGHT);
        } else {
            Gdx.graphics.setFullscreenMode(Gdx.graphics.getDisplayMode());
        }
    }
}
