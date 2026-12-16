import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Sound;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.utils.TimeUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Short effects shared by the menu, dungeon and victory screen. Positions are in map pixels. */
public enum SoundCue {
    IRON_SWORD(0.54f), HEX_BLADE(0.55f), MACHINA_BLADE(0.56f),
    QUICK_SWING(0.36f), BLADE_EQUIP(0.38f),
    SHORT_BOW(0.52f), HEX_BOW(0.38f), MACHINA_BOW(0.42f), BOW_DRAW(0.24f),
    OAK_STAFF(0.45f), HEX_STAFF(0.48f), MACHINA_STAFF(0.46f), OAK_STAFF_HEAVY(0.55f),

    STONE_FOOTSTEPS(0.25f, 0.05f), ARMOR_MOVEMENT(0.19f, 0.4f),
    KITE_SHIELD_BLOCK(0.50f), UNARMED_HIT(0.54f), TAKING_DAMAGE(0.44f, 0.12f),
    CHARGE_BUILDING(0.27f), FULLY_CHARGED(0.34f), RESPAWN(0.50f),
    ARROW_IMPACT(0.36f), HIT_ON_METAL(0.23f), PICK_UP_GEAR(0.40f), DROP_A_BLADE(0.32f),

    LANCER(0.44f), GUNNER(0.46f), CASTER(0.34f), ROBOT_DEFEAT(0.46f, 0.10f),
    WARDEN_STRIDE(0.42f), WARDEN_SLAM(0.65f), WARDEN_CRASH(0.68f),
    BOMBARD_WAKE(0.60f), BOMBARD_STRIDE(0.44f, 0.14f),
    BOMBARD_LOCK(0.38f), BOMBARD_LAUNCH(0.50f), BOMBARD_VOLLEY(0.56f, 0.20f),
    BOMBARD_CHARGE(0.45f), BOMBARD_SWEEP(0.53f), BOMBARD_TURN(0.42f),
    BOMBARD_SUMMON(0.58f), BOMBARD_DEFEAT(0.72f),
    ARCHON_WAKE(0.58f), ARCHON_GATHER(0.43f),
    ARCHON_RING(0.59f), ARCHON_SEEKER(0.48f, 0.09f),
    ARCHON_TELEPORT(0.48f), ARCHON_RETURN(0.48f), ARCHON_SUMMON(0.60f), ARCHON_DEFEAT(0.72f),
    MINION_LAND(0.70f, 0.18f), BOSS_WARNING(0.26f, 0.25f),

    BOSS_KEY(0.46f), STONE_GATE(0.38f), CHEST_LID(0.49f), TORCH_AMBIENCE(0.10f),
    MENU_SELECT(0.38f), DUNGEON_CLEAR(0.62f);

    private static final float RANGE = 13f * TileMap.TILE_SIZE;
    private static float listenerX, listenerY;
    private static long torchLoop = -1;
    private static float torchLevel;
    // Four semitones down, original, four semitones up.
    private static final float[] PITCHES = {0.7937f, 1f, 1.2599f};

    private final float volume;
    private final long cooldown;
    private Sound[] sounds;
    private int next;
    private List<Integer> variations;
    private int pitchIndex;
    private int lastVariation = -1;
    private long lastPlay;

    SoundCue(float volume) {
        this(volume, 0.035f);
    }

    SoundCue(float volume, float secondsBetweenPlays) {
        this.volume = volume;
        cooldown = (long) (secondsBetweenPlays * 1_000_000_000L);
    }

    public static void loadAll() {
        if (Gdx.audio == null) return;
        for (SoundCue cue : values()) {
            String path = "sounds/" + cue.name().toLowerCase(Locale.ROOT);
            int count = switch (cue) {
                case STONE_FOOTSTEPS -> 6;
                case BOMBARD_LAUNCH, BOMBARD_SWEEP -> 3;
                default -> 1;
            };
            cue.sounds = new Sound[count];
            for (int i = 0; i < count; i++) {
                String suffix = count == 1 ? "" : "_" + (i + 1);
                cue.sounds[i] = Gdx.audio.newSound(Gdx.files.internal(path + suffix + ".wav"));
            }
        }
    }

