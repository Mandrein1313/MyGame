package com.example.mygame;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/**
 * Survival Shooter 2D
 * - ลากนิ้วซ้าย = เดิน
 * - แตะขวา = ยิงไปทิศนั้น
 * - ศัตรูเดินเข้าหา + เกิดเป็นคลื่น
 */
public class GameView extends SurfaceView implements Runnable {
    private Thread thread;
    private volatile boolean running;
    private final SurfaceHolder holder;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rng = new Random();

    private float w, h;
    private float playerX, playerY;
    private float aimX = 1, aimY = 0;
    private int hp = 100;
    private int score = 0;
    private int wave = 1;
    private boolean gameOver = false;
    private long lastShot = 0;
    private long waveCooldown = 0;

    private final ArrayList<float[]> bullets = new ArrayList<>(); // x,y,vx,vy
    private final ArrayList<float[]> enemies = new ArrayList<>(); // x,y,hp
    private final ArrayList<float[]> particles = new ArrayList<>(); // x,y,vx,vy,life

    // joystick
    private boolean joyActive;
    private float joyCx, joyCy, joyX, joyY;
    private static final float JOY_R = 120f;
    private static final float PLAYER_R = 28f;
    private static final float PLAYER_SPEED = 6.5f;
    private static final long SHOT_CD_MS = 180;

    public GameView(Context context) {
        super(context);
        holder = getHolder();
        setFocusable(true);
    }

    @Override protected void onSizeChanged(int ww, int hh, int oww, int ohh) {
        super.onSizeChanged(ww, hh, oww, ohh);
        w = ww; h = hh;
        playerX = w / 2f;
        playerY = h / 2f;
        joyCx = 130; joyCy = h - 160;
        spawnWave();
    }

    public void resume() {
        running = true;
        thread = new Thread(this);
        thread.start();
    }

    public void pause() {
        running = false;
        try { if (thread != null) thread.join(250); } catch (InterruptedException ignored) {}
    }

    @Override public void run() {
        long last = System.nanoTime();
        while (running) {
            long now = System.nanoTime();
            if (now - last < 16_000_000L) continue;
            last = now;
            update();
            drawFrame();
        }
    }

    private void spawnWave() {
        int count = 3 + wave * 2;
        for (int i = 0; i < count; i++) {
            float side = rng.nextInt(4);
            float ex, ey;
            if (side == 0) { ex = rng.nextFloat() * w; ey = -40; }
            else if (side == 1) { ex = rng.nextFloat() * w; ey = h + 40; }
            else if (side == 2) { ex = -40; ey = rng.nextFloat() * h; }
            else { ex = w + 40; ey = rng.nextFloat() * h; }
            float ehp = 1 + wave * 0.4f;
            enemies.add(new float[]{ex, ey, ehp});
        }
    }

    private void update() {
        if (gameOver || w <= 0) return;

        // move player from joystick
        if (joyActive) {
            float dx = joyX - joyCx;
            float dy = joyY - joyCy;
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len > 8) {
                float nx = dx / len;
                float ny = dy / len;
                float mag = Math.min(len, JOY_R) / JOY_R;
                playerX += nx * PLAYER_SPEED * mag;
                playerY += ny * PLAYER_SPEED * mag;
                aimX = nx; aimY = ny;
            }
        }
        playerX = Math.max(PLAYER_R, Math.min(w - PLAYER_R, playerX));
        playerY = Math.max(PLAYER_R, Math.min(h - PLAYER_R, playerY));

        // bullets
        Iterator<float[]> bit = bullets.iterator();
        while (bit.hasNext()) {
            float[] b = bit.next();
            b[0] += b[2]; b[1] += b[3];
            if (b[0] < -20 || b[0] > w + 20 || b[1] < -20 || b[1] > h + 20) bit.remove();
        }

        // enemies chase player
        float enemySpeed = 2.2f + wave * 0.15f;
        Iterator<float[]> eit = enemies.iterator();
        while (eit.hasNext()) {
            float[] e = eit.next();
            float dx = playerX - e[0];
            float dy = playerY - e[1];
            float len = (float) Math.sqrt(dx * dx + dy * dy);
            if (len > 1) {
                e[0] += dx / len * enemySpeed;
                e[1] += dy / len * enemySpeed;
            }
            // hit player
            if (len < PLAYER_R + 22) {
                hp -= 1;
                e[0] -= dx / len * 30;
                e[1] -= dy / len * 30;
                if (hp <= 0) { hp = 0; gameOver = true; }
            }
        }

        // bullet vs enemy
        bit = bullets.iterator();
        while (bit.hasNext()) {
            float[] b = bit.next();
            boolean hit = false;
            eit = enemies.iterator();
            while (eit.hasNext()) {
                float[] e = eit.next();
                float dx = b[0] - e[0];
                float dy = b[1] - e[1];
                if (dx * dx + dy * dy < 28 * 28) {
                    e[2] -= 1f;
                    hit = true;
                    spawnHit(e[0], e[1]);
                    if (e[2] <= 0) {
                        eit.remove();
                        score += 10 * wave;
                    }
                    break;
                }
            }
            if (hit) bit.remove();
        }

        // particles
        Iterator<float[]> pit = particles.iterator();
        while (pit.hasNext()) {
            float[] p = pit.next();
            p[0] += p[2]; p[1] += p[3]; p[4] -= 1;
            if (p[4] <= 0) pit.remove();
        }

