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
 * ตัวจัดการเสียงฝั่ง Android Native (SoundPool + MediaPlayer)
 * รองรับไฟล์ใน assets/sfx/ รวมเสียงกระสือผู้หญิง 2 แบบ
 */
public class SoundManager {
    private final Context context;
    private final SoundPool soundPool;
    private final Map<String, Integer> sfxIds = new HashMap<>();
    private MediaPlayer activeVoicePlayer;
    private boolean enabled = true;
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
        if (!enabled) return;
        Integer id = sfxIds.get(key);
        if (id != null) {
            soundPool.play(id, volume, volume, 1, 0, 1.0f);
        }
    }

    public void playKrasueFemale() {
        if (!enabled) return;
        krasueToggle = (krasueToggle + 1) % 2;
        String file = krasueToggle == 0 ? "sfx/krasue_female_1.wav" : "sfx/krasue_female_2.wav";
        if (!playAssetVoice(file, 0.85f)) {
            playAssetVoice("sfx/krasue.mp3", 0.85f);
        }
    }

    public void playKrahang() {
        if (!enabled) return;
        playAssetVoice("sfx/krahang.mp3", 0.8f);
    }

    public void playBoss() {
        if (!enabled) return;
        playAssetVoice("sfx/boss.mp3", 0.9f);
    }

    private boolean playAssetVoice(String assetPath, float volume) {
        stopVoice();
        try (AssetFileDescriptor afd = context.getAssets().openFd(assetPath)) {
            MediaPlayer mp = new MediaPlayer();
            mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
            mp.setVolume(volume, volume);
            mp.setOnCompletionListener(m -> {
                m.release();
                if (activeVoicePlayer == m) activeVoicePlayer = null;
            });
            mp.prepare();
            mp.start();
            activeVoicePlayer = mp;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public void stopVoice() {
        if (activeVoicePlayer != null) {
            try {
                if (activeVoicePlayer.isPlaying()) activeVoicePlayer.stop();
            } catch (Exception ignored) {
            }
            activeVoicePlayer.release();
            activeVoicePlayer = null;
        }
    }

    public void dispose() {
        stopVoice();
        soundPool.release();
    }
}
