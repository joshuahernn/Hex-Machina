import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.Disposable;

import static com.badlogic.gdx.math.MathUtils.*;
import static java.lang.Math.round;

/** Composes one pixel-art pose around the hero's feet, using the original eight facing sprites. */
final class HeroSprite implements Disposable {
    private static final int ORIGIN_X = 32, ORIGIN_Y = 54;
    private static final int BELT = 0x5c3a24ff;
    private final Pixmap strip;
    private final Pixmap pixels = new Pixmap(64, 64, Pixmap.Format.RGBA8888);
    private final Texture texture = new Texture(pixels);
    private final boolean mage, ranger;
    private final int edge, ink, shade, dark, mid, light, plate, boot, rim;
    private final int cloth, highlight, fold, hem, seam;
    private final int[] left = new int[14], right = new int[14], middle = new int[14];

    HeroSprite(HeroClass role) {
        strip = new Pixmap(Gdx.files.internal(role.spriteFile));
        ranger = role == HeroClass.RANGER;
        mage = role == HeroClass.MAGE;
        edge = ranger ? 0x11151aff : 0x141925ff;
        ink = ranger ? 0x100f16ff : 0x11141fff;
        shade = ranger ? 0x453a32ff : 0x5a6b74ff;
        dark = ranger ? 0x2a1a11ff : 0x3e4a52ff;
        mid = ranger ? 0x523f31ff : 0x8497a0ff;
        light = ranger ? 0x795439ff : 0xb5c4c9ff;
        plate = ranger ? 0x17141bff : 0x292d3dff;
        boot = ranger ? 0x635044ff : 0x96acb6ff;
        rim = ranger ? 0x352c26ff : 0x424f55ff;
        cloth = ranger ? 0x32523dff : 0x7c2a33ff;
        highlight = ranger ? 0x466a50ff : 0x8d2f3aff;
        fold = ranger ? 0x203629ff : 0x4f1c26ff;
        hem = ranger ? 0x0e1318ff : 0x260f1cff;
        seam = ranger ? 0x283f2eff : 0x5b1f25ff;
    }

    void draw(SpriteBatch batch, HeroMotion m, float x, float y) {
        pixels.setColor(0);
        pixels.fill();
        int mirror = mage ? 1 : m.sign;
        for (int row = -3; row < 3; row++) {
            float t = (row + .5f) / 3;
            int width = round((10 - .4f * Math.max(0, -15 - m.hipY)) * (float) Math.sqrt(1 - t * t));
            rect(-width, row, 2 * width, 1, 0x00000061);
        }
        if (m.dustAge < HeroMotion.DUST_TIME) {
            float t = m.dustAge / HeroMotion.DUST_TIME;
            for (int i = 0; i < 4; i++) {
                int px = round(mirror * (m.dustX - x - (i * 1.3f + t * (2 + i)) * m.dustDirection));
                int py = round(y - m.dustY - 6 * t * (1 - t) * (1 + i * .43f) + i % 2);
                if (Math.abs(px) <= 28 && Math.abs(py) <= 6) {
                    rect(px, py, t < .46f ? 2 : 1, t < .31f ? 2 : 1, 0x69799100 | round(161 * (1 - t)));
                }
            }
        }
        if (mage) drawMage(m);
        else if (m.side) drawSide(m);
        else drawFrontOrBack(m);
        texture.draw(pixels, 0, 0);
        batch.draw(texture, x - mirror * ORIGIN_X, y - (64 - ORIGIN_Y), mirror * 64, 64);
    }