        // next wave
        if (enemies.isEmpty()) {
            if (waveCooldown == 0) waveCooldown = System.currentTimeMillis() + 1200;
            else if (System.currentTimeMillis() > waveCooldown) {
                wave++;
                waveCooldown = 0;
                hp = Math.min(100, hp + 15);
                spawnWave();
            }
        }
    }

    private void spawnHit(float x, float y) {
        for (int i = 0; i < 6; i++) {
            float a = rng.nextFloat() * 6.28f;
            particles.add(new float[]{x, y, (float) Math.cos(a) * 4, (float) Math.sin(a) * 4, 12});
        }
    }

    private void shoot(float tx, float ty) {
        long now = System.currentTimeMillis();
        if (now - lastShot < SHOT_CD_MS) return;
        lastShot = now;
        float dx = tx - playerX;
        float dy = ty - playerY;
        float len = (float) Math.sqrt(dx * dx + dy * dy);
        if (len < 1) { dx = aimX; dy = aimY; len = 1; }
        dx /= len; dy /= len;
        aimX = dx; aimY = dy;
        bullets.add(new float[]{playerX, playerY, dx * 14f, dy * 14f});
    }

    private void drawFrame() {
        if (!holder.getSurface().isValid()) return;
        Canvas c = holder.lockCanvas();
        if (c == null) return;
        try {
            c.drawColor(Color.parseColor("#0B0F1A"));

            // grid
            paint.setColor(Color.parseColor("#151B2B"));
            paint.setStrokeWidth(1);
            for (int x = 0; x < w; x += 48) c.drawLine(x, 0, x, h, paint);
            for (int y = 0; y < h; y += 48) c.drawLine(0, y, w, y, paint);

            // particles
            paint.setColor(Color.parseColor("#FFB86C"));
            for (float[] p : particles) c.drawCircle(p[0], p[1], 3, paint);

            // bullets
            paint.setColor(Color.parseColor("#7AA2F7"));
            for (float[] b : bullets) c.drawCircle(b[0], b[1], 6, paint);

            // enemies
            for (float[] e : enemies) {
                paint.setColor(Color.parseColor("#F7768E"));
                c.drawCircle(e[0], e[1], 22, paint);
                paint.setColor(Color.parseColor("#1A1B26"));
                c.drawCircle(e[0], e[1], 8, paint);
            }

            // player
            paint.setColor(Color.parseColor("#00E59A"));
            c.drawCircle(playerX, playerY, PLAYER_R, paint);
            paint.setColor(Color.parseColor("#C0CAF5"));
            c.drawCircle(playerX + aimX * 18, playerY + aimY * 18, 8, paint);

            // joystick base
            paint.setColor(Color.parseColor("#22283A"));
            c.drawCircle(joyCx, joyCy, JOY_R, paint);
            paint.setColor(Color.parseColor("#3D455C"));
            float kx = joyActive ? joyX : joyCx;
            float ky = joyActive ? joyY : joyCy;
            float jdx = kx - joyCx; float jdy = ky - joyCy;
            float jlen = (float) Math.sqrt(jdx * jdx + jdy * jdy);
            if (jlen > JOY_R) { jdx = jdx / jlen * JOY_R; jdy = jdy / jlen * JOY_R; }
            c.drawCircle(joyCx + jdx, joyCy + jdy, 42, paint);

            // HUD
            paint.setColor(Color.parseColor("#C0CAF5"));
            paint.setTextSize(36);
            c.drawText("HP " + hp, 32, 56, paint);
            c.drawText("Score " + score, 32, 100, paint);
            c.drawText("Wave " + wave, 32, 144, paint);

            // HP bar
            paint.setColor(Color.parseColor("#292E42"));
            c.drawRoundRect(new RectF(w - 220, 28, w - 32, 52), 8, 8, paint);
            paint.setColor(Color.parseColor("#00E59A"));
            float hpW = Math.max(0, (w - 52 - (w - 220)) * (hp / 100f));
            c.drawRoundRect(new RectF(w - 220, 28, w - 220 + hpW, 52), 8, 8, paint);

            paint.setTextSize(28);
            paint.setColor(Color.parseColor("#565F89"));
            c.drawText("ซ้าย: เดิน   ขวา: ยิง", 32, h - 36, paint);

            if (gameOver) {
                paint.setColor(Color.parseColor("#CC000000"));
                c.drawRect(0, 0, w, h, paint);
                paint.setColor(Color.parseColor("#F7768E"));
                paint.setTextSize(64);
                c.drawText("GAME OVER", w / 2f - 160, h / 2f - 20, paint);
                paint.setColor(Color.parseColor("#C0CAF5"));
                paint.setTextSize(36);
                c.drawText("Score " + score + "  Wave " + wave, w / 2f - 140, h / 2f + 40, paint);
                paint.setTextSize(30);
                c.drawText("แตะเพื่อเริ่มใหม่", w / 2f - 120, h / 2f + 90, paint);
            }
        } finally {
            holder.unlockCanvasAndPost(c);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        float x = event.getX();
        float y = event.getY();

        if (gameOver && action == MotionEvent.ACTION_DOWN) {
            // restart
            hp = 100; score = 0; wave = 1; gameOver = false;
            bullets.clear(); enemies.clear(); particles.clear();
            playerX = w / 2f; playerY = h / 2f;
            spawnWave();
            return true;
        }

        // left half = joystick, right half = shoot
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            if (x < w * 0.45f) {
                joyActive = true;
                joyX = x; joyY = y;
                // keep knob near base
                float dx = joyX - joyCx; float dy = joyY - joyCy;
                float len = (float) Math.sqrt(dx * dx + dy * dy);
                if (len > JOY_R * 1.8f) {
                    joyCx = x; joyCy = y;
                }
            } else if (action == MotionEvent.ACTION_DOWN) {
                shoot(x, y);
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            joyActive = false;
            return true;
        }
        return super.onTouchEvent(event);
    }
}
