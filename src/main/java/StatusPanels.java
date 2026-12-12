import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.GridPoint2;

import java.util.EnumMap;

/**
 * The part of the HUD seen while playing
 *
 * - bottom left panel: your character's face, health, and pictures of your weapon and off-hand;
 * - top left panel, the rest of the party: the other player's characters', class, player number and health;
 * - top right panel, or the stage: which boss the party is on, and a key for each gate, lit once the key
 *   that opens it has been picked up.
 */
public class StatusPanels {
    private static final float MARGIN = 4f; // map pixels between a panel and the edge of the view
    // you
    private static final float YOU_HEIGHT = 37f;
    private static final float FACE_SLOT = 28f;
    private static final int FACE_WIDTH = 24; // the face is cropped from the standing frame facing the camera:
    private static final int FACE_HEIGHT = 25;
    private static final int FACE_X = 4; // this far in from its left edge,
    private static final int FACE_Y = 2; // and this far down from its top
    private static final float INFO_X = 36f; // where the name, the bar and the number start, from the panel's left
    private static final float BAR_WIDTH = 62f;
    private static final float BAR_HEIGHT = 6f;
    private static final float WEAPON_SLOT_WIDTH = 53f; // wide enough for a staff lying flat
    private static final float GEAR_SLOT = 29f; // tall enough for a bow standing up
    private static final float GEAR_GAP = 4f;
    // the party
    private static final float PARTY_WIDTH = 96f;
    private static final float PARTY_HEIGHT = 24f;
    private static final float PARTY_FACE_SLOT = 18f;
    private static final int PARTY_FACE_SIZE = 16;
    private static final float PARTY_BAR_WIDTH = 66f;
    private static final float PARTY_BAR_HEIGHT = 5f;
    // the stage
    private static final float STAGE_HEIGHT = 24f;
    private static final float KEY_SLOT_WIDTH = 22f;
    private static final float KEY_SLOT_HEIGHT = 16f;
    private static final Color KEY_MISSING = new Color(0.16f, 0.18f, 0.25f, 1f); // a key not yet found: its shape, dark

    private final HUD hud;
    private final HudArt art;
    private final TileMap tileMap;
    private final EnumMap<HeroClass, Texture> heroTextures = new EnumMap<>(HeroClass.class);
    private final EnumMap<HeroClass, TextureRegion> faces = new EnumMap<>(HeroClass.class);
    private final EnumMap<HeroClass, TextureRegion> partyFaces = new EnumMap<>(HeroClass.class);
    private final EnumMap<Weapon, TextureRegion> weaponIcons = new EnumMap<>(Weapon.class);
    private final EnumMap<OffHand, TextureRegion> offHandIcons = new EnumMap<>(OffHand.class);
    private final Texture keyTexture;

    public StatusPanels(HUD hud, TileMap tileMap) {
        this.hud = hud;
        this.art = hud.art;
        this.tileMap = tileMap;
        for (HeroClass heroClass : HeroClass.values()) {
            Texture texture = new Texture(Gdx.files.internal(heroClass.spriteFile));
            heroTextures.put(heroClass, texture);
            faces.put(heroClass, new TextureRegion(texture, FACE_X, FACE_Y, FACE_WIDTH, FACE_HEIGHT));
            int partyInset = (FACE_WIDTH - PARTY_FACE_SIZE) / 2;
            partyFaces.put(heroClass, new TextureRegion(texture, FACE_X + partyInset, FACE_Y, PARTY_FACE_SIZE, PARTY_FACE_SIZE));
        }
        for (Weapon weapon : Weapon.values()) weaponIcons.put(weapon, loadIcon(weapon.groundFile));
        for (OffHand offHand : OffHand.values()) offHandIcons.put(offHand, loadIcon(offHand.groundFile));
        keyTexture = new Texture(Gdx.files.internal("objects/boss_key.png"));
    }

    /**
     * Draws the panels. other is the other player's hero, or null when playing alone;
     * localPlayerId is this computer's player number (0 alone).
     */
    public void draw(SpriteBatch batch, Hero player, Hero other, int localPlayerId) {
        draw(batch, player, other, localPlayerId, null);
    }

    /** The same, with label (if not null) in place of the stage number. */
    public void draw(SpriteBatch batch, Hero player, Hero other, int localPlayerId, String label) {
        drawYou(batch, player);
        if (other != null) {
            int otherNumber = localPlayerId == Networking.CLIENT_PLAYER_ID ? Networking.HOST_PLAYER_ID : Networking.CLIENT_PLAYER_ID;
            drawPartyMember(batch, other, otherNumber, MARGIN, hud.getViewHeight() - MARGIN - PARTY_HEIGHT);
        }
        drawStage(batch, label);
    }