    private void drawMage(HeroMotion m) {
        int pivot = round(m.center + .8f * m.vx);
        for (int side = -1; side <= 1; side += 2) {
            float step = cos(m.angle) * side;
            int x = round(side * 3.3f + m.vx * step * 6.6f);
            int y = round(-step * m.vy * 1.65f - m.weight * Math.max(0, sin(m.angle) * side) * 4.2f);
            int toe = x + round(m.vx * 1.65f);
            rect(x - 2, y - 8, 4, 8, 0x110e1aff);
            rect(toe - 2, y - 3, 5, 3, 0x110e1aff);
            rect(toe - 1, y - 2, 3, 1, 0x604037ff);
        }
        // Let the hem trail the waist, without stretching the face or hat.
        int end = round(-1 - m.weight * (2.2f + sin(2 * m.angle) * .9f + 1.1f * Math.max(m.vy, 0)));
        for (int y = m.hipY; y <= end; y++) {
            float t = (float) (y - m.hipY) / (end - m.hipY);
            int row = 29 + round(14 * t);
            int x = round(pivot + t * t * (-4 * m.trailingX + 1.52f * sin(m.angle - 1.5f * t) * m.weight));
            int w = row >= 42 ? 7 : 10;
            sprite(m.column, 16 - w, row, 2 * w, 1, x - w, y);
            if (y == end) rect(x - w, y + 1, 2 * w, 1, 0x100f1dff);
        }
        for (int y = m.shoulderY + 2; y < m.hipY; y++) {
            float t = (float) (y - m.shoulderY - 2) / (m.hipY - m.shoulderY - 3);
            sprite(m.column, 7, 20 + round(8 * t), 18, 1, round(lerp(m.shoulderX, pivot, t)) - 9, y);
        }
        sprite(m.column, 0, 0, 32, 20, (int) m.bodyX - 16 + round(m.vx * .92f), m.shoulderY - 18);
    }

    private void drawSide(HeroMotion m) {
        int sx = m.shoulderX, sy = m.shoulderY;
        float forward = m.vx * m.sign;
        float flow = clamp((.7f * m.trailingX + .1f * m.vx) * m.sign, 0, .95f);
        float sweep = ranger ? flow * .83f : flow;
        int length = round(20 * sweep - 3 * m.braking);
        int drop = round(22 - 12 * sweep) - (ranger ? 3 : 0) - (forward < -.08f ? 3 : 0);
        for (int i = 0; i <= 6; i++) {
            float t = i / 6f;
            int x = round(sx - 4 - length * t - 1.6f * t * sin(m.wave - 4 * t));
            int y = round(sy + 1 + drop * t + sin(4.5f * t - m.wave) * t * (.6f + 2.2f * sweep) - 1.7f * m.braking * t * t);
            int w = round((2 + 3 * t) * (1 - .6f * sweep)), h = round((1 + 4 * t) * sweep);
            foldPoint(i, x, y, w, h, 0);
        }
        drawCloth(true);
        sideLeg(m, 1, forward);
        sideLeg(m, 0, forward);
        for (int j = 0; j <= 12; j++) {
            float t = j / 12f;
            sprite(6, 12, 29 - j, 9, 1, round(sx * t) - 4, round(lerp(m.hipY, sy, t)));
        }
        rect(-4, m.hipY - 2, 9, 2, BELT);
        rect(3, m.hipY - 2, 2, 2, 0x946439ff);
        rect(-5, m.hipY, 10, 2, hem);
        rect(-4, m.hipY, 8, 2, cloth);
        sprite(6, 8, 1, 15, 18, m.headX - 8, m.headY - 16);
        if (ranger) {
            int tail = round(1.4f * sin(m.wave - .45f) * m.weight);
            line(sx - 5, sy + 6, sx - 7 + tail, sy - 10, 4, 0x110e15ff);
            line(sx - 5, sy + 6, sx - 7 + tail, sy - 8, 2, 0x7a5032ff);
            rect(sx - 8 + tail, sy - 11, 2, 4, 0x953640ff);
            rect(sx - 8 + tail, sy - 5, 3, 1, 0xa07a50ff);
        } else if (flow > .38f) {
            int x = m.headX - 6 - round(6 * flow);
            int y = m.headY - 11 + round(1.4f * flow * sin(m.wave - 1.5f));
            line(x, y, m.headX - 3, m.headY - 13, 4, hem);
            line(x, y, m.headX - 3, m.headY - 13, 2, cloth);
            line(x, y - 1, m.headX - 2, m.headY - 15, 1, highlight);
        }
    }

