package com.leatherclient.mod.util;

import java.util.Map;

// Diagnostic: if the client tick loop stops for 15 seconds (a deadlock, an infinite loop on the
// render thread, or a GPU stall) a daemon thread dumps every thread's stack into the log.
// Purely observational - it never touches game state, and it only dumps once per stall.
public final class FreezeWatchdog {
    private static final long STALL_MS = 15_000;
    private static volatile long lastBeat = System.currentTimeMillis();
    private static volatile boolean started;
    private static volatile boolean dumped;

    private FreezeWatchdog() {}

    // Called every client tick.
    public static void beat() {
        lastBeat = System.currentTimeMillis();
        dumped = false;
    }

    public static synchronized void start() {
        if (started) return;
        started = true;
        Thread thread = new Thread(() -> {
            while (true) {
                try {
                    Thread.sleep(5000);
                } catch (InterruptedException e) {
                    return;
                }
                long stalledFor = System.currentTimeMillis() - lastBeat;
                if (stalledFor > STALL_MS && !dumped) {
                    dumped = true;
                    dump(stalledFor);
                }
            }
        }, "Leather-FreezeWatchdog");
        thread.setDaemon(true);
        thread.start();
    }

    private static void dump(long stalledFor) {
        System.out.println("[LeatherCompanion] FREEZE WATCHDOG: no client tick for " + stalledFor + " ms - dumping thread stacks");
        for (Map.Entry<Thread, StackTraceElement[]> entry : Thread.getAllStackTraces().entrySet()) {
            Thread thread = entry.getKey();
            System.out.println("[LeatherCompanion] \"" + thread.getName() + "\" " + thread.getState());
            for (StackTraceElement element : entry.getValue()) {
                System.out.println("[LeatherCompanion]     at " + element);
            }
        }
        System.out.println("[LeatherCompanion] FREEZE WATCHDOG: dump complete");
    }
}
