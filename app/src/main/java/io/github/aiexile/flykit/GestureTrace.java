package io.github.aiexile.flykit;

import android.os.SystemClock;
import android.view.MotionEvent;
import java.util.ArrayDeque;

/** Local to SystemUI. No IPC, disk writes or logcat reads on the touch path. */
final class GestureTrace {
    // Leave ample headroom in a Binder reply, even when encoded as UTF-16.
    private static final int LIMIT = 96 * 1024;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    // Ordinary Home swipes need a history even when there is no corner DOWN.
    // Keep these fixed-label events from evicting detailed corner samples.
    private static final ArrayDeque<String> navigation = new ArrayDeque<>();
    private static int chars, dropped, navigationDropped;
    static volatile int recentsHooks;
    final long down;

    GestureTrace(long down) {
        this.down = down;
    }

    static void recents(String event) {
        navigation("shell recents " + event);
    }

    static synchronized void navigation(String event) {
        if (navigation.size() >= 512) {
            navigation.removeFirst();
            navigationDropped++;
        }
        navigation.addLast(System.currentTimeMillis() + " " + event);
    }

    void mark(String message) {
        long delta = SystemClock.uptimeMillis() - down;
        add(System.currentTimeMillis() + " #" + down + " +" + delta + " " + message);
    }

    private static synchronized void add(String line) {
        lines.addLast(line);
        chars += line.length() + 1;
        while (chars > LIMIT) {
            chars -= lines.removeFirst().length() + 1;
            dropped++;
        }
    }

    static String snapshot() {
        String[] copy, markers;
        int discarded, discardedMarkers;
        synchronized (GestureTrace.class) {
            copy = lines.toArray(new String[0]);
            markers = navigation.toArray(new String[0]);
            discarded = dropped;
            discardedMarkers = navigationDropped;
        }
        return "recentsHooks=" + recentsHooks + " droppedLines=" + discarded
                + " navigationDropped=" + discardedMarkers + "\n"
                + String.join("\n", copy) + "\n" + String.join("\n", markers);
    }

    void motion(MotionEvent e) {
        // Keep batched samples distinct from the time the receiver processed them.
        StringBuilder row = new StringBuilder(96).append(MotionEvent.actionToString(e.getActionMasked()));
        if (e.getFlags()!=0) row.append(" flags=").append(Integer.toHexString(e.getFlags()));
        if (e.getPointerCount()!=1) row.append(" pointers=").append(e.getPointerCount());
        for (int h=0; h<e.getHistorySize(); h++) {
            sample(row, e.getHistoricalEventTime(h), e.getHistoricalX(h), e.getHistoricalY(h));
        }
        sample(row, e.getEventTime(), e.getX(), e.getY());
        mark(row.toString());
    }

    private void sample(StringBuilder row, long time, float x, float y) {
        row.append(' ').append(time-down).append('@').append(Math.round(x)).append(',').append(Math.round(y));
    }
}
