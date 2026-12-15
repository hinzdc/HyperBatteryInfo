package com.sargaverse.hyperbatteryinfo.monitor;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Static BroadcastReceiver to capture boot and power connection events,
 * ensuring continuous telemetry and charging session tracking even when UI is closed.
 * Uses goAsync() with bounded async execution and exact-once PendingResult completion.
 */
public class BatteryEventReceiver extends BroadcastReceiver {

    private static final long ASYNC_WATCHDOG_TIMEOUT_MS = 8500L;

    private static final ExecutorService sReceiverExecutor = new ThreadPoolExecutor(
            1, 2, 15L, TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(16),
            new ThreadFactory() {
                private final AtomicInteger idx = new AtomicInteger(1);
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "HBI-EventReceiver-" + idx.getAndIncrement());
                    t.setDaemon(true);
                    return t;
                }
            },
            new ThreadPoolExecutor.AbortPolicy()
    );

    private static final ScheduledExecutorService sWatchdogScheduler =
            Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "HBI-ReceiverWatchdog");
                t.setDaemon(true);
                return t;
            });

    private static void finishPendingOnce(PendingResult pendingResult, AtomicBoolean finished) {
        if (pendingResult != null && finished.compareAndSet(false, true)) {
            try {
                pendingResult.finish();
            } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) return;
        final Context appCtx = context.getApplicationContext();
        final Intent intentCopy = new Intent(intent);
        final PendingResult pendingResult = goAsync();
        final AtomicBoolean finished = new AtomicBoolean(false);

        ScheduledFuture<?> watchdog = null;
        try {
            if (pendingResult != null) {
                watchdog = sWatchdogScheduler.schedule(
                        () -> finishPendingOnce(pendingResult, finished),
                        ASYNC_WATCHDOG_TIMEOUT_MS,
                        TimeUnit.MILLISECONDS
                );
            }
            final ScheduledFuture<?> scheduledWatchdog = watchdog;
            sReceiverExecutor.execute(() -> {
                try {
                    BatteryTelemetryService.startServiceSafely(appCtx);
                    BatteryMonitorEngine.getInstance(appCtx).handleExternalEvent(intentCopy);
                } catch (Throwable ignored) {
                } finally {
                    if (scheduledWatchdog != null) {
                        scheduledWatchdog.cancel(false);
                    }
                    finishPendingOnce(pendingResult, finished);
                }
            });
        } catch (Throwable rejectedOrError) {
            if (watchdog != null) {
                watchdog.cancel(false);
            }
            finishPendingOnce(pendingResult, finished);
        }
    }
}
