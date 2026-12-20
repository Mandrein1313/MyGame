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
import android.graphics.PixelFormat;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * ล่ากระสือ 3D (Native Java Third-Person Perspective) - v7
 * - มุมกล้อง 3D แบบบุคคลที่ 3 (เห็นหลังตัวละคร/รถไถพ่วงไม้ ป่าลึก เส้นขอบฟ้า เรดาร์ และเป้าเล็ง)
 * - รองรับการลากพื้นที่ขวา/กลางเพื่อหมุนมุมกล้อง (Yaw) + จอยซ้ายเดิน + ปุ่มครบตามภาพเว็บ
 * - คงระบบกันเด้งดับ (Crash-safe SurfaceHolder + Thread-safe SoundManager)
 */
public class GameView extends SurfaceView implements Runnable {
    private Thread thread;
    private final java.util.concurrent.atomic.AtomicBoolean running = new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile boolean disposed = false;
    private volatile boolean surfaceReady = false;
    private final Object surfaceLock = new Object();
    private boolean sceneInitialized = false;
    private final SurfaceHolder holder;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint skyPaint = new Paint();
    private final Paint groundPaint = new Paint();
    private final Random rng = new Random();
    private final SoundManager sound;

    private float w, h;
    private float cachedHorizonY = -1f;
    private float cachedShaderW = -1f;
    private float cachedShaderH = -1f;
    private float time = 0f;

    // 3D World state (x, z in meters, yaw in radians)
    private float px = 0f, pz = 0f;
    private float yaw = 0f; // 0 = looking toward -Z
    private float camDist = 6.2f;
    private float camHeight = 2.6f;

    private boolean ridingTractor = false;
    private int hp = 100;
    private int builtCount = 0;
    private int wave = 1;
    private int ammo = 15;
    private final int maxAmmo = 15;
    private int weaponIdx = 0; // 0=ปืนสั้น, 1=ลูกซอง
    private boolean reloading = false;
    private float reloadTimer = 0f;
    private int combo = 0;
    private float dashCooldown = 0f;
    private int wood = 8, stone = 6, soul = 0, med = 1;
    private boolean gameOver = false;
    private String bannerText = "ล่ากระสือ 3D - เดินสำรวจป่ากลางคืน";
    private float bannerTimer = 3.0f;
    private long lastShotMs = 0;
    private float spawnTimer = 2.2f;

    // World props: [x, z, height, radius, kind(0=tree,1=palm,2=rock,3=dog)]
    private final List<float[]> props = new ArrayList<>();
    // Ghosts: [x, z, yOffset, hp, type(0=green,1=red,2=krahang), phase]
    private final List<float[]> ghosts = new ArrayList<>();
    // 3D bullets: [x, y, z, vx, vy, vz, life]
    private final List<float[]> bullets = new ArrayList<>();
    // Stars: [u, v, r]
    private final List<float[]> stars = new ArrayList<>();

    // Touch controls
    private int joyPointerId = -1;
    private float joyCx, joyCy, joyX, joyY, joyR;
    private int lookPointerId = -1;
    private float lastLookX = 0f;

    private final RectF btnFireL = new RectF();
    private final RectF btnFireR = new RectF();
    private final RectF btnVehicle = new RectF();
    private final RectF btnWeapon = new RectF();
    private final RectF btnDash = new RectF();
    private final RectF btnLoot = new RectF();
    private final RectF btnReload = new RectF();
    private final RectF btnCraft = new RectF();
    private final RectF btnSound = new RectF();
    private final RectF radarRect = new RectF();

    private static class RenderItem {
        float depth;
        int kind; // 0=prop, 1=ghost, 2=player
        float[] data;
        RenderItem(float depth, int kind, float[] data) {
            this.depth = depth;
            this.kind = kind;
            this.data = data;
        }
    }

    public GameView(Context context) {
        super(context);
        holder = getHolder();
        // A game SurfaceView must be opaque. This prevents the window behind it
        // from showing through while Android swaps buffers during lifecycle changes.
        holder.setFormat(PixelFormat.OPAQUE);
        setFocusable(true);
        sound = new SoundManager(context);
        holder.addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder hHolder) {
                synchronized (surfaceLock) {
                    surfaceReady = true;
                    cachedHorizonY = -1f;
                }
            }

