import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.OrthographicCamera;
import com.badlogic.gdx.math.MathUtils;

/**
 * The scrolling view of the map. It shows a slice of the map ZOOM times smaller than the
 * window, scaled up to fill it, and follows a point up, down, left, and right.
 *
 * A heavy blow can shake the cam.
 */
public class MapCamera {
    public static final int ZOOM = 3;
    private static final float SHAKE_EASE = 0.14f; // Seconds for a shake to lose about two thirds of its strength.
    private static final float SHAKE_REACH = 1.2f; // A blow shakes the view if it lands within this many view sizes of its middle.
    // the blow that is shaking the view just now, where it landed and how many map pixels it throws the view
    private static float shakeX;
    private static float shakeY;
    private static float shakeAmount;

    public final OrthographicCamera camera = new OrthographicCamera();
    private final float viewWidth;
    private final float viewHeight;

    public MapCamera() {
        viewWidth = Gdx.graphics.getWidth() / (float) ZOOM;
        viewHeight = Gdx.graphics.getHeight() / (float) ZOOM;
        camera.setToOrtho(false, viewWidth, viewHeight);
    }

    /**
     * Centers the view on (x, y), stopping at the edges of the map. A map smaller than the
     * view is centered instead. The position is snapped to whole window pixels so tiles don't
     * shimmer while scrolling.
     */
    public void follow(float x, float y, TileMap tileMap) {
        camera.position.x = center(x, viewWidth, tileMap.getWidth());
        camera.position.y = center(y, viewHeight, tileMap.getHeight());
        if (shakeAmount > 0f) {
            boolean near = Math.abs(shakeX - camera.position.x) <= viewWidth * SHAKE_REACH
                    && Math.abs(shakeY - camera.position.y) <= viewHeight * SHAKE_REACH;
            if (near) {
                camera.position.x += snap(MathUtils.random(-shakeAmount, shakeAmount));
                camera.position.y += snap(MathUtils.random(-shakeAmount, shakeAmount));
            }
            shakeAmount *= (float) Math.exp(-Gdx.graphics.getDeltaTime() / SHAKE_EASE);
            if (shakeAmount < 0.3f) shakeAmount = 0f;
        }
        camera.update();
    }

    /**
     * Shakes the view by up to amount of map pixels for a blow that landed at (x, y), easing
     * off quickly. Only a view that is showing somewhere near shakes.
     */
    public static void shakeAt(float x, float y, float amount) {
        if (amount < shakeAmount) return;
        shakeX = x;
        shakeY = y;
        shakeAmount = amount;
    }

    private static float snap(float value) {
        return Math.round(value * ZOOM) / (float) ZOOM;
    }

    private static float center(float target, float viewSize, float mapSize) {
        float center = mapSize <= viewSize ? mapSize / 2f : MathUtils.clamp(target, viewSize / 2f, mapSize - viewSize / 2f);
        return Math.round(center * ZOOM) / (float) ZOOM;
    }
}
