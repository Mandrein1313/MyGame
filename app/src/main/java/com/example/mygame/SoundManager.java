package com.example.mygame;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Thread-safe SoundManager (SoundPool + MediaPlayer)
 */
public class SoundManager {
    private final Context context;
    private final SoundPool soundPool;
    private final Map<String, Integer> sfxIds = new HashMap<>();
    private final Object voiceLock = new Object();
    private MediaPlayer activeVoicePlayer;
    private volatile boolean enabled = true;
    private volatile boolean released = false;
    private int krasueToggle = 0;

    public SoundManager(Context context) {
        this.context = context.getApplicationContext();
        AudioAttributes attrs = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build();
        soundPool = new SoundPool.Builder()
                .setMaxStreams(8)
                .setAudioAttributes(attrs)
                .build();
        preload("gun1", "sfx/gun1.mp3");
        preload("gun2", "sfx/gun2.mp3");
        preload("hit", "sfx/hit.mp3");
        preload("craft", "sfx/craft.mp3");
        preload("gather", "sfx/gather.mp3");
        preload("wave", "sfx/wave.mp3");
    }

    private void preload(String key, String assetPath) {
        try (AssetFileDescriptor afd = context.getAssets().openFd(assetPath)) {
            sfxIds.put(key, soundPool.load(afd, 1));
        } catch (IOException ignored) {
        }
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
        if (!enabled) stopVoice();
    }

    public void toggle() {
        setEnabled(!enabled);
    }

    public void playSfx(String key, float volume) {
        if (!enabled || released) return;
        Integer id = sfxIds.get(key);
        if (id != null) {
            try {
                soundPool.play(id, volume, volume, 1, 0, 1.0f);
            } catch (Exception ignored) {
            }
        }
    }

    public void playKrasueFemale() {
        if (!enabled || released) return;
        krasueToggle = (krasueToggle + 1) % 2;
        String file = krasueToggle == 0 ? "sfx/krasue_female_1.wav" : "sfx/krasue_female_2.wav";
        if (!playAssetVoice(file, 0.85f)) {
            playAssetVoice("sfx/krasue.mp3", 0.85f);
        }
    }

    public void playKrahang() {
        if (!enabled || released) return;
        playAssetVoice("sfx/krahang.mp3", 0.8f);
    }

    public void playBoss() {
        if (!enabled || released) return;
        playAssetVoice("sfx/boss.mp3", 0.9f);
    }

    private boolean playAssetVoice(String assetPath, float volume) {
        synchronized (voiceLock) {
            if (!enabled || released) return false;
            stopVoiceLocked();
            MediaPlayer mp = null;
            try (AssetFileDescriptor afd = context.getAssets().openFd(assetPath)) {
                mp = new MediaPlayer();
                mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                mp.setVolume(volume, volume);
                mp.setOnCompletionListener(m -> {
                    synchronized (voiceLock) {
                        if (activeVoicePlayer == m) {
                            activeVoicePlayer = null;
                        }
                        safeRelease(m);
                    }
                });
                mp.setOnErrorListener((m, what, extra) -> {
                    synchronized (voiceLock) {
                        if (activeVoicePlayer == m) {
                            activeVoicePlayer = null;
                        }
                        safeRelease(m);
                    }
                    return true;
                });
                mp.prepare();
                mp.start();
                activeVoicePlayer = mp;
                return true;
            } catch (Exception e) {
                safeRelease(mp);
                return false;
            }
        }
    }

    public void stopVoice() {
        synchronized (voiceLock) {
            stopVoiceLocked();
        }
    }

    private void stopVoiceLocked() {
        if (activeVoicePlayer != null) {
            MediaPlayer old = activeVoicePlayer;
            activeVoicePlayer = null;
            safeRelease(old);
        }
    }

    private void safeRelease(MediaPlayer mp) {
        if (mp == null) return;
        try {
            if (mp.isPlaying()) mp.stop();
        } catch (Exception ignored) {
        }
        try {
            mp.reset();
        } catch (Exception ignored) {
        }
        try {
            mp.release();
        } catch (Exception ignored) {
        }
    }

    public void dispose() {
        released = true;
        stopVoice();
        try {
            soundPool.release();
        } catch (Exception ignored) {
        }
    }
}