            @Override
            public void surfaceChanged(SurfaceHolder hHolder, int format, int width, int height) {
                if (width > 0 && height > 0) {
                    synchronized (surfaceLock) {
                        surfaceReady = true;
                        boolean sizeChanged = w != width || h != height;
                        w = width;
                        h = height;
                        cachedHorizonY = -1f;
                        if (!sceneInitialized || (sizeChanged && props.isEmpty())) {
                            initScene();
                            sceneInitialized = true;
                        } else {
                            updateLayoutOnly();
                        }
                    }
                    if (!disposed) {
                        resume();
                    }
                }
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder hHolder) {
                synchronized (surfaceLock) {
                    surfaceReady = false;
                    cachedHorizonY = -1f;
                }
            }
        });
    }

    private void updateLayoutOnly() {
        joyR = Math.min(w, h) * 0.145f;
        joyCx = w * 0.135f;
        joyCy = h * 0.78f;
        if (joyPointerId == -1) {
            joyX = joyCx;
            joyY = joyCy;
        }

        float fireR = Math.min(w, h) * 0.095f;
        btnFireL.set(w * 0.09f, h * 0.40f, w * 0.09f + fireR * 2, h * 0.40f + fireR * 2);
        btnFireR.set(w * 0.855f, h * 0.71f, w * 0.855f + fireR * 2, h * 0.71f + fireR * 2);
        float bw = w * 0.082f, bh = h * 0.155f, by = h * 0.79f;
        btnVehicle.set(w * 0.455f, by, w * 0.455f + bw, by + bh);
        btnWeapon.set(w * 0.545f, by, w * 0.545f + bw, by + bh);
        btnDash.set(w * 0.635f, by, w * 0.635f + bw, by + bh);
        btnLoot.set(w * 0.725f, by, w * 0.725f + bw, by + bh);
        btnReload.set(w * 0.815f, by, w * 0.815f + bw * 0.9f, by + bh);
        btnCraft.set(w * 0.795f, h * 0.255f, w * 0.885f, h * 0.345f);
        btnSound.set(w * 0.892f, h * 0.255f, w * 0.985f, h * 0.345f);
        float radarSize = Math.min(w, h) * 0.28f;
        radarRect.set(w - radarSize - w * 0.015f, h * 0.37f, w - w * 0.015f, h * 0.37f + radarSize);
    }

    private void initScene() {
        updateLayoutOnly();

        stars.clear();
        for (int i = 0; i < 80; i++) {
            stars.add(new float[]{rng.nextFloat(), rng.nextFloat() * 0.35f, 1.2f + rng.nextFloat() * 2.2f});
        }

        props.clear();
        for (int i = 0; i < 75; i++) {
            float angle = rng.nextFloat() * 6.28318f;
            float dist = 7f + rng.nextFloat() * 68f;
            float x = (float) Math.cos(angle) * dist;
            float z = (float) Math.sin(angle) * dist;
            int kind = i % 14 == 0 ? 3 : (i % 6 == 0 ? 2 : (i % 3 == 0 ? 1 : 0));
            float height = kind == 1 ? 6.5f + rng.nextFloat() * 3.5f : (kind == 2 ? 1.1f : 4.2f + rng.nextFloat() * 2.8f);
            props.add(new float[]{x, z, height, 0.7f, kind});
        }

        ghosts.clear();
        bullets.clear();
        spawnGhost(0);
        spawnGhost(1);
    }

    private void spawnGhost(int type) {
        float ang = rng.nextFloat() * 6.28318f;
        float dist = 16f + rng.nextFloat() * 18f;
        float gx = px + (float) Math.cos(ang) * dist;
        float gz = pz + (float) Math.sin(ang) * dist;
        float yOff = type == 2 ? 3.4f : 1.7f;
        float ghp = type == 2 ? 50 + wave * 12 : 26 + wave * 6;
        ghosts.add(new float[]{gx, gz, yOff, ghp, type, rng.nextFloat() * 6.28f});

        if (type == 2) {
            bannerText = "ผีกระหังบินโผล่มาไกลๆ...";
            bannerTimer = 2.6f;
            sound.playKrahang();
        } else {
            bannerText = "กระสือโผล่มาไกลๆ...";
            bannerTimer = 2.4f;
            sound.playKrasueFemale();
        }
    }

    public void resume() {
        if (disposed) return;
        if (running.compareAndSet(false, true)) {
            Thread old = thread;
            if (old != null && old.isAlive()) {
                try { old.join(300); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            }
            thread = new Thread(this, "GameLoopThread");
            thread.start();
        }
    }

    public void pause() {
        running.set(false);
        sound.stopVoice();
        Thread t = thread;
        if (t != null && t != Thread.currentThread()) {
            try {
                t.join(800);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (!t.isAlive()) {
                thread = null;
            }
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
        while (running.get() && !disposed) {
            boolean ready;
            synchronized (surfaceLock) {
                ready = surfaceReady && holder.getSurface() != null && holder.getSurface().isValid();
            }
            if (!ready) {
                try { Thread.sleep(25); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
                prev = System.nanoTime();
                continue;
            }
            long now = System.nanoTime();
            float dt = Math.min(0.05f, Math.max(0.001f, (now - prev) / 1_000_000_000f));
            prev = now;
            Canvas c = null;
            try {
                update(dt);
                boolean ok;
                synchronized (surfaceLock) {
                    ok = running.get() && !disposed && surfaceReady && holder.getSurface() != null && holder.getSurface().isValid();
                }
                if (!ok) continue;
                c = holder.lockCanvas();
                if (c != null) {
                    if (w <= 0 || h <= 0) {
                        w = c.getWidth();
                        h = c.getHeight();
                        if (w > 0 && h > 0 && !sceneInitialized) {
                            initScene();
                            sceneInitialized = true;
                        }
                    }
                    draw3D(c);
                }
            } catch (IllegalArgumentException ignored) {
            } catch (IllegalStateException ignored) {
            } catch (Exception ignored) {
            } finally {
                if (c != null) {
                    try { holder.unlockCanvasAndPost(c); } catch (Exception ignored) { }
                }
            }
        }
    }

    private void update(float dt) {
        if (w <= 0 || h <= 0) return;
        time += dt;
        if (bannerTimer > 0) bannerTimer -= dt;
        if (dashCooldown > 0) dashCooldown -= dt;
        if (gameOver) return;

        // Joystick movement relative to camera yaw
        if (joyPointerId != -1) {
            float dx = (joyX - joyCx) / Math.max(1f, joyR);
            float dy = (joyY - joyCy) / Math.max(1f, joyR);
            float mag = (float) Math.hypot(dx, dy);
            if (mag > 0.12f) {
                float speed = ridingTractor ? 10.5f : 6.8f;
                float forwardX = (float) Math.sin(yaw);
                float forwardZ = -(float) Math.cos(yaw);
                float rightX = (float) Math.cos(yaw);
                float rightZ = (float) Math.sin(yaw);
                float moveX = forwardX * (-dy) + rightX * dx;
                float moveZ = forwardZ * (-dy) + rightZ * dx;
                px = Math.max(-75f, Math.min(75f, px + moveX * speed * dt));
                pz = Math.max(-75f, Math.min(75f, pz + moveZ * speed * dt));
            }
        }

        if (reloading) {
            reloadTimer -= dt;
            if (reloadTimer <= 0) {
                reloading = false;
                ammo = maxAmmo;
            }
        }

        spawnTimer -= dt;
        if (spawnTimer <= 0 && ghosts.size() < 6 + wave) {
            int type = rng.nextFloat() < 0.25f ? 2 : (rng.nextBoolean() ? 0 : 1);
            spawnGhost(type);
            spawnTimer = Math.max(2.6f, 5.2f - wave * 0.25f);
        }

        // Bullets
        Iterator<float[]> bi = bullets.iterator();
        while (bi.hasNext()) {
            float[] b = bi.next();
            b[0] += b[3] * dt;
            b[1] += b[4] * dt;
            b[2] += b[5] * dt;
            b[6] -= dt;
            if (b[6] <= 0) {
                bi.remove();
                continue;
            }
            Iterator<float[]> gi = ghosts.iterator();
            while (gi.hasNext()) {
                float[] g = gi.next();
                float d = (float) Math.hypot(b[0] - g[0], b[2] - g[1]);
                if (d < 2.2f) {
                    g[3] -= (weaponIdx == 1 ? 22f : 14f);
                    sound.playSfx("hit", 0.5f);
                    bi.remove();
                    if (g[3] <= 0) {
                        gi.remove();
                        combo++;
                        if (rng.nextFloat() < 0.5f) wood++;
                        if (rng.nextFloat() < 0.4f) stone++;
                        if (rng.nextFloat() < 0.6f) soul++;
                        if (combo % 6 == 0) {
                            wave++;
                            sound.playBoss();
                            bannerText = "Wave " + wave + " เริ่มแล้ว!";
                            bannerTimer = 2.6f;
                        }
                    }
                    break;
                }
            }
        }

        // Ghosts chase player
        Iterator<float[]> gi = ghosts.iterator();
        while (gi.hasNext()) {
            float[] g = gi.next();
            g[5] += dt * 3.2f;
            float dx = px - g[0];
            float dz = pz - g[1];
            float dist = (float) Math.hypot(dx, dz);
            if (dist > 0.2f) {
                float spd = g[4] == 2 ? 3.5f : 2.6f;
                g[0] += (dx / dist) * spd * dt;
                g[1] += (dz / dist) * spd * dt;
            }
            if (dist < 1.8f) {
                hp -= 8;
                combo = 0;
                gi.remove();
                if (hp <= 0) {
                    hp = 0;
                    gameOver = true;
                    bannerText = "เกมโอเวอร์! แตะหน้าจอเพื่อเริ่มใหม่";
                    bannerTimer = 999f;
                }
            }
        }
    }

    private void fireGun() {
        if (gameOver || reloading) return;
        long now = System.currentTimeMillis();
        if (now - lastShotMs < (weaponIdx == 1 ? 420 : 210)) return;
        if (ammo <= 0) {
            startReload();
            return;
        }
        lastShotMs = now;
        ammo--;
        sound.playSfx(weaponIdx == 1 ? "gun2" : "gun1", 0.75f);

        float fx = (float) Math.sin(yaw);
        float fz = -(float) Math.cos(yaw);
        float spd = 48f;
        bullets.add(new float[]{px + fx * 1.2f, 1.5f, pz + fz * 1.2f, fx * spd, 0f, fz * spd, 1.2f});
    }

    private void startReload() {
        if (reloading || ammo >= maxAmmo) return;
        reloading = true;
        reloadTimer = 1.1f;
        bannerText = "กำลังรีโหลด...";
        bannerTimer = 1.1f;
    }

    private void triggerDash() {
        if (dashCooldown > 0) return;
        dashCooldown = 1.6f;
        px += (float) Math.sin(yaw) * 5.2f;
        pz += -(float) Math.cos(yaw) * 5.2f;
        bannerText = "พุ่งตัว!";
        bannerTimer = 0.8f;
    }

    private void gatherNearby() {
        wood += 1;
        stone += 1;
        sound.playSfx("gather", 0.6f);
        bannerText = "เก็บของ (+ไม้ 1, +หิน 1)";
        bannerTimer = 1.2f;
    }

    // Project world (x, y, z) relative to third-person camera into screen [sx, sy, scale]
    private float[] project(float wx, float wy, float wz, float camX, float camY, float camZ, float fov) {
        float dx = wx - camX;
        float dy = wy - camY;
        float dz = wz - camZ;

        float cosY = (float) Math.cos(-yaw);
        float sinY = (float) Math.sin(-yaw);
        float rx = dx * cosY - dz * sinY;
        float rz = dx * sinY + dz * cosY;

        // Camera looks along -Z, so in front means rz < -0.5
        float depth = -rz;
        if (depth < 0.6f) return null;
        float scale = fov / depth;
        float sx = w * 0.5f + rx * scale;
        float sy = h * 0.56f - dy * scale;
        return new float[]{sx, sy, scale, depth};
    }

    private void draw3D(Canvas c) {
        if (w == 0 || h == 0) {
            w = getWidth();
            h = getHeight();
            if (w <= 0 || h <= 0) return;
            synchronized (surfaceLock) {
                if (!sceneInitialized) {
                    initScene();
                    sceneInitialized = true;
                } else {
                    updateLayoutOnly();
                }
            }
        }

        float horizonY = h * 0.54f;
        if (Math.abs(cachedHorizonY - horizonY) > 0.5f
                || Math.abs(cachedShaderW - w) > 0.5f
                || Math.abs(cachedShaderH - h) > 0.5f) {
            cachedHorizonY = horizonY;
            cachedShaderW = w;
            cachedShaderH = h;
            skyPaint.reset();
            skyPaint.setAntiAlias(true);
            skyPaint.setStyle(Paint.Style.FILL);
            skyPaint.setShader(new LinearGradient(0, 0, 0, Math.max(1f, horizonY),
                    0xFF0A1426, 0xFF23394D, Shader.TileMode.CLAMP));
            groundPaint.reset();
            groundPaint.setAntiAlias(true);
            groundPaint.setStyle(Paint.Style.FILL);
            groundPaint.setShader(new LinearGradient(0, horizonY, 0, Math.max(horizonY + 1f, h),
                    0xFF243832, 0xFF3E5248, Shader.TileMode.CLAMP));
        }

        // Clear frame with explicit opaque RGB (avoid software buffer tinting)
        c.drawRGB(10, 20, 38);
        paint.reset();
        paint.setAntiAlias(true);
        paint.setStyle(Paint.Style.FILL);
        paint.setColorFilter(null);
        paint.setXfermode(null);
        paint.setShader(null);

        // 1. Night Sky
        c.drawRect(0, 0, w, horizonY, skyPaint);

        paint.setColor(0xFFE2E8F0);
        for (float[] s : stars) {
            float sx = ((s[0] * w - yaw * 180f) % w + w) % w;
            c.drawCircle(sx, s[1] * h, s[2], paint);
        }

        // 2. Ground plane
        c.drawRect(0, horizonY, w, h, groundPaint);

        float camX = px - (float) Math.sin(yaw) * camDist;
        float camZ = pz - -(float) Math.cos(yaw) * camDist;
        float fov = h * 0.72f;

        // Collect depth-sorted objects
        List<RenderItem> items = new ArrayList<>();
        for (float[] p : props) {
            float d = (float) Math.hypot(p[0] - camX, p[1] - camZ);
            if (d < 65f) items.add(new RenderItem(d, 0, p));
        }
        for (float[] g : ghosts) {
            float d = (float) Math.hypot(g[0] - camX, g[1] - camZ);
            items.add(new RenderItem(d, 1, g));
        }
        float pDepth = (float) Math.hypot(px - camX, pz - camZ);
        items.add(new RenderItem(pDepth, 2, new float[]{px, pz}));

        Collections.sort(items, new Comparator<RenderItem>() {
            @Override
            public int compare(RenderItem a, RenderItem b) {
                return Float.compare(b.depth, a.depth);
            }
        });

        for (RenderItem it : items) {
            if (it.kind == 0) {
                drawProp3D(c, it.data, camX, camHeight, camZ, fov);
            } else if (it.kind == 1) {
                drawGhost3D(c, it.data, camX, camHeight, camZ, fov);
            } else {
                drawPlayer3D(c, camX, camHeight, camZ, fov);
            }
        }

        // Bullets
        paint.setColor(0xFFFEF08A);
        for (float[] b : bullets) {
            float[] pr = project(b[0], b[1], b[2], camX, camHeight, camZ, fov);
            if (pr != null) c.drawCircle(pr[0], pr[1], Math.max(3f, 18f * pr[2]), paint);
        }

        // Crosshair
        float chX = w * 0.5f, chY = h * 0.55f;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(0xCCFFFFFF);
        c.drawCircle(chX, chY, 16f, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFFACC15);
        c.drawCircle(chX, chY, 4.5f, paint);

        drawHud(c);
    }

    private void drawProp3D(Canvas c, float[] p, float camX, float camY, float camZ, float fov) {
        float[] base = project(p[0], 0f, p[1], camX, camY, camZ, fov);
        float[] top = project(p[0], p[2], p[1], camX, camY, camZ, fov);
        if (base == null || top == null) return;
        float hPx = Math.max(6f, base[1] - top[1]);
        int kind = (int) p[4];

        if (kind == 2) {
            paint.setColor(0xFF475569);
            c.drawOval(new RectF(base[0] - hPx * 0.7f, base[1] - hPx * 0.45f, base[0] + hPx * 0.7f, base[1] + hPx * 0.15f), paint);
            return;
        }
        if (kind == 3) {
            paint.setColor(0xFF1F2937);
            c.drawRect(base[0] - hPx * 0.35f, base[1] - hPx * 0.4f, base[0] + hPx * 0.35f, base[1], paint);
            return;
        }
        // Trunk
        float trunkW = Math.max(3f, hPx * 0.11f);
        paint.setColor(0xFF4A3222);
        c.drawRect(base[0] - trunkW * 0.5f, top[1] + hPx * 0.25f, base[0] + trunkW * 0.5f, base[1], paint);
        // Canopy
        paint.setColor(kind == 1 ? 0xFF1E3A2F : 0xFF13221C);
        if (kind == 1) {
            c.drawOval(new RectF(top[0] - hPx * 0.45f, top[1] - hPx * 0.08f, top[0] + hPx * 0.45f, top[1] + hPx * 0.18f), paint);
        } else {
            c.drawCircle(top[0], top[1] + hPx * 0.22f, Math.max(6f, hPx * 0.26f), paint);
        }
    }

    private void drawGhost3D(Canvas c, float[] g, float camX, float camY, float camZ, float fov) {
        float bob = (float) Math.sin(g[5]) * 0.35f;
        float[] pr = project(g[0], g[2] + bob, g[1], camX, camY, camZ, fov);
        if (pr == null) return;
        float r = Math.max(8f, 55f * pr[2]);
        int type = (int) g[4];
        int glow = type == 0 ? 0xAA34D399 : (type == 1 ? 0xAAFB7185 : 0xAAF59E0B);
        int core = type == 0 ? 0xFF6EE7B7 : (type == 1 ? 0xFFFDA4AF : 0xFFFCD34D);

        float glowR = Math.max(12f, r * 2.1f);
        paint.setShader(new RadialGradient(pr[0], pr[1], glowR, glow, 0x00000000, Shader.TileMode.CLAMP));
        c.drawCircle(pr[0], pr[1], glowR, paint);
        paint.setShader(null);
        paint.setColorFilter(null);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(core);
        c.drawCircle(pr[0], pr[1], r, paint);
    }

    private void drawPlayer3D(Canvas c, float camX, float camY, float camZ, float fov) {
        float[] pr = project(px, 0f, pz, camX, camY, camZ, fov);
        if (pr == null) return;
        float sc = Math.min(2.2f, Math.max(0.55f, pr[2] * 0.14f));
        float x = pr[0], y = pr[1];

        if (ridingTractor) {
            paint.setColor(0xFF1D4ED8);
            c.drawRoundRect(new RectF(x - 36 * sc, y - 44 * sc, x + 26 * sc, y - 6 * sc), 8 * sc, 8 * sc, paint);
            paint.setColor(0xFF6B4F35);
            c.drawRoundRect(new RectF(x - 42 * sc, y + 4 * sc, x + 42 * sc, y + 46 * sc), 8 * sc, 8 * sc, paint);
        }
        // Legs
        paint.setColor(0xFF0F2942);
        c.drawRect(x - 16 * sc, y - 24 * sc, x - 2 * sc, y, paint);
        c.drawRect(x + 2 * sc, y - 24 * sc, x + 16 * sc, y, paint);
        // Torso
        paint.setColor(0xFF0D6E52);
        c.drawRoundRect(new RectF(x - 22 * sc, y - 68 * sc, x + 22 * sc, y - 22 * sc), 6 * sc, 6 * sc, paint);
        // Gun arm
        paint.setColor(0xFF1F2937);
        c.drawRect(x + 18 * sc, y - 58 * sc, x + 36 * sc, y - 44 * sc, paint);
        // Head + hat
        paint.setColor(0xFFE5BE90);
        c.drawCircle(x, y - 84 * sc, 18 * sc, paint);
        paint.setColor(0xFF1E3A2F);
        c.drawRoundRect(new RectF(x - 20 * sc, y - 104 * sc, x + 20 * sc, y - 90 * sc), 6 * sc, 6 * sc, paint);
    }

    private void drawHud(Canvas c) {
        paint.reset();
        paint.setAntiAlias(true);
        paint.setStyle(Paint.Style.FILL);
        paint.setColorFilter(null);
        paint.setXfermode(null);
        paint.setShader(null);
        // Title
        paint.setColor(Color.WHITE);
        paint.setTextSize(30f);
        c.drawText("ล่ากระสือ 3D", w * 0.025f, h * 0.065f, paint);

        // HP bar
        drawPill(c, w * 0.025f, h * 0.095f, w * 0.30f, h * 0.165f, "HP: " + hp, 0xCC1E293B, Color.WHITE);
        paint.setColor(0xFF0F172A);
        c.drawRoundRect(new RectF(w * 0.025f, h * 0.185f, w * 0.30f, h * 0.215f), 10, 10, paint);
        paint.setColor(0xFF10B981);
        float hpRatio = Math.max(0f, Math.min(1f, hp / 100f));
        c.drawRoundRect(new RectF(w * 0.025f, h * 0.185f, w * 0.025f + w * 0.275f * hpRatio, h * 0.215f), 10, 10, paint);

        paint.setColor(Color.WHITE);
        paint.setTextSize(24f);
        c.drawText("ไม้ " + wood + "   หิน " + stone + "   วิญญาณ " + soul + "   ยา " + med, w * 0.03f, h * 0.265f, paint);

        // Top right chips
        drawPill(c, w * 0.39f, h * 0.03f, w * 0.51f, h * 0.10f, "สร้างแล้ว: " + builtCount, 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.52f, h * 0.03f, w * 0.60f, h * 0.10f, "เวฟ: " + wave, 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.61f, h * 0.03f, w * 0.75f, h * 0.10f, "เครื่องมือ: มือเปล่า", 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.76f, h * 0.03f, w * 0.87f, h * 0.10f, "กระสุน: " + ammo + "/" + maxAmmo, 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.88f, h * 0.03f, w * 0.99f, h * 0.10f, weaponIdx == 0 ? "อาวุธ: ปืนสั้น" : "อาวุธ: ลูกซอง", 0xCC1E293B, Color.WHITE);

        drawPill(c, w * 0.43f, h * 0.12f, w * 0.56f, h * 0.19f, ridingTractor ? "พาหนะ: รถไถ" : "พาหนะ: เดินเท้า", 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.57f, h * 0.12f, w * 0.68f, h * 0.19f, "คอมโบ: " + combo + "x", 0xCC1E293B, Color.WHITE);
        drawPill(c, w * 0.69f, h * 0.12f, w * 0.79f, h * 0.19f, dashCooldown <= 0 ? "พุ่งตัว: พร้อม" : "พุ่งตัว: คูลดาวน์", 0xCC1E293B, Color.WHITE);
        drawPill(c, btnCraft.left, btnCraft.top, btnCraft.right, btnCraft.bottom, "คราฟของ", 0xCCD97706, Color.WHITE);
        drawPill(c, btnSound.left, btnSound.top, btnSound.right, btnSound.bottom, sound.isEnabled() ? "เสียง: เปิด" : "เสียง: ปิด", 0xCC1E293B, Color.WHITE);

        // Radar
        float rcx = radarRect.centerX(), rcy = radarRect.centerY(), rr = radarRect.width() * 0.5f;
        paint.setColor(0x8814532D);
        c.drawCircle(rcx, rcy, rr, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3f);
        paint.setColor(0xAA4ADE80);
        c.drawCircle(rcx, rcy, rr, paint);
        c.drawCircle(rcx, rcy, rr * 0.55f, paint);
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(rcx, rcy, 6f, paint);
        for (float[] g : ghosts) {
            float dx = (g[0] - px) / 38f;
            float dz = (g[1] - pz) / 38f;
            float len = (float) Math.hypot(dx, dz);
            if (len > 0.9f) {
                dx /= len * 1.12f;
                dz /= len * 1.12f;
            }
            paint.setColor(((int) g[4]) == 0 ? 0xFF34D399 : 0xFFFACC15);
            c.drawCircle(rcx + dx * rr, rcy + dz * rr, 6f, paint);
        }

        // Banner
        if (bannerTimer > 0 && bannerText != null) {
            drawPill(c, w * 0.34f, h * 0.25f, w * 0.66f, h * 0.32f, bannerText, 0xCC111827, 0xFFFDE68A);
        }

        // Joystick
        paint.setColor(0x55475569);
        c.drawCircle(joyCx, joyCy, joyR, paint);
        paint.setColor(0xDDF1F5F9);
        c.drawCircle(joyX, joyY, joyR * 0.36f, paint);

        // Action buttons
        drawRingBtn(c, btnFireL, "ยิง L", 0xCCF87171);
        drawRingBtn(c, btnFireR, "ยิง R", 0xCCF87171);
        drawRingBtn(c, btnVehicle, ridingTractor ? "ลงรถ" : "ขึ้นรถ", 0xCC34D399);
        drawRingBtn(c, btnWeapon, "สลับอาวุธ", 0xCC60A5FA);
        drawRingBtn(c, btnDash, "พุ่ง", 0xCC38BDF8);
        drawRingBtn(c, btnLoot, "เก็บของ", 0xCCFBBF24);
        drawRingBtn(c, btnReload, "รีโหลด", 0xCC94A3B8);
    }

    private void drawPill(Canvas c, float l, float t, float r, float b, String text, int bg, int fg) {
        paint.setColor(bg);
        c.drawRoundRect(new RectF(l, t, r, b), 18, 18, paint);
        paint.setColor(fg);
        paint.setTextSize(22f);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(text, (l + r) * 0.5f, (t + b) * 0.5f + 7f, paint);
        paint.setTextAlign(Paint.Align.LEFT);
    }

    private void drawRingBtn(Canvas c, RectF rect, String label, int ringColor) {
        float cx = rect.centerX(), cy = rect.centerY(), rad = Math.min(rect.width(), rect.height()) * 0.5f;
        paint.setColor(0x661E293B);
        c.drawCircle(cx, cy, rad, paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4f);
        paint.setColor(ringColor);
        c.drawCircle(cx, cy, rad, paint);
        paint.setStyle(Paint.Style.FILL);

        paint.setColor(Color.WHITE);
        paint.setTextSize(21f);
        paint.setTextAlign(Paint.Align.CENTER);
        c.drawText(label, cx, cy + 7f, paint);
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
            combo = 0;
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
                fireGun();
                return true;
            }
            if (btnVehicle.contains(x, y)) {
                ridingTractor = !ridingTractor;
                bannerText = ridingTractor ? "ขึ้นขับรถไถเดินตาม" : "ลงจากรถแล้ว";
                bannerTimer = 1.6f;
                return true;
            }
            if (btnWeapon.contains(x, y)) {
                weaponIdx = (weaponIdx + 1) % 2;
                bannerText = weaponIdx == 0 ? "สลับเป็น ปืนสั้น" : "สลับเป็น ลูกซอง";
                bannerTimer = 1.4f;
                return true;
            }
            if (btnDash.contains(x, y)) {
                triggerDash();
                return true;
            }
            if (btnLoot.contains(x, y)) {
                gatherNearby();
                return true;
            }
            if (btnReload.contains(x, y)) {
                startReload();
                return true;
            }
            if (btnCraft.contains(x, y)) {
                if (wood >= 2 && stone >= 1) {
                    wood -= 2;
                    stone -= 1;
                    hp = Math.min(100, hp + 25);
                    builtCount++;
                    sound.playSfx("craft", 0.7f);
                    bannerText = "คราฟยาฟื้นฟู HP +25!";
                } else {
                    bannerText = "วัตถุดิบไม่พอ (ใช้ ไม้ 2, หิน 1)";
                }
                bannerTimer = 2.0f;
                return true;
            }
            if (btnSound.contains(x, y)) {
                sound.toggle();
                return true;
            }
            if (Math.hypot(x - joyCx, y - joyCy) <= joyR * 1.35f && joyPointerId == -1) {
                joyPointerId = pid;
                joyX = x;
                joyY = y;
                return true;
            }
            if (lookPointerId == -1) {
                lookPointerId = pid;
                lastLookX = x;
                return true;
            }
        } else if (action == MotionEvent.ACTION_MOVE) {
            for (int i = 0; i < e.getPointerCount(); i++) {
                int id = e.getPointerId(i);
                float mx = e.getX(i), my = e.getY(i);
                if (id == joyPointerId) {
                    float dx = mx - joyCx, dy = my - joyCy;
                    float dist = (float) Math.hypot(dx, dy);
                    if (dist > joyR) {
                        joyX = joyCx + (dx / dist) * joyR;
                        joyY = joyCy + (dy / dist) * joyR;
                    } else {
                        joyX = mx;
                        joyY = my;
                    }
                } else if (id == lookPointerId) {
                    float deltaX = mx - lastLookX;
                    yaw += deltaX * 0.0085f;
                    lastLookX = mx;
                }
            }
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_POINTER_UP || action == MotionEvent.ACTION_CANCEL) {
            if (pid == joyPointerId) {
                joyPointerId = -1;
                joyX = joyCx;
                joyY = joyCy;
            }
            if (pid == lookPointerId) {
                lookPointerId = -1;
            }
            return true;
        }
        return true;
    }
}
