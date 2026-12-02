import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Json;
import com.badlogic.gdx.utils.JsonWriter;
import com.badlogic.gdx.utils.ScreenUtils;

public class GameScreen extends ScreenAdapter {
    private static final float SEND_INTERVAL_SECONDS = 1f / Networking.UPDATES_PER_SECOND;
    private final Main game;
    private final SpriteBatch batch = new SpriteBatch();
    private final TileMap tileMap = new TileMap("maps/level1.txt");
    private final MapCamera mapCamera = new MapCamera();
    private final GameWorld world = new GameWorld(tileMap);
    private final Hero player;
    private final Cursor crosshair;
    private final Networking networking = new Networking();
    private final Json json = new Json();
    private final PlayerState remote = new PlayerState();
    private Hero remoteHero;
    private String networkStatus;
    private float sendTimer;

    public GameScreen(Main game, HeroClass heroClass) {
        this.game = game;
        player = new Hero(heroClass, tileMap, world, tileMap.getPlayerSpawns().get(0));
        world.addHero(player);
        Pixmap cursorImage = new Pixmap(Gdx.files.internal("ui/crosshair.png"));
        crosshair = Gdx.graphics.newCursor(cursorImage, cursorImage.getWidth() / 2, cursorImage.getHeight() / 2);
        cursorImage.dispose();
        Gdx.graphics.setCursor(crosshair);
        json.setOutputType(JsonWriter.OutputType.json);
        json.setUsePrototypes(false);
        player.setAttackListener(this::sendAttack);
    }

    private void sendAttack(PlayerState state) {
        int playerId = networking.getLocalPlayerId();
        if (playerId != 0) {
            state.id = playerId;
            networking.sendAttack(json.toJson(state));
        }
    }

    @Override
    public void render(float delta) {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            game.setScreen(new MenuScreen(game));
            return;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.G)) tileMap.openNextGate();
        if (Gdx.input.isKeyJustPressed(Input.Keys.H)) {
            networking.host();
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.J)) {
            networking.connect();
        }

        String status = networking.getStatus();
        if (!status.equals(networkStatus)) {
            networkStatus = status;
            Gdx.graphics.setTitle("Hex Machina | " + status);
            Gdx.app.log("Networking", status);
        }

        ScreenUtils.clear(0.24f, 0.26f, 0.28f, 1);
        int playerId = networking.getLocalPlayerId();
        world.setEnemyReplica(playerId == Networking.CLIENT_PLAYER_ID);
        if (playerId == Networking.CLIENT_PLAYER_ID) {
            EnemyWorldState enemies = networking.pollEnemyState();
            if (enemies != null) world.applyEnemyState(enemies);
            HeroHit hit;
            while ((hit = networking.pollHeroHit()) != null) {
                player.applyHit(hit);
            }
        }
        updateRemoteHero(delta);
        world.update(delta);
        player.update(delta, mapCamera.camera);
        mapCamera.follow(player.getX(), player.getY(), tileMap);
        batch.setProjectionMatrix(mapCamera.camera.combined);

        // Send at 20 Hz, regardless of how often the screen is drawn.
        sendTimer += delta;
        if (sendTimer >= SEND_INTERVAL_SECONDS) {
            sendTimer %= SEND_INTERVAL_SECONDS;
            if (playerId != 0) {
                PlayerState state = player.networkState(playerId);
                networking.sendPosition(json.toJson(state));
                if (playerId == Networking.HOST_PLAYER_ID) {
                    networking.sendEnemyState(world.captureEnemyState());
                }
            }
        }

        batch.begin();
        tileMap.draw(batch, mapCamera.camera, row -> {
            world.drawRowFloor(batch, row);
            if (remoteHero != null && remoteHero.getRow() == row) {
                remoteHero.draw(batch);
            }
            if (player.getRow() == row) player.draw(batch);
            world.drawRowAir(batch, row);
        });
        batch.end();
    }

    private void updateRemoteHero(float delta) {
        if (!networking.sampleRemoteState(remote)) {
            removeRemoteHero();
            return;
        }
        if (remoteHero == null || remoteHero.getHeroClass() != remote.heroClass) {
            removeRemoteHero();
            remoteHero = new Hero(remote.heroClass, tileMap, world, tileMap.getPlayerSpawns().get(0));
            remoteHero.setHitListener(networking::sendHeroHit);
            world.addHero(remoteHero);
        }
        remoteHero.updateRemoteAttacks(delta);
        PlayerState attack = networking.pollRemoteAttack();
        while (attack != null) {
            remoteHero.playRemoteAttack(attack);
            attack = networking.pollRemoteAttack();
        }
        remoteHero.applyNetworkState(remote);
    }

    private void removeRemoteHero() {
        if (remoteHero != null) {
            world.removeHero(remoteHero);
            remoteHero.dispose();
            remoteHero = null;
        }
    }

    @Override
    public void hide() {
        dispose();
    }

    @Override
    public void dispose() {
        networking.dispose();
        Gdx.graphics.setTitle("Hex Machina");
        Gdx.graphics.setSystemCursor(Cursor.SystemCursor.Arrow);
        crosshair.dispose();
        removeRemoteHero();
        player.dispose();
        world.dispose();
        tileMap.dispose();
        batch.dispose();
    }
}
