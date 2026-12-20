package com.example.mygame;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.Random;

/**
 * ล่ากระสือ 3D Style (Native Java Canvas) - v3
 * - ขยายขอบเขตแมป (WORLD_W / WORLD_H) พร้อมกล้องเลื่อนตามผู้เล่น/รถไถ
 * - กันเด้งดับ (Crash-safe SurfaceHolder loop + Thread-safe SoundManager)
 */
public class GameView extends SurfaceView implements Runnable {
    private Thread thread;
    private volatile boolean running;
    private volatile boolean disposed = false;
    private final SurfaceHolder holder;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rng = new Random();
    private final SoundManager sound;

    private float w, h;
    private float worldW, worldH;
    private float camX, camY;
    private float time = 0f;

    // Player & Vehicle (in world coordinates)
    private float playerX, playerY;
    private float facing = 0f;
    private boolean ridingTractor = true;
    private int hp = 100;
    private int kills = 0;
    private int wave = 1;
    private int ammo = 15;
    private final int maxAmmo = 15;
    private boolean reloading = false;
    private float reloadTimer = 0f;
    private int wood = 4, stone = 3, soul = 1;
    private boolean gameOver = false;
    private String bannerText = "ขึ้นขับรถไถเดินตาม";
    private float bannerTimer = 3.0f;
    private long lastShotMs = 0;
    private float spawnTimer = 1.5f;

    // World entities
    private final ArrayList<float[]> bullets = new ArrayList<>(); // x, y, vx, vy, life
    private final ArrayList<float[]> ghosts = new ArrayList<>();  // x, y, hp, type, speed, phase
    private final ArrayList<float[]> particles = new ArrayList<>(); // x, y, vx, vy, life, color
    private final ArrayList<float[]> trees = new ArrayList<>(); // x, y, scale
    private final ArrayList<float[]> stars = new ArrayList<>(); // x, y, r

    // Touch controls
    private int joyPointerId = -1;
    private float joyCx, joyCy, joyX, joyY, joyR;
    private final RectF btnFireL = new RectF();
    private final RectF btnFireR = new RectF();
    private final RectF btnReload = new RectF();
    private final RectF btnVehicle = new RectF();
    private final RectF btnCraft = new RectF();
    private final RectF btnSound = new RectF();

    public GameView(Context context) {
        super(context);
        holder = getHolder();
        sound = new SoundManager(context);
    }

    private void initScene() {
        worldW = w * 2.6f;
        worldH = h * 1.9f;
        playerX = worldW * 0.50f;
        playerY = worldH * 0.62f;
        camX = playerX - w * 0.5f;
        camY = playerY - h * 0.65f;

        joyR = Math.min(w, h) * 0.12f;
        joyCx = w * 0.11f;
        joyCy = h * 0.80f;
        joyX = joyCx;
        joyY = joyCy;

        float fireR = Math.min(w, h) * 0.088f;
        btnFireL.set(w * 0.03f, h * 0.45f - fireR, w * 0.03f + fireR * 2, h * 0.45f + fireR);
        btnFireR.set(w * 0.84f, h * 0.72f - fireR, w * 0.84f + fireR * 2, h * 0.72f + fireR);
        btnReload.set(w * 0.74f, h * 0.79f, w * 0.83f, h * 0.94f);
        btnVehicle.set(w * 0.87f, h * 0.50f, w * 0.96f, h * 0.63f);
        btnCraft.set(w * 0.86f, h * 0.115f, w * 0.975f, h * 0.19f);
        btnSound.set(w * 0.86f, h * 0.03f, w * 0.975f, h * 0.10f);

        stars.clear();
        for (int i = 0; i < 90; i++) {
            stars.add(new float[]{rng.nextFloat() * w * 1.5f, rng.nextFloat() * h * 0.45f, 1f + rng.nextFloat() * 2.2f});
        }

        trees.clear();
        for (int i = 0; i < 64; i++) {
            float tx = rng.nextFloat() * worldW;
            float ty = worldH * 0.15f + rng.nextFloat() * worldH * 0.78f;
            // Keep center dirt road corridor slightly clearer
            if (Math.abs(tx - worldW * 0.5f) < w * 0.14f) {
                tx += (tx < worldW * 0.5f) ? -w * 0.18f : w * 0.18f;
            }
            float scale = 0.7f + rng.nextFloat() * 0.8f;
            trees.add(new float[]{tx, ty, scale});
        }

        ghosts.clear();
        bullets.clear();
        particles.clear();
        spawnGhost(0);
        spawnGhost(1);
    }

