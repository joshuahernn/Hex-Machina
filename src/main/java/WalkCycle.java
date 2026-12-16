import com.badlogic.gdx.math.MathUtils;

/** Robot sprite smoothing and shared step timing for players and robots. */
final class WalkCycle {
    private static final float FRAMES_PER_SECOND = 16f;
    private static final float FADE_SECONDS = 0.08f;
    // The sheet already shifts the torso by these amounts on each frame.
    private static final int[] LIFT = {-1, 0, 1, 0, -1, 0, 1, 0};
    private static final int[] SWAY = {0, 1, 1, 0, 0, -1, -1, 0};

    private float weight;
    int frame;
    float sway, lift, handLift;
    float offsetX, offsetY;

    static float travel(float dx, float dy) {
        return (float) Math.hypot(dx, dy) / 95f;
    }

    static int footfall(float walkTime) {
        return (int) (walkTime * FRAMES_PER_SECOND / 4f);
    }

    void blend(boolean moving, float delta) {
        float step = delta / FADE_SECONDS;
        weight = moving ? Math.min(1f, weight + step) : Math.max(0f, weight - step);
    }

    // Keep the pixel artwork sharp. Interpolate its motion, with the hand trailing one frame.
    void sample(float walkTime, boolean moving, boolean sideView) {
        float phase = walkTime * FRAMES_PER_SECOND % LIFT.length;
        int i = (int) phase;
        int next = (i + 1) % LIFT.length;
        frame = Math.round(phase) % LIFT.length;
        sway = sideView ? 0f : weight * MathUtils.lerp(SWAY[i], SWAY[next], phase - i);
        lift = weight * MathUtils.lerp(LIFT[i], LIFT[next], phase - i);
        handLift = weight * MathUtils.lerp(LIFT[(i + LIFT.length - 1) % LIFT.length], LIFT[i], phase - i);
        offsetX = sway - (moving && !sideView ? SWAY[frame] : 0);
        offsetY = lift - (moving ? LIFT[frame] : 0);
    }
}
