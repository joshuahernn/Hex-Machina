import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Music;
import com.badlogic.gdx.utils.Disposable;

import java.util.Locale;

/** Stream one arena theme at a time, following the local player in co-op. */
public class ArenaMusic implements Disposable {
    private static final float VOLUME = 0.22f;
    private static final float FADE_SECONDS = 0.75f;
    private BossType playing;
    private Music track;
    private float volume;

    public void update(BossType arena, float intensity, float delta) {
        if (track == null) {
            if (arena == null || Gdx.audio == null) return;
            track = Gdx.audio.newMusic(Gdx.files.internal("music/" + arena.name().toLowerCase(Locale.ROOT) + ".ogg"));
            track.setLooping(true);
            track.setVolume(0f);
            track.play();
            playing = arena;
        }

        float target = arena == playing ? VOLUME * intensity : 0f;
        float step = VOLUME * delta / FADE_SECONDS;
        if (volume < target) volume = Math.min(target, volume + step);
        else volume = Math.max(target, volume - step);
        track.setVolume(volume);
        if (volume == 0f && target == 0f) dispose();
    }

    @Override
    public void dispose() {
        if (track != null) track.dispose();
        track = null;
        playing = null;
        volume = 0f;
    }
}