    private void spawnGhost(int type) {
        if (worldW <= 0 || worldH <= 0) return;
        float angle = rng.nextFloat() * 6.28f;
        float dist = Math.min(w, h) * (0.55f + rng.nextFloat() * 0.45f);
        float gx = Math.max(80f, Math.min(worldW - 80f, playerX + (float) Math.cos(angle) * dist));
        float gy = Math.max(120f, Math.min(worldH - 80f, playerY + (float) Math.sin(angle) * dist));
        float ghp = type == 2 ? 45 + wave * 12 : 25 + wave * 6;
        float speed = type == 2 ? 54f : 38f + rng.nextFloat() * 14f;
        ghosts.add(new float[]{gx, gy, ghp, type, speed, rng.nextFloat() * 6.28f});

        if (type == 2) {
            bannerText = "ผีกระหังบินโผล่มาไกลๆ...";
            bannerTimer = 2.8f;
            sound.playKrahang();
        } else {
            bannerText = "กระสือโผล่มาไกลๆ...";
            bannerTimer = 2.6f;
            sound.playKrasueFemale();
        }
    }

    public void resume() {
        if (disposed || running) return;
        running = true;
        thread = new Thread(this, "GameLoopThread");
        thread.start();
    }

    public void pause() {
        running = false;
        sound.stopVoice();
        if (thread != null) {
            try {
                thread.join(800);
            } catch (InterruptedException ignored) {
            }
            thread = null;
        }
    }

    public void dispose() {
        if (disposed) return;
        disposed = true;
        pause();
        sound.dispose();
    }

