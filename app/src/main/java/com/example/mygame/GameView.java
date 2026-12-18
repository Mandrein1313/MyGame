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
import java.util.List;
import java.util.Random;

public class GameView extends SurfaceView implements SurfaceHolder.Callback, Runnable {

    private Thread thread;
    private volatile boolean isPlaying = false;
    private SurfaceHolder holder;

    private int width = 1280, height = 720;

    // ผู้เล่น (ตัวละครสีเขียว)
    private float playerX, playerY;
    private float playerAngle = 0f;
    private float playerSpeed = 340f;
    private int hp = 100, score = 0, wave = 1;

    // จอยสติ๊กซ้าย (เดินหน้า/รอบทิศ)
    private int movePointerId = -1;
    private float joyCenterX, joyCenterY, joyRadius = 120f;
    private float joyKnobX, joyKnobY;
    private float moveDX = 0f, moveDY = 0f;

    // ปุ่มยิงซ้าย และ ขวา (สไตล์ Free Fire)
    private RectF fireLeftBtn = new RectF();
    private RectF fireRightBtn = new RectF();
    private boolean firingLeft = false;
    private boolean firingRight = false;
    private int fireLeftPointerId = -1;
    private int fireRightPointerId = -1;
    private long lastShotTime = 0L;
    private long fireCooldownMs = 160L;

    // กระสุน & ศัตรู (ตัวละครสีแดง)
    private static class Bullet {
        float x, y, vx, vy;
        Bullet(float x, float y, float vx, float vy) {
            this.x = x; this.y = y; this.vx = vx; this.vy = vy;
        }
    }

    private static class Enemy {
        float x, y, hp = 40f, speed = 130f;
        Enemy(float x, float y) { this.x = x; this.y = y; }
    }

    private final List<Bullet> bullets = new ArrayList<>();
    private final List<Enemy> enemies = new ArrayList<>();
    private final Random random = new Random();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

    public GameView(Context context) {
        super(context);
        holder = getHolder();
        holder.addCallback(this);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        width = w;
        height = h;
        playerX = width * 0.5f;
        playerY = height * 0.5f;

        joyCenterX = width * 0.16f;
        joyCenterY = height * 0.76f;
        joyKnobX = joyCenterX;
        joyKnobY = joyCenterY;

        float btnSize = Math.min(width, height) * 0.19f;
        // ปุ่มยิงขวา (หลัก - ล่างขวา)
        fireRightBtn.set(
                width - btnSize - 64f,
                height - btnSize - 64f,
                width - 64f,
                height - 64f
        );
        // ปุ่มยิงซ้าย (เสริม - บนซ้าย/ถนัดกดนิ้วชี้)
        fireLeftBtn.set(
                64f,
                height * 0.22f,
                64f + btnSize * 0.85f,
                height * 0.22f + btnSize * 0.85f
        );

        if (enemies.isEmpty()) {
            spawnWave(4);
        }
    }

    @Override public void surfaceCreated(SurfaceHolder holder) { resume(); }
    @Override public void surfaceDestroyed(SurfaceHolder holder) { pause(); }

    public void resume() {
        if (isPlaying) return;
        isPlaying = true;
        thread = new Thread(this);
        thread.start();
    }

    public void pause() {
        isPlaying = false;
        if (thread != null) {
            try { thread.join(); } catch (InterruptedException ignored) {}
        }
    }

    private void spawnWave(int count) {
        for (int i = 0; i < count; i++) {
            float x = random.nextBoolean() ? -40f : width + 40f;
            float y = random.nextFloat() * height;
            enemies.add(new Enemy(x, y));
        }
    }

    @Override
    public void run() {
        long lastTime = System.nanoTime();
        while (isPlaying) {
            long now = System.nanoTime();
            float dt = Math.min((now - lastTime) / 1_000_000_000f, 0.05f);
            lastTime = now;

            update(dt);
            drawFrame();
        }
    }

