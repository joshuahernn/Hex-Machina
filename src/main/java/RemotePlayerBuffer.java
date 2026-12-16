import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.utils.Queue;

/** A short history of the other player's updates, timed on the receiving computer. */
final class RemotePlayerBuffer {

    private static final long PLAYBACK_DELAY_NANOS = 1_000_000_000L / Networking.UPDATES_PER_SECOND;
    private static final int MAX_SAMPLES = 8;

    private static class Sample {
        private final long timeNanos;
        private final PlayerState state;

        Sample(long timeNanos, PlayerState state) {
            this.timeNanos = timeNanos;
            this.state = state;
        }
    }

    private final Queue<Sample> history = new Queue<>(MAX_SAMPLES);
    private final Queue<Sample> attacks = new Queue<>();
    private long drawTime;

    void add(PlayerState state, long receivedAtNanos) {

        if (history.size == MAX_SAMPLES) {
            history.removeFirst();
        }

        Sample sample = new Sample(receivedAtNanos, state);
        history.addLast(sample);
        if (state.attack != null) {
            attacks.addLast(sample);
        }
    }

    boolean sample(long nowNanos, PlayerState result) {

        if (history.size == 0) {
            return false;
        }

        // Draw one update behind so we can use the positions on either side of this time.
        drawTime = nowNanos - PLAYBACK_DELAY_NANOS;

        while (history.size > 1) {
            Sample next = history.get(1);

            if (next.timeNanos <= drawTime) {
                history.removeFirst();
            } else {
                break;
            }
        }

        Sample before = history.first();
        PlayerState from = before.state;

        result.id = from.id;
        result.x = from.x;
        result.y = from.y;
        result.facing = from.facing;
        result.moving = from.moving;
        result.walkTime = from.walkTime;
        result.heroClass = from.heroClass;
        result.weapon = from.weapon;
        result.offHand = from.offHand;
        result.aimAngle = from.aimAngle;
        result.charging = from.charging;
        result.chargeTime = from.chargeTime;
        result.blocking = from.blocking;
        result.health = from.health;
        result.checkpoint = from.checkpoint;
        result.respawns = from.respawns;
        result.hidden = from.hidden;
        result.oneHitKills = from.oneHitKills;
        result.damageMultiplier = from.damageMultiplier;
        result.damageStacks = from.damageStacks;
        result.speedStacks = from.speedStacks;
        result.hasteStacks = from.hasteStacks;
        result.shield = from.shield;

        if (history.size == 1) {
            return true;
        }

        if (drawTime <= before.timeNanos) {
            return true;
        }

        Sample after = history.get(1);
        PlayerState to = after.state;
        // Hold the last position until the respawn arrives, then snap to the checkpoint.
        if (from.respawns != to.respawns) return true;

        long elapsedTime = drawTime - before.timeNanos;
        long totalTime = after.timeNanos - before.timeNanos;

        float progress = (float) elapsedTime / totalTime;

        result.x = MathUtils.lerp(from.x, to.x, progress);
        result.y = MathUtils.lerp(from.y, to.y, progress);

        if (from.weapon == to.weapon && from.charging && to.charging && to.chargeTime >= from.chargeTime) {
            result.chargeTime = MathUtils.lerp(from.chargeTime, to.chargeTime, progress);
        }

        // Stride time follows distance and holds steady through a stop.
        if (to.walkTime > from.walkTime) {
            result.walkTime = MathUtils.lerp(from.walkTime, to.walkTime, progress);
            result.moving = true;
        }

        return true;
    }

    // Consume each attack once, when the displayed player reaches its time.
    PlayerState pollAttack() {
        if (attacks.size == 0 || attacks.first().timeNanos > drawTime) {
            return null;
        }
        return attacks.removeFirst().state;
    }

    void clear() {
        history.clear();
        attacks.clear();
        drawTime = 0L;
    }
}