    private void sideLeg(HeroMotion m, int foot, float forward) {
        boolean near = foot == 0;
        int side = near ? 1 : -1;
        float shuffle = side * (3 + 2.6f * cos(m.angle) * m.weight);
        int x = round(m.reach(foot) * forward + (1 - Math.abs(forward)) * shuffle + side * m.braking * 2);
        int y = -round(m.rise(foot) * m.weight * (.55f + .45f * Math.max(0, forward)));
        float roll = m.roll(foot) * (.24f * m.weight + .76f * Math.max(0, forward));
        int ankle = round(y - 2 - Math.max(0, 2.5f * sin(roll)));
        // Bend a pair of equal length leg segments toward the facing direction.
        int hipX = -foot, dx = x - hipX, dy = ankle - m.hipY;
        float d2 = Math.max(.25f, dx * dx + dy * dy);
        float bend = (float) Math.sqrt(Math.max(.15f, 7.3f * 7.3f - d2 * .25f) / d2);
        int kx = round(hipX + dx * .5f + dy * bend);
        int ky = round(m.hipY + dy * .5f - dx * bend);
        int top = near ? mid : shade;
        limb(hipX, m.hipY, kx, ky, edge, near ? shade : dark, top);
        limb(kx, ky, x, ankle, ink, top, near ? boot : shade);
        rect(kx - 2, ky - 2, 5, 4, plate);
        rect(kx - 1, ky - 2, 4, 4, top);
        rect(kx, ky - 2, 3, 1, near ? light : mid);
        int tip = x + round(4 * cos(roll)), rise = round(4 * sin(roll));
        int heel = y - 2 - Math.max(0, rise);
        line(x, heel, tip, heel + rise, 4, ink);
        line(x, heel - 1, tip, heel + rise - 1, 3, near ? shade : dark);
        line(x, heel, tip, heel + rise, 1, near ? dark : plate);
        rect(x - 1, heel - 3, 3, 2, near ? shade : dark);
        rect(tip, heel + rise - 2, 2, 1, top);
    }

    private void drawFrontOrBack(HeroMotion m) {
        boolean back = m.column >= 3 && m.column <= 5;
        int trail = round(-6 * m.trailingX + sin(m.angle - .5f) * m.weight * 2.1f + m.breath);
        int drape = round(19 - 6 * m.weight + 1.4f * sin(m.wave) * m.weight);
        int slant = round(-m.trailingX * (back ? 2 : 3));
        for (int i = 0; i <= 6; i++) {
            float t = i / 6f;
            int cx = round(m.shoulderX + t * trail + t * 2 * sin(m.angle - 3 * t));
            int cy = round(m.shoulderY + (back ? 2 : 1) + drape * t);
            foldPoint(i, cx, cy, (back ? 5 : 4) + round(3 * t), -round(t * slant), -round(t));
        }
        if (!back) drawCloth(false);
        float depth = -cos(m.angle) * m.vy;
        int far = depth > 0 ? 1 : 0;
        frontLeg(m, far, -Math.abs(depth));
        frontLeg(m, 1 - far, Math.abs(depth));
        for (int j = 0; j <= 10; j++) {
            int x = round(lerp(m.center, m.shoulderX, j / 10f));
            int y = round(lerp(m.hipY, m.shoulderY, j / 10f));
            sprite(m.column, 10, 29 - j, 12, 1, x - 6, y);
        }
        rect(m.center - 5, m.hipY - 2, 10, 2, BELT);
        if (back) {
            drawCloth(false);
            rect(m.shoulderX - 4, m.shoulderY + 1, 9, 2, highlight);
            rect(m.shoulderX - 2, m.shoulderY + 3, 4, 1, seam);
        } else {
            rect(m.center - 1, m.hipY - 2, 3, 2, 0xb8914aff);
        }
        sprite(m.column, 4, 1, 24, 21, m.shoulderX - 12, m.shoulderY - 17);
    }