    private void update(float dt) {
        // เดินหน้าตามจอยซ้าย
        playerX += moveDX * playerSpeed * dt;
        playerY += moveDY * playerSpeed * dt;
        playerX = Math.max(40f, Math.min(width - 40f, playerX));
        playerY = Math.max(40f, Math.min(height - 40f, playerY));

        // หันหน้าไปหาศัตรูที่ใกล้ที่สุด (ช่วยเล็งอัตโนมัติเวลากดยิง)
        Enemy nearest = findNearestEnemy();
        if (nearest != null) {
            playerAngle = (float) Math.atan2(nearest.y - playerY, nearest.x - playerX);
        } else if (Math.hypot(moveDX, moveDY) > 0.15) {
            playerAngle = (float) Math.atan2(moveDY, moveDX);
        }

        // ยิงเมื่อกดปุ่มยิงซ้ายหรือขวา
        long nowMs = System.currentTimeMillis();
        if ((firingLeft || firingRight) && nowMs - lastShotTime >= fireCooldownMs) {
            lastShotTime = nowMs;
            float speed = 1200f;
            float muzzleX = playerX + (float) Math.cos(playerAngle) * 44f;
            float muzzleY = playerY + (float) Math.sin(playerAngle) * 44f;
            bullets.add(new Bullet(
                    muzzleX, muzzleY,
                    (float) Math.cos(playerAngle) * speed,
                    (float) Math.sin(playerAngle) * speed
            ));
        }

        // อัปเดตกระสุน
        Iterator<Bullet> bIt = bullets.iterator();
        while (bIt.hasNext()) {
            Bullet b = bIt.next();
            b.x += b.vx * dt;
            b.y += b.vy * dt;
            if (b.x < -60 || b.x > width + 60 || b.y < -60 || b.y > height + 60) {
                bIt.remove();
            }
        }

        // อัปเดตศัตรูและชนกระสุน
        Iterator<Enemy> eIt = enemies.iterator();
        while (eIt.hasNext()) {
            Enemy e = eIt.next();
            float dx = playerX - e.x;
            float dy = playerY - e.y;
            float dist = (float) Math.hypot(dx, dy);
            if (dist > 1f) {
                e.x += (dx / dist) * e.speed * dt;
                e.y += (dy / dist) * e.speed * dt;
            }

            if (dist < 46f) {
                hp = Math.max(0, hp - 1);
            }

            Iterator<Bullet> hitIt = bullets.iterator();
            while (hitIt.hasNext()) {
                Bullet b = hitIt.next();
                if (Math.hypot(b.x - e.x, b.y - e.y) < 34f) {
                    e.hp -= 20f;
                    hitIt.remove();
                }
            }

            if (e.hp <= 0f) {
                score += 10;
                eIt.remove();
            }
        }

        if (enemies.isEmpty()) {
            wave++;
            spawnWave(3 + wave * 2);
        }
    }

    private Enemy findNearestEnemy() {
        Enemy best = null;
        float bestDist = Float.MAX_VALUE;
        for (Enemy e : enemies) {
            float d = (float) Math.hypot(e.x - playerX, e.y - playerY);
            if (d < bestDist) {
                bestDist = d;
                best = e;
            }
        }
        return best;
    }

    private void drawFrame() {
        if (!holder.getSurface().isValid()) return;
        Canvas c = holder.lockCanvas();
        if (c == null) return;

        c.drawColor(Color.parseColor("#0D131A"));

        // วาดตัวละครศัตรู (สีแดง)
        for (Enemy e : enemies) {
            float angle = (float) Math.atan2(playerY - e.y, playerX - e.x);
            drawCharacter(c, e.x, e.y, angle, Color.parseColor("#EF4444"), Color.parseColor("#991B1B"), false);
        }

        // วาดตัวละครผู้เล่น (สีเขียว)
        drawCharacter(c, playerX, playerY, playerAngle, Color.parseColor("#10B981"), Color.parseColor("#065F46"), true);

        // วาดกระสุน
        paint.setColor(Color.parseColor("#FDE047"));
        for (Bullet b : bullets) {
            c.drawCircle(b.x, b.y, 7f, paint);
        }

        // วาดจอยซ้าย
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(75, 148, 163, 184));
        c.drawCircle(joyCenterX, joyCenterY, joyRadius, paint);
        paint.setColor(Color.argb(170, 226, 232, 240));
        c.drawCircle(joyKnobX, joyKnobY, joyRadius * 0.38f, paint);

