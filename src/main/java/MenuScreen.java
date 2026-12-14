import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.FitViewport;

public class MenuScreen extends ScreenAdapter {
    private static final float VIEW_W = 640f;
    private static final float VIEW_H = 360f;
    private static final float FADE_TIME = 0.6f;
    private static final float FIRST_ITEM_Y = 190f; // baseline of the first option
    private static final float ITEM_SPACING = 28f;

    private enum Option {
        SINGLE("Play Single Player Game"),
        COOP("Play Cooperative Game"),
        CONTROLS("Controls"),
        CHEATS("Cheats"),
        SETTINGS("Settings"),
        QUIT("Quit");

        final String label;
        Option(String label) { this.label = label; }
    }

    private static final Option[] OPTIONS = Option.values();

    private static final Color SELECTED = new Color(1f, 0.82f, 0.35f, 1f);
    private static final Color NORMAL = new Color(0.75f, 0.75f, 0.78f, 1f);

    private final Main game;
    private final FitViewport viewport = new FitViewport(VIEW_W, VIEW_H);
    private final SpriteBatch batch = new SpriteBatch();
    private final BitmapFont font;
    private final Texture floor = new Texture(Gdx.files.internal("tiles/floor.png"));
    private final Texture glow = new Texture(Gdx.files.internal("objects/torch_glow.png"));
    private final Texture pixel;
    private final GlyphLayout layout = new GlyphLayout();
    private final Vector2 mouse = new Vector2();
    private float time;
    private int selected;

    public MenuScreen(Main game) {
        this.game = game;

        // A pixel font exported from Hiero
         font = new BitmapFont(Gdx.files.internal("ui/Press_Start_2P.fnt"));
         font.getRegion().getTexture().setFilter(Texture.TextureFilter.Nearest, Texture.TextureFilter.Nearest);
        Pixmap white = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
        white.setColor(Color.WHITE);
        white.fill();
        pixel = new Texture(white);
        white.dispose();
    }

    @Override
    public void resize(int width, int height) {
        viewport.update(width, height, true);
    }

    @Override
    public void render(float delta) {
        time += delta;
        if (handleInput()) return;

        ScreenUtils.clear(0.05f, 0.05f, 0.07f, 1);
        viewport.apply();
        batch.setProjectionMatrix(viewport.getCamera().combined);
        batch.begin();
        drawBackground();
        drawTitle();
        drawOptions();
        drawFade();
        batch.end();
    }

    private boolean handleInput() {
        if (Gdx.input.isKeyJustPressed(Input.Keys.ESCAPE)) {
            Gdx.app.exit();
            return true;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.DOWN) || Gdx.input.isKeyJustPressed(Input.Keys.S)) {
            selected = (selected + 1) % OPTIONS.length;
        }
        if (Gdx.input.isKeyJustPressed(Input.Keys.UP) || Gdx.input.isKeyJustPressed(Input.Keys.W)) {
            selected = (selected + OPTIONS.length - 1) % OPTIONS.length;
        }

        // The mouse only takes over the selection when it actually moves, so it doesn't fight the keyboard.
        viewport.unproject(mouse.set(Gdx.input.getX(), Gdx.input.getY()));
        int hovered = optionAt(mouse.x, mouse.y);
        if (hovered >= 0 && (Gdx.input.getDeltaX() != 0 || Gdx.input.getDeltaY() != 0)) selected = hovered;

