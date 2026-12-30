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
    private record Calls(Method uid, Method player, Method proxy, Method volume) {}
    private final Calls calls;

    private static Calls bind() throws NoSuchMethodException {
        Class<?> config = AudioPlaybackConfiguration.class;
        Method proxy = RomAccess.method(config, Object.class, "getPlayerProxy");
        return new Calls(RomAccess.method(config, int.class, "getClientUid"),
                RomAccess.method(config, int.class, "getPlayerInterfaceId"), proxy,
                RomAccess.method(proxy.getReturnType(), void.class, "setVolume", float.class));
    }

    static boolean supported() {
        try { bind(); return true; }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Log.w(Zoom.TAG, "Mini audio unavailable", e);
            return false;
        }
    }
    private final Map<Integer, Object> silenced = new HashMap<>();
    private int target = -1;

    MiniAudio(Context context) throws ReflectiveOperationException {
        audio = context.getSystemService(AudioManager.class);
        calls = bind();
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
                if (!eligible((int) calls.uid.invoke(config), target, config.getAudioAttributes().getUsage())) continue;
                int id = (int) calls.player.invoke(config);
                if (silenced.containsKey(id)) continue;
                Object handle = calls.proxy.invoke(config);
                if (handle == null) continue;
                calls.volume.invoke(handle, 0f);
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
            try { calls.volume.invoke(handle, 1f); }
            catch (ReflectiveOperationException | RuntimeException ignored) { /* Released player. */ }
        }
        Log.d(Zoom.TAG, "Mini sound restored, players=" + silenced.size());
        silenced.clear();
    }
}