    public static void setListener(float x, float y) {
        listenerX = x;
        listenerY = y;
    }

    public static float distanceSquared(float x, float y) {
        return Vector2.dst2(x, y, listenerX, listenerY);
    }

    public void play() {
        play(volume, 0f, 1f);
    }

    public void playAt(float x, float y) {
        playAt(x, y, 1f);
    }

    public void playAt(float x, float y, float scale) {
        playAt(x, y, scale, 1f);
    }

    public void playAt(float x, float y, float scale, float speed) {
        float distance = (float) Math.sqrt(distanceSquared(x, y));
        if (distance >= RANGE) return;
        float gain = Math.min(1f, (RANGE - distance) / (RANGE - 48f));
        play(volume * scale * gain, (x - listenerX) / RANGE, speed);
    }

    private void play(float level, float pan, float speed) {
        if (sounds == null) return;
        // Several targets can be struck on the same frame. Avoid stacking identical sounds.
        long now = TimeUtils.nanoTime();
        if (lastPlay != 0 && now - lastPlay < cooldown) return;
        lastPlay = now;
        switch (this) {
            // These pitches are baked in so the sound lasts exactly as long as the attack.
            case BOMBARD_LAUNCH, BOMBARD_SWEEP -> sounds[nextVariation()].play(level, 1f, pan);
            case IRON_SWORD, HEX_BLADE, MACHINA_BLADE, QUICK_SWING, UNARMED_HIT,
                 SHORT_BOW, HEX_BOW, MACHINA_BOW, OAK_STAFF, OAK_STAFF_HEAVY, HEX_STAFF, MACHINA_STAFF,
                 ARROW_IMPACT, HIT_ON_METAL, LANCER, GUNNER, CASTER, WARDEN_SLAM, WARDEN_CRASH, BOMBARD_VOLLEY, ARCHON_RING,
                 ARCHON_SEEKER, MINION_LAND -> sounds[0].play(level, PITCHES[nextVariation()], pan);
            default -> {
                sounds[next].play(level, speed, pan);
                next = (next + 1) % sounds.length;
            }
        }
    }

    private int nextVariation() {
        if (variations == null) variations = Arrays.asList(0, 1, 2);
        // Use all three before reshuffling. Avoid repeats across groups.
        if (pitchIndex == 0) {
            Collections.shuffle(variations);
            if (variations.get(0) == lastVariation) Collections.swap(variations, 0, 1);
        }
        lastVariation = variations.get(pitchIndex);
        pitchIndex = (pitchIndex + 1) % variations.size();
        return lastVariation;
    }

    public void stop() {
        if (sounds == null) return;
        for (Sound sound : sounds) sound.stop();
        lastPlay = 0;
    }

    /** One fire loop follows the nearest torch even when several are in view. */
    public static void updateTorches(float nearestSquared, float delta) {
        if (TORCH_AMBIENCE.sounds == null) return;
        Sound fire = TORCH_AMBIENCE.sounds[0];
        float reach = 5f * TileMap.TILE_SIZE;
        float target = TORCH_AMBIENCE.volume * Math.max(0f, 1f - nearestSquared / (reach * reach));
        torchLevel = MathUtils.lerp(torchLevel, target, Math.min(1f, delta * 7f));
        if (torchLevel < 0.001f) {
            if (torchLoop != -1) fire.stop(torchLoop);
            torchLoop = -1;
        } else if (torchLoop == -1) {
            torchLoop = fire.loop(torchLevel);
        } else {
            fire.setVolume(torchLoop, torchLevel);
        }
    }

    public static void stopAll() {
        for (SoundCue cue : values()) cue.stop();
        torchLoop = -1;
        torchLevel = 0f;
    }

    public static void disposeAll() {
        stopAll();
        for (SoundCue cue : values()) {
            if (cue.sounds == null) continue;
            for (Sound sound : cue.sounds) sound.dispose();
            cue.sounds = null;
        }
    }
}