        boolean clicked = Gdx.input.justTouched() && hovered >= 0;
        if (clicked) selected = hovered;
        if (clicked || Gdx.input.isKeyJustPressed(Input.Keys.ENTER) || Gdx.input.isKeyJustPressed(Input.Keys.SPACE)) {
            return activate(OPTIONS[selected]);
        }
        return false;
    }

    private boolean activate(Option option) {
        switch (option) {
            case SINGLE -> {
                game.setScreen(new ClassSelectScreen(game, 1));
                return true;
            }
            case COOP -> {
                game.setScreen(new ClassSelectScreen(game, 2));
                return true;
            }
            case QUIT -> {
                Gdx.app.exit();
                return true;
            }
            default -> {
                return false; // not built yet, stay on the menu
            }
        }
    }

    /** Which option the point (x, y) is over, or -1. */
    private int optionAt(float x, float y) {
        for (int i = 0; i < OPTIONS.length; i++) {
            String text = i == selected ? "> " + OPTIONS[i].label + " <" : OPTIONS[i].label;
            layout.setText(font, text);
            float baseline = FIRST_ITEM_Y - i * ITEM_SPACING;
            float left = (VIEW_W - layout.width) / 2f - 8f;
            if (x >= left && x <= left + layout.width + 16f
                    && y >= baseline - layout.height - 6f && y <= baseline + 6f) {
                return i;
            }
        }
        return -1;
    }

    private void drawBackground() {
        // Tiled dungeon floor, darkened
        batch.setColor(0.28f, 0.28f, 0.34f, 1f);
        for (int row = 0; row * TileMap.TILE_SIZE < VIEW_H; row++) {
            for (int col = 0; col * TileMap.TILE_SIZE < VIEW_W; col++) {
                batch.draw(floor, col * TileMap.TILE_SIZE, row * TileMap.TILE_SIZE);
            }
        }
        // Soft dark bands at the top and bottom edges as a cheap vignette
        batch.setColor(0f, 0f, 0f, 0.55f);
        batch.draw(pixel, 0, 0, VIEW_W, 40f);
        batch.draw(pixel, 0, VIEW_H - 40f, VIEW_W, 40f);

        // Two flickering torch glows, added on top
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE);
        for (int i = 0; i < 2; i++) {
            float flicker = 0.75f + 0.15f * MathUtils.sin(time * 7f + i * 2f) + 0.1f * MathUtils.sin(time * 13f + i);
            batch.setColor(1f, 1f, 1f, flicker);
            float cx = i == 0 ? 120f : VIEW_W - 120f;
            batch.draw(glow, cx - glow.getWidth() / 2f, 250f - glow.getHeight() / 2f);
        }
        batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        batch.setColor(Color.WHITE);
    }

    private void drawTitle() {
        float bob = Math.round(MathUtils.sin(time * 2f) * 2f); // whole pixels, so it stays crisp
        float y = VIEW_H - 55f + bob;
        font.getData().setScale(3f);
        font.setColor(0f, 0f, 0f, 0.8f);
        font.draw(batch, "HEX MACHINA", 3f, y - 3f, VIEW_W, Align.center, false); // drop shadow
        font.setColor(0.45f, 0.9f, 1f, 1f);
        font.draw(batch, "HEX MACHINA", 0f, y, VIEW_W, Align.center, false);
        font.getData().setScale(1f);
    }

    private void drawOptions() {
        //font.setColor(NORMAL);
        //font.draw(batch, "CHOOSE YOUR HERO", 0f, FIRST_ITEM_Y + 36f, VIEW_W, Align.center, false);
        for (int i = 0; i < OPTIONS.length; i++) {
            boolean on = i == selected;
            String text = on ? "> " + OPTIONS[i].label + " <" : OPTIONS[i].label;
            float baseline = FIRST_ITEM_Y - i * ITEM_SPACING;
            font.setColor(0f, 0f, 0f, 0.8f);
            font.draw(batch, text, 1f, baseline - 1f, VIEW_W, Align.center, false);
            font.setColor(on ? SELECTED : NORMAL);
            font.draw(batch, text, 0f, baseline, VIEW_W, Align.center, false);
        }
        //font.setColor(0.5f, 0.5f, 0.55f, 1f);
        //font.draw(batch, "W/S or mouse to choose  -  ENTER or click to start", 0f, 22f, VIEW_W, Align.center, false);
    }

    private void drawFade() {
        float alpha = 1f - Math.min(1f, time / FADE_TIME);
        if (alpha <= 0f) return;
        batch.setColor(0f, 0f, 0f, alpha);
        batch.draw(pixel, 0, 0, VIEW_W, VIEW_H);
        batch.setColor(Color.WHITE);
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
        glow.dispose();
        pixel.dispose();
    }
}