import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.glutils.HdpiUtils;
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
    private final Hero[] remoteHeroes = new Hero[Networking.MAX_PLAYERS + 1];
    private int previousPlayerId;
    private String networkStatus;
    private float statusTime;
    private float sendTimer;
    // the HUD: the panels in the corners, and the console the cheats are typed into (backtick opens it)
    private final HUD hud = new HUD(16);
    private final PowerupPanel powerupPanel = new PowerupPanel(hud);
    private final StatusPanels statusPanels = new StatusPanels(hud, tileMap);
    private final ControlsPanel controlsPanel = new ControlsPanel(hud);
    private final Cheats cheats;
    private final DungeonExit dungeonExit;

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
        player.setPowerupListener(powerupPanel::announce);
        world.setWeaponRequests(networking::sendWeapon);
        world.setLootSender(networking::sendLoot);
        cheats = new Cheats(hud, world, tileMap, player, networking);
        dungeonExit = new DungeonExit(tileMap, world.getBosses());
    }

    @Override
    public void show() {
        SoundCue.RESPAWN.play();
    }

    @Override
    public void resize(int width, int height) {
        if (width == 0 || height == 0) return; // minimized
        // Clear the menu's letterboxing when the game windows are tiled side by side.
        HdpiUtils.glViewport(0, 0, width, height);
        mapCamera.resize(width, height);
        hud.resize(width, height, mapCamera.getScale());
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
        // While the console is open the keys are for typing, not for the game.
        boolean keysFree = !hud.blocksKeys();
        if (keysFree && Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            game.setScreen(new MenuScreen(game));
            SoundCue.MENU_SELECT.play();
            return;
        }
        if (keysFree && Gdx.input.isKeyJustPressed(Input.Keys.C)) controlsPanel.toggle();
        if (keysFree && Gdx.input.isKeyJustPressed(Input.Keys.H)) {
            networking.host();
        }
        if (keysFree && Gdx.input.isKeyJustPressed(Input.Keys.J)) {
            networking.connect();
        }
        player.setControlsLocked(hud.isOpen());

        String status = networking.getStatus();
        if (!status.equals(networkStatus)) {
            statusTime = 5f;
            networkStatus = status;
            Gdx.graphics.setTitle("Hex Machina | " + status);
            Gdx.app.log("Networking", status);
        }

        ScreenUtils.clear(0.24f, 0.26f, 0.28f, 1);
        int playerId = networking.getLocalPlayerId();
        boolean client = Networking.isClient(playerId);
        if (client && playerId != previousPlayerId && playerId <= tileMap.getPlayerSpawns().size()) {
            player.setSpawn(tileMap.getPlayerSpawns().get(playerId - 1));
        }
        previousPlayerId = playerId;
        SoundCue.setListener(player.getX(), player.getY());
        if (networking.pollSpawn()) SoundCue.RESPAWN.play();
        world.setEnemyReplica(client);
        if (client) {
            EnemyWorldState enemies = networking.pollEnemyState();
            if (enemies != null) world.applyEnemyState(enemies);
            HeroHit hit;
            while ((hit = networking.pollHeroHit()) != null) {
                player.applyHit(hit);
            }
        }
        for (int id = 1; id <= Networking.MAX_PLAYERS; id++) {
            if (id == playerId) continue;
            updateWeapons(id);
            updateLoot(id);
            updateRemoteHero(id, delta);
        }
        powerupPanel.update(delta);
        cheats.update();
        world.update(delta);
        player.update(delta, mapCamera.camera);
        dungeonExit.update(delta, player, remoteHeroes);
        if (dungeonExit.isLeft()) {
            game.setScreen(new VictoryScreen(game, dungeonExit.getRunTime()));
            return;
        }
        mapCamera.follow(player.getX(), player.getY(), tileMap);
        batch.setProjectionMatrix(mapCamera.camera.combined);

        // Send at 20 Hz, regardless of how often the screen is drawn.
        sendTimer += delta;
        if (sendTimer >= SEND_INTERVAL_SECONDS) {
            sendTimer %= SEND_INTERVAL_SECONDS;
            if (playerId != 0 && networking.hasPeers()) {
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
            for (Hero other : remoteHeroes) {
                if (other != null && other.getRow() == row) other.draw(batch);
            }
            if (player.getRow() == row) player.draw(batch);
            world.drawRowAir(batch, row);
        });
        cheats.drawWorld(batch);
        batch.end();

        hud.project(batch);
        batch.begin();
        statusPanels.draw(batch, player, remoteHeroes, playerId, dungeonExit.getLabel());
        powerupPanel.draw(batch, player);
        controlsPanel.draw(batch, player);
        statusTime -= delta;
        if (statusTime > 0 && !hud.isOpen()) {
            float width = hud.art.width(networkStatus) + 16;
            float x = Math.round((hud.getViewWidth() - width) / 2f);
            float y = hud.getViewHeight() - 25;
            hud.art.panel(batch, x, y, width, 21);
            hud.art.text(batch, networkStatus, x + 8, y + 14, HudArt.ACCENT);
        }
        hud.draw(batch);
        if (dungeonExit.getFade() > 0f) hud.art.box(batch, 0, 0, hud.getViewWidth(), hud.getViewHeight(), dungeonExit.getFadeColor());
        batch.end();
    }

    private void updateLoot(int senderId) {
        LootMessage message;
        while ((message = networking.pollLoot(senderId)) != null) {
            if (message.kind == LootMessage.Kind.GIVE) player.applyPowerup(message.powerup);
            else world.answerLootRequest(message);
        }
    }

    // Only the guest who requested a pickup should receive it.
    private void updateWeapons(int senderId) {
        WeaponMessage message;
        while ((message = networking.pollWeapon(senderId)) != null) {
            if (message.kind == WeaponMessage.Kind.GIVE) {
                player.swapWeapon(message.weapon);
            } else {
                Weapon given = world.answerWeaponRequest(message);
                if (given != null) networking.sendWeapon(senderId, WeaponMessage.give(given));
            }
        }
    }

    private void updateRemoteHero(int id, float delta) {
        if (!networking.sampleRemoteState(id, remote)) {
            removeRemoteHero(id);
            return;
        }

        Hero other = remoteHeroes[id];
        if (other == null || other.getHeroClass() != remote.heroClass) {
            removeRemoteHero(id);
            int spawnIndex = id <= tileMap.getPlayerSpawns().size() ? id - 1 : 0;
            other = new Hero(remote.heroClass, tileMap, world, tileMap.getPlayerSpawns().get(spawnIndex));
            other.setHitListener(hit -> networking.sendHeroHit(id, hit));
            other.setPowerupListener(powerup -> networking.sendLoot(id, LootMessage.give(powerup)));
            world.addHero(other);
            remoteHeroes[id] = other;
        }

        other.updateRemoteAttacks(delta);
        PlayerState attack;
        while ((attack = networking.pollRemoteAttack(id)) != null) {
            other.playRemoteAttack(attack);
        }
        other.applyNetworkState(remote);
        other.updateMotion(delta);
    }

    private void removeRemoteHero(int id) {
        Hero other = remoteHeroes[id];
        if (other == null) return;
        world.removeHero(other);
        other.dispose();
        remoteHeroes[id] = null;
    }

    @Override
    public void hide() {
        dispose();
    }

    @Override
    public void dispose() {
        SoundCue.stopAll();
        networking.dispose();
        hud.dispose();
        statusPanels.dispose();
        Gdx.graphics.setTitle("Hex Machina");
        Gdx.graphics.setSystemCursor(Cursor.SystemCursor.Arrow);
        crosshair.dispose();
        for (int id = 1; id <= Networking.MAX_PLAYERS; id++) removeRemoteHero(id);
        player.dispose();
        world.dispose();
        tileMap.dispose();
        batch.dispose();
    }
}