        // วาดปุ่มยิงซ้าย & ขวา
        drawFireButton(c, fireLeftBtn, firingLeft, "FIRE L");
        drawFireButton(c, fireRightBtn, firingRight, "FIRE R");

        // HUD
        paint.setColor(Color.WHITE);
        paint.setTextSize(34f);
        c.drawText("HP " + hp + "   Score " + score + "   Wave " + wave, 36f, 64f, paint);

        holder.unlockCanvasAndPost(c);
    }

    private void drawCharacter(Canvas c, float x, float y, float angle, int bodyColor, int trimColor, boolean isPlayer) {
        c.save();
        c.translate(x, y);
        c.rotate((float) Math.toDegrees(angle));

        // เงาใต้เท้า
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.argb(80, 0, 0, 0));
        c.drawOval(-26f, -14f, 26f, 22f, paint);

        // ปืน (ยื่นไปด้านหน้า)
        paint.setColor(Color.parseColor("#334155"));
        c.drawRect(8f, -5f, 44f, 5f, paint);

        // ไหล่/ลำตัว (ทรงแคปซูล)
        paint.setColor(trimColor);
        c.drawRoundRect(-22f, -18f, 22f, 18f, 14f, 14f, paint);

        // หัวตัวละคร
        paint.setColor(bodyColor);
        c.drawCircle(0f, 0f, 15f, paint);

        // กระบังหมวก/ทิศทางมอง
        paint.setColor(isPlayer ? Color.parseColor("#ECFDF5") : Color.parseColor("#FEF2F2"));
        c.drawCircle(8f, 0f, 4.5f, paint);

        c.restore();
    }

    private void drawFireButton(Canvas c, RectF rect, boolean active, String label) {
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(active ? Color.argb(210, 239, 68, 68) : Color.argb(110, 15, 23, 42));
        c.drawOval(rect, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(5f);
        paint.setColor(Color.argb(210, 248, 113, 113));
        c.drawOval(rect, paint);

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(Color.WHITE);
        paint.setTextSize(26f);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, rect.centerX(), rect.centerY() + 9f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        int idx = event.getActionIndex();
        int pointerId = event.getPointerId(idx);
        float x = event.getX(idx);
        float y = event.getY(idx);

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (fireRightBtn.contains(x, y)) {
                firingRight = true;
                fireRightPointerId = pointerId;
            } else if (fireLeftBtn.contains(x, y)) {
                firingLeft = true;
                fireLeftPointerId = pointerId;
            } else if (x < width * 0.5f && movePointerId == -1) {
                movePointerId = pointerId;
                updateJoystick(x, y);
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < event.getPointerCount(); i++) {
                int id = event.getPointerId(i);
                float px = event.getX(i);
                float py = event.getY(i);
                if (id == movePointerId) {
                    updateJoystick(px, py);
                }
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) {
            if (pointerId == movePointerId) {
                movePointerId = -1;
                moveDX = 0f;
                moveDY = 0f;
                joyKnobX = joyCenterX;
                joyKnobY = joyCenterY;
            }
            if (pointerId == fireLeftPointerId) {
                firingLeft = false;
                fireLeftPointerId = -1;
            }
            if (pointerId == fireRightPointerId) {
                firingRight = false;
                fireRightPointerId = -1;
            }
        }
        return true;
    }

    private void updateJoystick(float x, float y) {
        float dx = x - joyCenterX;
        float dy = y - joyCenterY;
        float dist = (float) Math.hypot(dx, dy);
        if (dist > joyRadius) {
            dx = (dx / dist) * joyRadius;
            dy = (dy / dist) * joyRadius;
        }
        joyKnobX = joyCenterX + dx;
        joyKnobY = joyCenterY + dy;
        moveDX = dx / joyRadius;
        moveDY = dy / joyRadius;
    }
}
