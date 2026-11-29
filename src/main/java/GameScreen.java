import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.ScreenUtils;

public class GameScreen extends ScreenAdapter {
    private final Main game;
    private final SpriteBatch batch = new SpriteBatch();
    private final TileMap tileMap = new TileMap("maps/level1.txt");
    private final MapCamera mapCamera = new MapCamera();
    private final GameWorld world = new GameWorld(tileMap);
    private final Hero player;

    public GameScreen(Main game, HeroClass heroClass) {
        this.game = game;
        player = new Hero(heroClass, tileMap, world, tileMap.getPlayerSpawns().get(0));
    }

    @Override
    public void render(float delta) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            game.setScreen(new MenuScreen(game));
            return;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.G)) tileMap.openNextGate();

        ScreenUtils.clear(0.24f, 0.26f, 0.28f, 1);
        world.update(delta);
        player.update(delta, mapCamera.camera);
        mapCamera.follow(player.getX(), player.getY(), tileMap);
        batch.setProjectionMatrix(mapCamera.camera.combined);
        batch.begin();
        tileMap.draw(batch, mapCamera.camera, row -> {
            world.drawRowFloor(batch, row);
            if (player.getRow() == row) player.draw(batch);
            world.drawRowAir(batch, row);
        });
        batch.end();
    }

    @Override
    public void hide() {
        dispose();
    }

    @Override
    public void dispose() {
        player.dispose();
        world.dispose();
        tileMap.dispose();
        batch.dispose();
    }
}