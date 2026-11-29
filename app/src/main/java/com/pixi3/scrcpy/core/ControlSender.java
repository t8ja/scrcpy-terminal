package com.pixi3.scrcpy.core;

import android.os.Process;
import android.view.KeyEvent;
import android.view.MotionEvent;

import com.pixi3.scrcpy.adb.AdbStream;

import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Low-latency scrcpy v5.0.1 control message sender with move-event coalescing
 * and background device-message draining.
 */
public final class ControlSender {

    private static final int MAX_QUEUE_SIZE = 64;

    private final AdbStream controlStream;
    private final LinkedBlockingQueue<byte[]> sendQueue = new LinkedBlockingQueue<>(MAX_QUEUE_SIZE);
    private final AtomicBoolean running = new AtomicBoolean(true);

    private Thread writerThread;
    private Thread drainThread;

    public ControlSender(AdbStream controlStream) {
        this.controlStream = controlStream;
    }

    public void start() {
        writerThread = new Thread(this::writerLoop, "scrcpy-ctrl-tx");
        writerThread.setPriority(Thread.MAX_PRIORITY);
        writerThread.start();

        // Drain any server->client control messages (e.g., clipboard ack) so TCP window never stalls
        drainThread = new Thread(this::drainLoop, "scrcpy-ctrl-rx");
        drainThread.start();
    }

    public void stop() {
        running.set(false);
        if (writerThread != null) {
            writerThread.interrupt();
        }
        if (drainThread != null) {
            drainThread.interrupt();
        }
        sendQueue.clear();
    }

    private void writerLoop() {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        } catch (Throwable ignored) {
        }
        try {
            while (running.get() && !controlStream.isClosed()) {
                byte[] pkt = sendQueue.take();
                controlStream.write(pkt);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException ignored) {
        }
    }

    private void drainLoop() {
        byte[] discard = new byte[1024];
        try (InputStream in = controlStream.getInputStream()) {
            while (running.get() && in.read(discard) >= 0) {
                // Intentionally discarded
            }
        } catch (IOException ignored) {
        }
    }

    public void enqueue(byte[] packet, boolean droppable) {
        if (!running.get()) return;
        if (droppable && sendQueue.size() > 8) {
            // Drop stale intermediate MOVE updates on 2.4 GHz RF hiccups so touch never lags
            return;
        }
        if (!sendQueue.offer(packet)) {
            if (droppable) return;
            sendQueue.poll();
            sendQueue.offer(packet);
        }
    }

    public void sendTouch(
            int action,
            long pointerId,
            int x,
            int y,
            int videoWidth,
            int videoHeight,
            float pressure
    ) {
        if (videoWidth <= 0 || videoHeight <= 0) return;
        int clampedX = Math.max(0, Math.min(videoWidth - 1, x));
        int clampedY = Math.max(0, Math.min(videoHeight - 1, y));
        byte[] pkt = ScrcpyProtocol.buildInjectTouchEvent(
                action,
                pointerId,
                clampedX,
                clampedY,
                videoWidth,
                videoHeight,
                pressure,
                0,
                0
        );
        enqueue(pkt, action == MotionEvent.ACTION_MOVE);
    }

    public void sendKeyTap(int keycode) {
        enqueue(ScrcpyProtocol.buildInjectKeycode(KeyEvent.ACTION_DOWN, keycode, 0, 0), false);
        enqueue(ScrcpyProtocol.buildInjectKeycode(KeyEvent.ACTION_UP, keycode, 0, 0), false);
    }

    public void sendDisplayPower(boolean on) {
        enqueue(ScrcpyProtocol.buildSetDisplayPower(on), false);
    }

    public void sendRotateDevice() {
        enqueue(ScrcpyProtocol.buildSimpleCommand(ScrcpyProtocol.TYPE_ROTATE_DEVICE), false);
    }

    public void sendExpandNotifications() {
        enqueue(ScrcpyProtocol.buildSimpleCommand(ScrcpyProtocol.TYPE_EXPAND_NOTIFICATION_PANEL), false);
    }

    public void sendStartApp(String packageOrName) {
        if (packageOrName == null || packageOrName.trim().isEmpty()) return;
        enqueue(ScrcpyProtocol.buildStartApp(packageOrName.trim()), false);
    }
}
