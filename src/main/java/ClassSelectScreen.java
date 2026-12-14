
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.FitViewport;

public class ClassSelectScreen extends ScreenAdapter {
    private static final float VIEW_W = 640f;
    private static final float VIEW_H = 360f;
    private static final float CARD_W = 110f;
    private static final float CARD_H = 160f;
    private static final float CARD_Y = 90f;      // bottom of the cards
    private static final float CARD_GAP = 30f;
    private static final int SPRITE_W = 32;
    private static final int SPRITE_H = 48;
    private static final float SPRITE_SCALE = 2f;

    private static final HeroClass[] CLASSES = HeroClass.values();
    private static final String[] NAMES = {"KNIGHT", "MAGE", "RANGER"}; // same order as HeroClass
    private static final Color SELECTED = new Color(1f, 0.82f, 0.35f, 1f);
    private static final Color NORMAL = new Color(0.75f, 0.75f, 0.78f, 1f);

    private final Main game;
    private final int players;
    private final HeroClass[] picks;
    private int pickIndex;   // which player is choosing
    private int selected;

    private final FitViewport viewport = new FitViewport(VIEW_W, VIEW_H);
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font;
    private final Texture floor = new Texture(Gdx.files.internal("tiles/floor.png"));
    private final Texture pixel;
    private final Texture[] heroTextures = new Texture[CLASSES.length];
    private final TextureRegion[] heroFrames = new TextureRegion[CLASSES.length];
    private final Vector2 mouse = new Vector2();

    public ClassSelectScreen(Main game, int players) {
        this.game = game;
        this.players = players;
        this.picks = new HeroClass[players];

        font = new BitmapFont(Gdx.files.internal("ui/Press_Start_2P.fnt"));
        font.getRegion().getTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);

        Pixmap white = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        white.setColor(Color.WHITE);
        white.fill();
        pixel = new Texture(white);
        white.dispose();

        // The first frame of each hero's standing strip is the one facing the camera.
        for (int i = 0; i < CLASSES.length; i++) {
            heroTextures[i] = new Texture(Gdx.files.internal(CLASSES[i].spriteFile));
            heroTextures[i].setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
            heroFrames[i] = new TextureRegion(heroTextures[i], 0, 0, SPRITE_W, SPRITE_H);
        }
    }

    private float cardX(int i) {
        float total = CLASSES.length * CARD_W + (CLASSES.length - 1) * CARD_GAP;
        return (VIEW_W - total) / 2f + i * (CARD_W + CARD_GAP);
    }

    private int cardAt(float x, float y) {
        if (y < CARD_Y || y > CARD_Y + CARD_H) return -1;
        for (int i = 0; i < CLASSES.length; i++) {
            if (x >= cardX(i) && x <= cardX(i) + CARD_W) return i;
        }
        return -1;
    }

    @Override
    public void resize(int width, int height) {
        viewport.update(width, height, true);
    }

    @Override
    public void render(float delta) {
        if (handleInput()) return; // the screen was switched; don't draw with disposed resources

        ScreenUtils.clear(0.05f, 0.05f, 0.07f, 1);
        viewport.apply();
        batch.setProjectionMatrix(viewport.getCamera().combined);
        batch.begin();
        drawBackground();
        drawHeader();
        drawCards();
        batch.end();
    }

    /** Returns true if this screen was left. */
    private boolean handleInput() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            if (pickIndex > 0) {
                pickIndex--; // go back to the previous player's pick
                return false;
            }
            game.setScreen(new MenuScreen(game));
            return true;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.RIGHT) || Gdx.input.isKeyJustPressed(Input.Keys.D)) {
            selected = (selected + 1) % CLASSES.length;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.LEFT) || Gdx.input.isKeyJustPressed(Input.Keys.A)) {
            selected = (selected + CLASSES.length - 1) % CLASSES.length;
        }

        viewport.unproject(mouse.set(Gdx.input.getX(), Gdx.input.getY()));
        int hovered = cardAt(mouse.x, mouse.y);
        if (hovered >= 0 && (Gdx.input.getDeltaX() != 0 || Gdx.input.getDeltaY() != 0)) selected = hovered;

        boolean clicked = Gdx.input.isButtonJustPressed(Input.Buttons.LEFT) && hovered >= 0;
        if (clicked) selected = hovered;
        if (clicked || Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
            return confirm();
        }
        return false;
    }

    private boolean confirm() {
        picks[pickIndex] = CLASSES[selected];
        pickIndex++;
        if (pickIndex < players) return false; // the next player picks

        // TODO co-op: pass picks[1] to a second Hero once GameScreen supports two players.
        game.setScreen(new GameScreen(game, picks[0]));
        return true;
    }

    private void drawBackground() {
        batch.setColor(0.28f, 0.28f, 0.34f, 1f);
        for (int row = 0; row * TileMap.TILE_SIZE < VIEW_H; row++) {
            for (int col = 0; col * TileMap.TILE_SIZE < VIEW_W; col++) {
                batch.draw(floor, col * TileMap.TILE_SIZE, row * TileMap.TILE_SIZE);
            }
        }
        batch.setColor(0f, 0f, 0f, 0.55f);
        batch.draw(pixel, 0, 0, VIEW_W, VIEW_H);
        batch.setColor(Color.WHITE);
    }

    private void drawHeader() {
        String title = players > 1 ? "PLAYER " + (pickIndex + 1) + " - CHOOSE YOUR HERO" : "CHOOSE YOUR HERO";
        font.setColor(0f, 0f, 0f, 0.8f);
        font.draw(batch, title, 1f, VIEW_H - 40f - 1f, VIEW_W, Align.center, false);
        font.setColor(0.45f, 0.9f, 1f, 1f);
        font.draw(batch, title, 0f, VIEW_H - 40f, VIEW_W, Align.center, false);

        font.setColor(0.5f, 0.5f, 0.55f, 1f);
        font.draw(batch, "A/D or mouse - ENTER or click - ESC back", 0f, 30f, VIEW_W, Align.center, false);
    }

    private void drawCards() {
        for (int i = 0; i < CLASSES.length; i++) {
            boolean on = i == selected;
            float x = cardX(i);

            // border, then the card on top of it
            batch.setColor(on ? SELECTED : NORMAL);
            batch.draw(pixel, x - 2f, CARD_Y - 2f, CARD_W + 4f, CARD_H + 4f);
            batch.setColor(0.08f, 0.08f, 0.11f, 1f);
            batch.draw(pixel, x, CARD_Y, CARD_W, CARD_H);

            // the hero, centered, a little brighter when selected
            float w = SPRITE_W * SPRITE_SCALE;
            float h = SPRITE_H * SPRITE_SCALE;
            batch.setColor(on ? Color.WHITE : new Color(0.7f, 0.7f, 0.7f, 1f));
            batch.draw(heroFrames[i], Math.round(x + (CARD_W - w) / 2f), CARD_Y + 40f, w, h);
            batch.setColor(Color.WHITE);

            font.setColor(on ? SELECTED : NORMAL);
            font.draw(batch, NAMES[i], x, CARD_Y + 28f, CARD_W, Align.center, false);
        }
    }

    @Override
    public void hide() {
        dispose();
    }

    @Override
    public void dispose() {
        batch.dispose();
        font.dispose();
        floor.dispose();
        pixel.dispose();
        for (Texture texture : heroTextures) texture.dispose();
    }
}