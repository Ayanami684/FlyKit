package io.github.aiexile.flykit;

import android.os.SystemClock;
import android.view.MotionEvent;
import java.util.ArrayDeque;

/** Local to SystemUI. No IPC, disk writes or logcat reads on the touch path. */
final class GestureTrace {
    // Leave ample headroom in a Binder reply, even when encoded as UTF-16.
    private static final int LIMIT = 96 * 1024;
    private static final ArrayDeque<String> lines = new ArrayDeque<>();
    private record ShellEvent(long uptime, String line) {}
    private static final ArrayDeque<ShellEvent> pending = new ArrayDeque<>();
    private static long until;
    private static int chars, dropped;
    static volatile int recentsHooks;
    final long down;

    GestureTrace(long down) {
        this.down = down;
        synchronized (GestureTrace.class) {
            until = down + 2500;
            for (ShellEvent event : pending) if (event.uptime() >= down-100) add(event.line());
            pending.clear();
        }
    }

    static synchronized void recents(String event) {
        // Shell can start before DOWN reaches us. Never attribute it to the
        // preceding gesture. The exporter only includes nearby transitions.
        String line = System.currentTimeMillis() + " shell recents " + event;
        long now = SystemClock.uptimeMillis();
        if (now <= until) add(line);
        else {
            if (pending.size() >= 8) pending.removeFirst();
            pending.addLast(new ShellEvent(now,line));
        }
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
        String[] copy;
        int discarded;
        synchronized (GestureTrace.class) {
            copy = lines.toArray(new String[0]);
            discarded = dropped;
        }
        return "recentsHooks=" + recentsHooks + " droppedLines=" + discarded + "\n"
                + String.join("\n", copy);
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
