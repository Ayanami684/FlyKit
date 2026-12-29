package io.github.aiexile.flykit;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.util.Log;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** A temporary player multiplier. Never change the system media volume or another UID. */
final class MiniAudio extends AudioManager.AudioPlaybackCallback {
    private final AudioManager audio;
    private final Method uid, player, proxy, volume;
    private final Map<Integer, Object> silenced = new HashMap<>();
    private int target = -1;

    MiniAudio(Context context) throws ReflectiveOperationException {
        audio = context.getSystemService(AudioManager.class);
        Class<?> config = AudioPlaybackConfiguration.class;
        uid = config.getMethod("getClientUid");
        player = config.getMethod("getPlayerInterfaceId");
        proxy = config.getMethod("getPlayerProxy");
        volume = proxy.getReturnType().getMethod("setVolume", float.class);
    }

    static boolean eligible(int client, int target, int usage) {
        return target >= android.os.Process.FIRST_APPLICATION_UID && target == client
                && (usage == AudioAttributes.USAGE_MEDIA || usage == AudioAttributes.USAGE_GAME
                || usage == AudioAttributes.USAGE_UNKNOWN);
    }

    void mute(int appUid, Handler handler) {
        if (appUid < android.os.Process.FIRST_APPLICATION_UID) throw new IllegalArgumentException("UID");
        target = appUid;
        audio.registerAudioPlaybackCallback(this, handler);
        onPlaybackConfigChanged(audio.getActivePlaybackConfigurations());
        Log.d(Zoom.TAG, "Mini muted, players=" + silenced.size());
    }

    @Override public void onPlaybackConfigChanged(List<AudioPlaybackConfiguration> configs) {
        if (target == -1) return;
        for (AudioPlaybackConfiguration config : configs) {
            try {
                if (!eligible((int) uid.invoke(config), target, config.getAudioAttributes().getUsage())) continue;
                int id = (int) player.invoke(config);
                if (silenced.containsKey(id)) continue;
                Object handle = proxy.invoke(config);
                if (handle == null) continue;
                volume.invoke(handle, 0f);
                silenced.put(id, handle);
                Log.d(Zoom.TAG, "Mini media player muted");
            } catch (ReflectiveOperationException | RuntimeException error) {
                Log.w(Zoom.TAG, "Mini player unavailable", error);
            }
        }
    }

    void close() {
        target = -1;
        try { audio.unregisterAudioPlaybackCallback(this); }
        catch (RuntimeException error) { Log.w(Zoom.TAG, "Mini audio cleanup", error); }
        for (Object handle : silenced.values()) {
            try { volume.invoke(handle, 1f); }
            catch (ReflectiveOperationException | RuntimeException ignored) { /* Released player. */ }
        }
        Log.d(Zoom.TAG, "Mini sound restored, players=" + silenced.size());
        silenced.clear();
    }
}
