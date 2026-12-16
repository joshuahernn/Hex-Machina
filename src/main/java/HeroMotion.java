import static com.badlogic.gdx.math.MathUtils.*;
import static java.lang.Math.round;

/** Distance drives the feet. The body catches up to a turn before the cloth does. */
final class HeroMotion {
    // Two steps in a 47.5 pixel stride. The first five samples are the planted part of the step.
    private static final float[] REACH = {8, 4, 0, -4, -8, -11, -10, -8, -3, 2, 6, 9};
    private static final float[] RISE = {0, 0, 0, 0, 0, 4, 8, 10, 9, 7, 5, 3};
    private static final float[] ROLL = {-.12f, 0, 0, .06f, .30f, .85f, 1.02f, 1.13f, .90f, .56f, .16f, -.19f};
    private static final float[] BOB = {0, 1, 1, 0, -1, -2};
    static final float DUST_TIME = 13f / 60f;

    private final HeroClass role;
    private float lastX, lastY, lastTime;
    private float directionX, directionY, trailingWeight, guard, busy, clock;
    float weight, vx, vy, trailingX, braking, wave, breath, angle;
    float dustAge = DUST_TIME, dustX, dustY, dustDirection;
    int column, sign, hipY, center, shoulderX, shoulderY, headX, headY;
    boolean side;
    float bodyX, bodyY, handLift, handSway, tilt, shieldX, shieldY;

    HeroMotion(HeroClass role) {
        this.role = role;
        pose(0, 0f, -1f);
    }

    void reset(float x, float y) {
        lastX = x;
        lastY = y;
        weight = trailingWeight = guard = busy = 0f;
        directionX = directionY = vx = vy = trailingX = 0f;
        dustAge = DUST_TIME;
    }

    void update(float dt, float x, float y, int facing, float time, boolean moving,
                boolean blocking, boolean attacking, float swingTime) {
        float dx = x - lastX, dy = y - lastY;
        float distance = (float) Math.hypot(dx, dy);
        if (distance > TileMap.TILE_SIZE) {
            reset(x, y);
        } else if (moving && distance > .001f) {
            directionX = dx / distance;
            directionY = dy / distance;
        }
        // A guest may have the same position on two frames between network updates.
        lastX = x;
        lastY = y;
        float follow = 1f - (float) Math.exp(-dt / .033f);
        float trail = 1f - (float) Math.exp(-dt / .085f);
        trailingX = lerp(trailingX, vx, trail);
        trailingWeight = lerp(trailingWeight, weight, trail);
        vx = lerp(vx, moving ? directionX : 0f, follow);
        vy = lerp(vy, moving ? directionY : 0f, follow);
        weight = lerp(weight, moving ? 1f : 0f, follow);
        guard = lerp(guard, blocking ? 1f : 0f, follow);
        busy = attacking ? 1f : lerp(busy, 0f, follow);
        clock += dt;
        dustAge += dt;
        if (moving && !blocking && Math.abs(directionX) > .9f && WalkCycle.footfall(time) > WalkCycle.footfall(lastTime)) {
            dustAge = 0f;
            dustX = x + 4 * directionX;
            dustY = y;
            dustDirection = directionX;
        }
        lastTime = time;
        pose(facing, time, swingTime);
    }

    private void pose(int facing, float time, float swingTime) {
        column = facing;
        side = facing == 2 || facing == 6;
        sign = facing == 2 ? -1 : 1;
        float phase = time * 2f % 1f;
        angle = phase * PI2;
        breath = sin(clock * 3.42f);
        wave = angle * 2 + .29f * sin(clock * 7.32f) + .25f * (1 - weight);
        braking = Math.max(0, trailingWeight - weight);
        float starting = Math.max(0, weight - trailingWeight);
        float swing = sin(PI * clamp(swingTime / .4f, 0f, 1f));
        float bob = sample(BOB, phase * 2) * weight;
        float height = bob + 1.55f * braking + 1.2f * starting + .95f * guard + 1.1f * swing;
        float idle = breath * (1 - weight) * .55f;
        hipY = round(-15 + height);
        center = side ? 0 : round(1.35f * cos(angle - .2f) * weight);
        float forward = vx * sign;
        float lean = side
                ? (role == HeroClass.RANGER ? 3.6f : 4f) * forward + (vx - trailingX) * sign * 1.4f + .8f * guard + 1.6f * swing
                : vx * 1.8f - sin(facing * PI / 4) * 1.2f * swing;
        shoulderX = round(.71f * lean + center + .5f * weight * cos(angle + .43f));
        shoulderY = round(-26 + .76f * height + idle);
        headX = round(lean + center + weight * (.7f + .52f * cos(2 * angle - 1.5f)));
        headY = round(-27 + .75f * height + idle);

        // Only the body uses top-down sprite coordinates. Equipment is in world coordinates.
        bodyX = shoulderX * sign;
        bodyY = -(shoulderY + 26);
        float pump = -cos(angle + .43f) * weight * .8f;
        float free = (1 - busy) * (1 - .72f * guard);
        boolean knight = role == HeroClass.KNIGHT;
        handLift = bodyY + .7f * weight * sin(2 * angle - .92f)
                + (side ? 1.22f : .81f) * free * pump * (knight ? 1f : .44f);
        handSway = (side ? sign * (.7f * weight + 2.25f * pump) : -.92f * pump) * free * (knight ? 1f : .25f);
        tilt = (side ? -sign * (25 * weight + 16 * Math.max(0, forward) + 6 * sin(angle - .18f) * weight)
                : 8 * pump) * free;
        shieldX = (side ? sign * (4 * weight - 1.55f * pump) : .4f * pump) * (1 - guard);
        shieldY = -1.65f * pump * (1 - guard);
    }

    float reach(int foot) { return sample(REACH, angle / PI2 + foot * .5f); }
    float rise(int foot) { return sample(RISE, angle / PI2 + foot * .5f); }
    float roll(int foot) { return sample(ROLL, angle / PI2 + foot * .5f); }

    private static float sample(float[] values, float phase) {
        float t = (phase % 1f) * values.length;
        int i = (int) t;
        return lerp(values[i], values[(i + 1) % values.length], t - i);
    }
}