    @Override
    public void run() {
        long prev = System.nanoTime();
        while (running && !disposed) {
            if (holder == null || holder.getSurface() == null || !holder.getSurface().isValid()) {
                try {
                    Thread.sleep(30);
                } catch (InterruptedException ignored) {
                }
                continue;
            }
            long now = System.nanoTime();
            float dt = Math.min(0.05f, Math.max(0.001f, (now - prev) / 1_000_000_000f));
            prev = now;

            try {
                update(dt);
                Canvas c = holder.lockCanvas();
                if (c != null) {
                    try {
                        drawGame(c);
                    } finally {
                        try {
                            holder.unlockCanvasAndPost(c);
                        } catch (Exception ignored) {
                        }
                    }
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void update(float dt) {
        if (w <= 0 || h <= 0) return;
        time += dt;

        if (bannerTimer > 0) bannerTimer -= dt;
        if (gameOver) return;

        // Movement via joystick across expanded world
        if (joyPointerId != -1) {
            float dx = joyX - joyCx;
            float dy = joyY - joyCy;
            float len = (float) Math.hypot(dx, dy);
            if (len > 6f) {
                float speed = ridingTractor ? 280f : 195f;
                float nx = dx / Math.max(len, joyR);
                float ny = dy / Math.max(len, joyR);
                playerX = Math.max(80f, Math.min(worldW - 80f, playerX + nx * speed * dt));
                playerY = Math.max(120f, Math.min(worldH - 80f, playerY + ny * speed * dt));
                facing = (float) Math.atan2(dy, dx);
            }
        }

        // Smooth camera follow
        float targetCamX = Math.max(0f, Math.min(Math.max(0f, worldW - w), playerX - w * 0.50f));
        float targetCamY = Math.max(0f, Math.min(Math.max(0f, worldH - h), playerY - h * 0.62f));
        camX += (targetCamX - camX) * Math.min(1f, dt * 8f);
        camY += (targetCamY - camY) * Math.min(1f, dt * 8f);

        // Reload timer
        if (reloading) {
            reloadTimer -= dt;
            if (reloadTimer <= 0) {
                reloading = false;
                ammo = maxAmmo;
            }
        }

        // Spawn ghosts
        spawnTimer -= dt;
        if (spawnTimer <= 0 && ghosts.size() < 7 + wave) {
            int type = rng.nextFloat() < 0.25f ? 2 : (rng.nextBoolean() ? 0 : 1);
            spawnGhost(type);
            spawnTimer = Math.max(2.2f, 4.6f - wave * 0.25f);
        }

        // Update bullets
        Iterator<float[]> bi = bullets.iterator();
        while (bi.hasNext()) {
            float[] b = bi.next();
            b[0] += b[2] * dt;
            b[1] += b[3] * dt;
            b[4] -= dt;
            if (b[4] <= 0 || b[0] < 0 || b[0] > worldW || b[1] < 0 || b[1] > worldH) {
                bi.remove();
                continue;
            }
            Iterator<float[]> gi = ghosts.iterator();
            while (gi.hasNext()) {
                float[] g = gi.next();
                if (Math.hypot(b[0] - g[0], b[1] - g[1]) < 38f) {
                    g[2] -= 15f;
                    sound.playSfx("hit", 0.5f);
                    spawnParticles(b[0], b[1], g[3] == 0 ? 0xFF34D399 : 0xFFFB7185, 6);
                    bi.remove();
                    if (g[2] <= 0) {
                        gi.remove();
                        kills++;
                        if (rng.nextFloat() < 0.45f) wood++;
                        if (rng.nextFloat() < 0.35f) stone++;
                        if (rng.nextFloat() < 0.55f) soul++;
                        if (kills % 8 == 0) {
                            wave++;
                            sound.playBoss();
                            bannerText = "Wave " + wave + " เริ่มแล้ว!";
                            bannerTimer = 2.8f;
                        }
                    }
                    break;
                }
            }
        }

        // Update ghosts
        Iterator<float[]> gi = ghosts.iterator();
        while (gi.hasNext()) {
            float[] g = gi.next();
            g[5] += dt * 3.0f;
            float dx = playerX - g[0];
            float dy = playerY - g[1];
            float dist = (float) Math.hypot(dx, dy);
            if (dist > 1f) {
                g[0] += (dx / dist) * g[4] * dt;
                g[1] += (dy / dist) * g[4] * dt;
            }
            if (dist < 44f) {
                hp -= 8;
                spawnParticles(playerX, playerY, 0xFFEF4444, 10);
                gi.remove();
                if (hp <= 0) {
                    hp = 0;
                    gameOver = true;
                    bannerText = "เกมโอเวอร์! แตะหน้าจอเพื่อเริ่มใหม่";
                    bannerTimer = 999f;
                }
            }
        }

        // Update particles
        Iterator<float[]> pi = particles.iterator();
        while (pi.hasNext()) {
            float[] p = pi.next();
            p[0] += p[2] * dt;
            p[1] += p[3] * dt;
            p[4] -= dt;
            if (p[4] <= 0) pi.remove();
        }
    }

    private void spawnParticles(float x, float y, int color, int count) {
        for (int i = 0; i < count; i++) {
            float ang = rng.nextFloat() * 6.28f;
            float spd = 60f + rng.nextFloat() * 140f;
            particles.add(new float[]{x, y, (float) Math.cos(ang) * spd, (float) Math.sin(ang) * spd, 0.45f, color});
        }
    }

    private void fireBullet() {
        if (gameOver || reloading) return;
        long now = System.currentTimeMillis();
        if (now - lastShotMs < 200) return;
        if (ammo <= 0) {
            startReload();
            return;
        }
        lastShotMs = now;
        ammo--;
        sound.playSfx(ridingTractor ? "gun2" : "gun1", 0.7f);

        float tx = playerX;
        float ty = playerY - 220f;
        float best = Float.MAX_VALUE;
        for (float[] g : ghosts) {
            float d = (float) Math.hypot(g[0] - playerX, g[1] - playerY);
            if (d < best) {
                best = d;
                tx = g[0];
                ty = g[1];
            }
        }
        float dx = tx - playerX;
        float dy = ty - playerY;
        float len = Math.max(1f, (float) Math.hypot(dx, dy));
        float spd = 820f;
        bullets.add(new float[]{playerX, playerY - 22f, (dx / len) * spd, (dy / len) * spd, 1.3f});
    }

    private void startReload() {
        if (reloading || ammo >= maxAmmo) return;
        reloading = true;
        reloadTimer = 1.2f;
        bannerText = "กำลังรีโหลด...";
        bannerTimer = 1.2f;
    }

    private void drawGame(Canvas c) {
        if (w == 0 || h == 0) {
            w = getWidth();
            h = getHeight();
            if (w <= 0 || h <= 0) return;
            initScene();
        }

        // 1. Night sky
        paint.setShader(new LinearGradient(0, 0, 0, h * 0.42f,
                0xFF0A1426, 0xFF1A2B3D, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h * 0.42f, paint);
        paint.setShader(null);

        paint.setColor(0xFFDCEBFF);
        for (float[] s : stars) {
            float sx = ((s[0] - camX * 0.15f) % w + w) % w;
            paint.setAlpha(150 + (int) (Math.sin(time * 2 + s[0]) * 75));
            c.drawCircle(sx, s[1], s[2], paint);
        }
        paint.setAlpha(255);

        // 2. Ground grass
        paint.setShader(new LinearGradient(0, h * 0.30f, 0, h,
                0xFF16261B, 0xFF0E1A11, Shader.TileMode.CLAMP));
        c.drawRect(0, h * 0.30f, w, h, paint);
        paint.setShader(null);

        // 3. Dirt road corridor in world coordinates
        float roadCenterX = worldW * 0.50f - camX;
        Path road = new Path();
        road.moveTo(roadCenterX - w * 0.08f, 0);
        road.quadTo(roadCenterX - w * 0.22f, h * 0.5f, roadCenterX - w * 0.16f, h);
        road.lineTo(roadCenterX + w * 0.16f, h);
        road.quadTo(roadCenterX + w * 0.22f, h * 0.5f, roadCenterX + w * 0.08f, 0);
        road.close();
        paint.setColor(0xFF423626);
        c.drawPath(road, paint);

        // 4. Forest trees (culled to screen + camera offset)
        for (float[] tr : trees) {
            float tx = tr[0] - camX;
            float ty = tr[1] - camY;
            if (tx < -120 || tx > w + 120 || ty < -120 || ty > h + 160) continue;
            float sc = tr[2];
            paint.setColor(0xFF2B1D14);
            c.drawRect(tx - 10 * sc, ty - 70 * sc, tx + 10 * sc, ty + 20 * sc, paint);
            paint.setColor(0xFF15301C);
            c.drawCircle(tx, ty - 82 * sc, 46 * sc, paint);
            paint.setColor(0xFF1D4026);
            c.drawCircle(tx - 24 * sc, ty - 68 * sc, 30 * sc, paint);
            c.drawCircle(tx + 24 * sc, ty - 68 * sc, 30 * sc, paint);
        }

        float sx = playerX - camX;
        float sy = playerY - camY;

        // 5. Tractor headlight cone
        if (ridingTractor) {
            Path beam = new Path();
            beam.moveTo(sx - 18, sy - 40);
            beam.lineTo(sx - 190, sy - 270);
            beam.lineTo(sx + 130, sy - 270);
            beam.lineTo(sx + 12, sy - 40);
            beam.close();
            paint.setShader(new RadialGradient(sx - 10, sy - 50, 270,
                    0x66FFE9A3, 0x00FFE9A3, Shader.TileMode.CLAMP));
            c.drawPath(beam, paint);
            paint.setShader(null);
        }

        // 6. Floating Krasue & Krahang
        for (float[] g : ghosts) {
            float gx = g[0] - camX;
            float gy = (g[1] - camY) + (float) Math.sin(g[5]) * 10f;
            int glow = g[3] == 0 ? 0xAA34D399 : (g[3] == 1 ? 0xAAFB7185 : 0xAAF59E0B);
            int core = g[3] == 0 ? 0xFF6EE7B7 : (g[3] == 1 ? 0xFFFDA4AF : 0xFFFCD34D);
            paint.setShader(new RadialGradient(gx, gy, 48, glow, 0x00000000, Shader.TileMode.CLAMP));
            c.drawCircle(gx, gy, 48, paint);
            paint.setShader(null);
            paint.setColor(core);
            c.drawCircle(gx, gy - 8, 16, paint);
            paint.setColor(0xFF1F2937);
            c.drawCircle(gx - 5, gy - 10, 3, paint);
            c.drawCircle(gx + 5, gy - 10, 3, paint);
        }

        // 7. Player + Tractor & Trailer
        if (ridingTractor) {
            paint.setColor(0xFF1D4ED8);
            c.drawRoundRect(new RectF(sx - 38, sy - 48, sx + 2, sy - 8), 8, 8, paint);
            paint.setColor(0xFFDC2626);
            c.drawRoundRect(new RectF(sx - 34, sy - 62, sx - 2, sy - 38), 6, 6, paint);
            paint.setColor(0xFF111827);
            c.drawCircle(sx - 22, sy - 6, 18, paint);
            paint.setColor(0xFF6B4F35);
            c.drawRoundRect(new RectF(sx + 18, sy - 34, sx + 128, sy + 18), 8, 8, paint);
            paint.setColor(0xFF4B3621);
            c.drawLine(sx + 2, sy - 22, sx + 18, sy - 12, paint);
            c.drawCircle(sx + 76, sy + 24, 18, paint);
            paint.setColor(0xFF3F6212);
            c.drawCircle(sx + 40, sy - 56, 14, paint);
            c.drawRoundRect(new RectF(sx + 26, sy - 44, sx + 54, sy - 18), 6, 6, paint);
        } else {
            paint.setColor(0xFF059669);
            c.drawRoundRect(new RectF(sx - 16, sy - 30, sx + 16, sy + 10), 6, 6, paint);
            paint.setColor(0xFFF1C27D);
            c.drawCircle(sx, sy - 42, 13, paint);
        }

        // 8. Bullets & Particles
        paint.setColor(0xFFFEF08A);
        for (float[] b : bullets) c.drawCircle(b[0] - camX, b[1] - camY, 6, paint);
        for (float[] p : particles) {
            paint.setColor((int) p[5]);
            paint.setAlpha((int) Math.max(0, p[4] * 255 * 2));
            c.drawCircle(p[0] - camX, p[1] - camY, 5, paint);
        }
        paint.setAlpha(255);

        // 9. HUD Overlay
        drawHud(c);
    }

    private void drawHud(Canvas c) {
        drawPill(c, w * 0.02f, h * 0.03f, w * 0.22f, h * 0.095f, "HP: " + hp, 0xCC1E293B, Color.WHITE);
        paint.setColor(0xFF0F172A);
        c.drawRoundRect(new RectF(w * 0.02f, h * 0.135f, w * 0.22f, h * 0.16f), 10, 10, paint);
        paint.setColor(0xFF10B981);
        float hpRatio = Math.max(0f, hp / 100f);
        c.drawRoundRect(new RectF(w * 0.02f, h * 0.135f, w * 0.02f + w * 0.20f * hpRatio, h * 0.16f), 10, 10, paint);

        paint.setColor(Color.WHITE);
        paint.setTextSize(26f);
        c.drawText("ไม้ " + wood + "   หิน " + stone + "   วิญญาณ " + soul, w * 0.025f, h * 0.21f, paint);

        drawPill(c, w * 0.28f, h * 0.03f, w * 0.43f, h * 0.095f, "ปราบกระสือ: " + kills, 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.44f, h * 0.03f, w * 0.54f, h * 0.095f, "Wave: " + wave, 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.55f, h * 0.03f, w * 0.69f, h * 0.095f, "กระสุน: " + ammo + "/" + maxAmmo, 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.70f, h * 0.03f, w * 0.85f, h * 0.095f, ridingTractor ? "รถไถเดินตาม" : "เดินเท้า", 0xCC1E293B, Color.WHITE);
        drawPill(c, btnSound.left, btnSound.top, btnSound.right, btnSound.bottom,
                sound.isEnabled() ? "เสียง: เปิด" : "เสียง: ปิด", 0xCC1E293B, Color.WHITE);
        drawPill(c, btnCraft.left, btnCraft.top, btnCraft.right, btnCraft.bottom, "คราฟของ", 0xCCF59E0B, 0xFF111827);

        if (bannerTimer > 0 && bannerText != null) {
            drawPill(c, w * 0.34f, h * 0.24f, w * 0.66f, h * 0.31f, bannerText, 0xCC111827, 0xFFFDE68A);
        }

        drawCircleBtn(c, btnFireL, "ยิง L", 0x66374151, Color.WHITE);
        drawCircleBtn(c, btnFireR, "ยิง R", 0x66374151, Color.WHITE);
        drawCircleBtn(c, btnReload, "รีโหลด", 0x661F2937, Color.WHITE);
        drawCircleBtn(c, btnVehicle, ridingTractor ? "ลงรถ" : "ขึ้นรถ", 0x7710B981, Color.WHITE);

        paint.setColor(0x55374151);
        c.drawCircle(joyCx, joyCy, joyR, paint);
        paint.setColor(0xCCFFFFFF);
        c.drawCircle(joyX, joyY, joyR * 0.38f, paint);
    }

    private void drawPill(Canvas c, float l, float t, float r, float b, String text, int bg, int fg) {
        paint.setColor(bg);
        c.drawRoundRect(new RectF(l, t, r, b), 18, 18, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setColor(0x55FFFFFF);
        c.drawRoundRect(new RectF(l, t, r, b), 18, 18, paint);
        paint.setStyle(Paint.Style.FILL);

        paint.setColor(fg);
        paint.setTextSize(24f);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(text, (l + r) * 0.5f, (t + b) * 0.5f + 8f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawCircleBtn(Canvas c, RectF rect, String label, int bg, int fg) {
        float cx = rect.centerX(), cy = rect.centerY(), rad = Math.min(rect.width(), rect.height()) * 0.5f;
        paint.setColor(bg);
        c.drawCircle(cx, cy, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(0x99FFFFFF);
        c.drawCircle(cx, cy, rad, paint);
        paint.setStyle(Paint.Style.FILL);

        paint.setColor(fg);
        paint.setTextSize(24f);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, cx, cy + 8f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (disposed || w <= 0 || h <= 0) return true;
        int action = e.getActionMasked();
        int idx = e.getActionIndex();
        int pid = e.getPointerId(idx);
        float x = e.getX(idx);
        float y = e.getY(idx);

        if (gameOver && action == MotionEvent.ACTION_DOWN) {
            hp = 100;
            kills = 0;
            wave = 1;
            ammo = maxAmmo;
            ghosts.clear();
            bullets.clear();
            gameOver = false;
            spawnGhost(0);
            return true;
        }

        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_POINTER_DOWN) {
            if (btnFireL.contains(x, y) || btnFireR.contains(x, y)) {
                fireBullet();
                return true;
            }
            if (btnReload.contains(x, y)) {
                startReload();
                return true;
            }
            if (btnVehicle.contains(x, y)) {
                ridingTractor = !ridingTractor;
                bannerText = ridingTractor ? "ขึ้นขับรถไถเดินตาม" : "ลงจากรถแล้ว";
                bannerTimer = 2.0f;
                return true;
            }
            if (btnSound.contains(x, y)) {
                sound.toggle();
                return true;
            }
            if (btnCraft.contains(x, y)) {
                if (wood >= 2 && stone >= 1) {
                    wood -= 2;
                    stone -= 1;
                    hp = Math.min(100, hp + 25);
                    sound.playSfx("craft", 0.7f);
                    bannerText = "คราฟยาฟื้นฟู HP +25!";
                } else {
                    bannerText = "วัตถุดิบไม่พอ (ใช้ ไม้ 2, หิน 1)";
                }
                bannerTimer = 2.2f;
                return true;
            }
            if (x < w * 0.42f && joyPointerId == -1) {
                joyPointerId = pid;
                joyX = x;
                joyY = y;
                return true;
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                if (e.getPointerId(i) == joyPointerId) {
                    float mx = e.getX(i), my = e.getY(i);
                    float dx = mx - joyCx, dy = my - joyCy;
                    float dist = (float) Math.hypot(dx, dy);
                    if (dist > joyR) {
                        joyX = joyCx + (dx / dist) * joyR;
                        joyY = joyCy + (dy / dist) * joyR;
                    } else {
                        joyX = mx;
                        joyY = my;
                    }
                }
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) {
            if (pid == joyPointerId) {
                joyPointerId = -1;
                joyX = joyCx;
                joyY = joyCy;
            }
            return true;
        }
        return true;
    }
}
