package org.helioviewer.jhv.thread;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

public final class UiTimerTest {

    private static final LinkedBlockingQueue<Runnable> queue = new LinkedBlockingQueue<>();

    public static void main(String[] args) throws Exception {
        Thread owner = Thread.currentThread();
        UiThread.install(new UiThread.Impl() {
            @Override
            public void post(Runnable task) {
                queue.add(task);
            }

            @Override
            public boolean isUiThread() {
                return Thread.currentThread() == owner;
            }
        });
        int[] calls = {0};
        UiTimer timer = new UiTimer(30, () -> {
            check(Thread.currentThread() == owner, "Callback left the UI owner");
            calls[0]++;
        });
        timer.setRepeats(false);
        long startedAt = System.nanoTime();
        timer.start();
        Runnable queued = await();
        check(System.nanoTime() - startedAt >= TimeUnit.MILLISECONDS.toNanos(30), "Timer fired before its delay");
        timer.restart();
        queued.run();
        check(calls[0] == 0 && timer.isRunning(), "Queued callback crossed restart");
        await().run();
        check(calls[0] == 1 && !timer.isRunning(), "Restarted one-shot did not fire exactly once");

        timer.setRepeats(true);
        timer.start();
        queued = await();
        check(queue.poll(150, TimeUnit.MILLISECONDS) == null, "Ticks were not coalesced");
        queued.run();
        check(calls[0] == 2 && timer.isRunning(), "Repeating timer stopped after firing");
        queued = await();
        timer.stop();
        queued.run();
        check(calls[0] == 2 && !timer.isRunning(), "Stopped timer delivered a queued callback");

        // The scheduler may run a tick just after its timer has been restarted.
        timer.setDelay(60_000);
        timer.start();
        Field generation = UiTimer.class.getDeclaredField("generation");
        generation.setAccessible(true);
        int old = generation.getInt(timer);
        timer.restart();
        Method tick = UiTimer.class.getDeclaredMethod("tick", int.class);
        tick.setAccessible(true);
        tick.invoke(timer, old);
        await().run();
        check(calls[0] == 2 && timer.isRunning(), "Late tick fired the restarted timer");
        timer.stop();
        System.out.println("PASS: late tick, queued restart, one-shot delay, repeating coalescing and stop");
    }

    private static Runnable await() throws InterruptedException {
        Runnable callback = queue.poll(5, TimeUnit.SECONDS);
        check(callback != null, "No queued timer callback");
        return callback;
    }

    private static void check(boolean condition, String message) {
        if (!condition)
            throw new AssertionError(message);
    }
}