    private void frontLeg(HeroMotion m, int foot, float depth) {
        int sign = foot == 0 ? 1 : -1;
        int hipX = m.center + sign * 3;
        float spread = sign * (3.5f + Math.abs(m.vx) * 1.6f);
        int x = round(spread + m.vx * m.reach(foot) * .65f + sign * sin(m.angle) * .65f * m.weight);
        int y = round(2 * depth - m.rise(foot) * m.weight * .85f + sign * m.vx);
        int kx = round(lerp(hipX, x, .42f)) + sign;
        int ky = round(lerp(m.hipY, y, .48f) - 2 - Math.max(0, depth * 3));
        boolean near = depth > -.2f;
        limb(hipX, m.hipY, kx, ky, edge, near ? mid : shade, shade);
        limb(kx, ky, x, y - 3, edge, near ? mid : shade, near ? boot : mid);
        rect(kx - 2, ky - 2, 5, 4, rim);
        rect(kx - 2, ky - 2, 4, 3, near ? boot : shade);
        rect(kx - 1, ky - 2, 3, 1, near ? light : mid);
        rect(x - 3, y - 4, 6, 4, ink);
        rect(x - 2, y - 4, 4, 3, near ? shade : dark);
        rect(x - 2, y - 4, 4, 1, near ? mid : shade);
    }

    // Seven cross sections make a tapered cape with a dark fold down its length.
    private void foldPoint(int i, int x, int y, int w, int h, int offset) {
        int j = 2 * i;
        left[j] = x - w;
        left[j + 1] = y - h;
        right[j] = x + w;
        right[j + 1] = y + h;
        middle[j] = x + offset;
        middle[j + 1] = y;
    }

    private void drawCloth(boolean side) {
        for (int j = 2; j < left.length; j += 2) {
            stroke(left, j, 3, hem);
            stroke(right, j, 3, hem);
        }
        for (int j = 2; j < left.length; j += 2) {
            ribbon(left, right, j, fold);
            ribbon(left, middle, j, cloth);
            stroke(left, j, 1, highlight);
            stroke(middle, j, side ? 1 : 2, seam);
        }
        line(left[12], left[13], right[12], right[13], 1, hem);
    }

    private void ribbon(int[] a, int[] b, int j, int color) {
        pixels.setColor(color);
        int ax = ORIGIN_X + a[j], ay = ORIGIN_Y + a[j + 1];
        int bx = ORIGIN_X + b[j - 2], by = ORIGIN_Y + b[j - 1];
        pixels.fillTriangle(ax, ay, bx, by, ORIGIN_X + a[j - 2], ORIGIN_Y + a[j - 1]);
        pixels.fillTriangle(ax, ay, bx, by, ORIGIN_X + b[j], ORIGIN_Y + b[j + 1]);
    }

    private void stroke(int[] points, int j, int size, int color) {
        line(points[j - 2], points[j - 1], points[j], points[j + 1], size, color);
    }

    private void limb(int x, int y, int u, int v, int outline, int fill, int shine) {
        line(x, y, u, v, 6, outline);
        line(x, y, u, v, 4, fill);
        line(x + 1, y - 1, u + 1, v - 1, 1, shine);
    }

    private void line(int x, int y, int u, int v, int size, int color) {
        int n = Math.max(1, Math.max(Math.abs(u - x), Math.abs(v - y)));
        pixels.setColor(color);
        for (int i = 0; i <= n; i++) {
            float t = (float) i / n;
            pixels.fillRectangle(ORIGIN_X + round(lerp(x, u, t)) - size / 2,
                    ORIGIN_Y + round(lerp(y, v, t)) - size / 2, size, size);
        }
    }

    private void rect(int x, int y, int w, int h, int color) {
        pixels.setColor(color);
        pixels.fillRectangle(ORIGIN_X + x, ORIGIN_Y + y, w, h);
    }

    private void sprite(int column, int sx, int sy, int w, int h, int x, int y) {
        pixels.drawPixmap(strip, column * 32 + sx, sy, w, h, ORIGIN_X + x, ORIGIN_Y + y, w, h);
    }

    @Override
    public void dispose() {
        strip.dispose();
        pixels.dispose();
        texture.dispose();
    }
}
