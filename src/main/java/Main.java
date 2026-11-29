import com.badlogic.gdx.Game;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3Application;
import com.badlogic.gdx.backends.lwjgl3.Lwjgl3ApplicationConfiguration;

public class Main extends Game {
    public static void main(String[] args) {
        var config = new Lwjgl3ApplicationConfiguration();
        config.setTitle("Hex Machina");
        config.setWindowedMode(1920, 1080);
        config.setResizable(false);
        new Lwjgl3Application(new Main(), config);
    }

    @Override
    public void create() {
        setScreen(new MenuScreen(this));
    }
}