    private void drawYou(SpriteBatch batch, Hero player) {
        float width = INFO_X + BAR_WIDTH + GEAR_GAP + WEAPON_SLOT_WIDTH + GEAR_GAP + GEAR_SLOT + GEAR_GAP;
        float x = MARGIN;
        float y = MARGIN;
        float top = y + YOU_HEIGHT;
        art.panel(batch, x, y, width, YOU_HEIGHT);
        art.slot(batch, x + 4, y + 4, FACE_SLOT, GEAR_SLOT);
        batch.draw(faces.get(player.getHeroClass()), x + 4 + (FACE_SLOT - FACE_WIDTH) / 2f, y + 4 + (GEAR_SLOT - FACE_HEIGHT) / 2f);
        String name = className(player.getHeroClass());
        float nameEnd = art.text(batch, name, x + INFO_X, top - 7, HudArt.TEXT);
        art.text(batch, "you", nameEnd + 4, top - 7, HudArt.DIM_TEXT);
        art.bar(batch, x + INFO_X, top - 17 - BAR_HEIGHT, BAR_WIDTH, BAR_HEIGHT, player.getHealth() / Hero.MAX_HEALTH, HudArt.HEALTH);
        art.text(batch, Math.round(Math.max(0f, player.getHealth())) + "/" + Math.round(Hero.MAX_HEALTH), x + INFO_X, top - 26, HudArt.DIM_TEXT);

        float weaponX = x + INFO_X + BAR_WIDTH + GEAR_GAP;
        art.slot(batch, weaponX, y + 4, WEAPON_SLOT_WIDTH, GEAR_SLOT);
        if (player.getWeapon() != null) drawIcon(batch, weaponIcons.get(player.getWeapon()), weaponX, y + 4, WEAPON_SLOT_WIDTH, GEAR_SLOT);
        float offHandX = weaponX + WEAPON_SLOT_WIDTH + GEAR_GAP;
        art.slot(batch, offHandX, y + 4, GEAR_SLOT, GEAR_SLOT);
        if (player.getOffHand() != null) drawIcon(batch, offHandIcons.get(player.getOffHand()), offHandX, y + 4, GEAR_SLOT, GEAR_SLOT);
    }

    private void drawPartyMember(SpriteBatch batch, Hero hero, int playerNumber, float x, float y) {
        float top = y + PARTY_HEIGHT;
        art.panel(batch, x, y, PARTY_WIDTH, PARTY_HEIGHT);
        art.slot(batch, x + 3, y + 3, PARTY_FACE_SLOT, PARTY_FACE_SLOT);
        batch.draw(partyFaces.get(hero.getHeroClass()), x + 4, y + 4);
        float nameEnd = art.text(batch, className(hero.getHeroClass()), x + 24, top - 4, HudArt.TEXT);
        art.text(batch, "P" + playerNumber, nameEnd + 4, top - 4, HudArt.DIM_TEXT);
        art.bar(batch, x + 24, y + 5, PARTY_BAR_WIDTH, PARTY_BAR_HEIGHT, hero.getHealth() / Hero.MAX_HEALTH, HudArt.HEALTH);
    }

    /** The stage the party is on, counted from the gates opened so far, and a key for each gate. */
    private void drawStage(SpriteBatch batch, String label) {
        int keys = tileMap.getGates().size();
        int found = 0;
        for (GridPoint2 gate : tileMap.getGates()) {
            if (tileMap.isGateUnlocked(gate)) found++;
        }
        int stages = Math.max(1, tileMap.getBossSpawns().size());
        String stage = label != null ? label : "STAGE " + Math.min(stages, found + 1);
        float keysWidth = keys * (KEY_SLOT_WIDTH + 1) - 1;
        float width = 5 + art.width(stage) + 6 + keysWidth + 4;
        float x = hud.getViewWidth() - MARGIN - width;
        float y = hud.getViewHeight() - MARGIN - STAGE_HEIGHT;
        art.panel(batch, x, y, width, STAGE_HEIGHT);
        art.text(batch, stage, x + 5, y + STAGE_HEIGHT - 8, HudArt.TEXT);
        float slotsX = x + width - 4 - keysWidth;
        for (int i = 0; i < keys; i++) {
            float slotX = slotsX + i * (KEY_SLOT_WIDTH + 1);
            art.slot(batch, slotX, y + 4, KEY_SLOT_WIDTH, KEY_SLOT_HEIGHT);
            if (i >= found) batch.setColor(KEY_MISSING);
            batch.draw(keyTexture, Math.round(slotX + (KEY_SLOT_WIDTH - keyTexture.getWidth()) / 2f),
                    Math.round(y + 4 + (KEY_SLOT_HEIGHT - keyTexture.getHeight()) / 2f));
            batch.setColor(Color.WHITE);
        }
    }

    /** Loads the picture of something without its shadow and cut down to the thing itself. */
    private static TextureRegion loadIcon(String file) {
        Pixmap picture = new Pixmap(Gdx.files.internal(file));
        picture.setBlending(Pixmap.Blending.None);
        int left = picture.getWidth();
        int right = 0;
        int top = picture.getHeight();
        int bottom = 0;
        for (int y = 0; y < picture.getHeight(); y++) {
            for (int x = 0; x < picture.getWidth(); x++) {
                int color = picture.getPixel(x, y);
                int alpha = color & 0xff;
                // the shadow is see-through black; a glow is see-through too, but colored
                if (alpha == 0 || (alpha < 255 && color >>> 8 == 0)) {
                    picture.drawPixel(x, y, 0);
                    continue;
                }
                left = Math.min(left, x);
                right = Math.max(right, x + 1);
                top = Math.min(top, y);
                bottom = Math.max(bottom, y + 1);
            }
        }
        Texture texture = new Texture(picture);
        picture.dispose();
        return new TextureRegion(texture, left, top, right - left, bottom - top);
    }

    /** Draws a picture in the middle of a slot. */
    private void drawIcon(SpriteBatch batch, TextureRegion icon, float slotX, float slotY, float slotWidth, float slotHeight) {
        batch.draw(icon, Math.round(slotX + (slotWidth - icon.getRegionWidth()) / 2f),
                Math.round(slotY + (slotHeight - icon.getRegionHeight()) / 2f));
    }

    private static String className(HeroClass heroClass) {
        String name = heroClass.name();
        return name.charAt(0) + name.substring(1).toLowerCase();
    }

    public void dispose() {
        for (Texture texture : heroTextures.values()) texture.dispose();
        for (TextureRegion icon : weaponIcons.values()) icon.getTexture().dispose();
        for (TextureRegion icon : offHandIcons.values()) icon.getTexture().dispose();
        keyTexture.dispose();
    }
}
