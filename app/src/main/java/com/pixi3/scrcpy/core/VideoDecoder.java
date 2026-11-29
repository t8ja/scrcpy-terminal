package com.pixi3.scrcpy.core;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Process;
import android.view.Surface;

import com.pixi3.scrcpy.adb.AdbProtocol;
import com.pixi3.scrcpy.adb.AdbStream;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Dual-thread asynchronous low-latency H.264 MediaCodec decoder tuned for MediaTek MT8127 (API 21).
 */
public final class VideoDecoder {

    public interface Listener {
        void onVideoSizeChanged(int width, int height);
        void onStatsUpdated(int fps, int droppedFps, int kbps, int adbQueueDepth);
        void onLog(String message);
        void onDecoderError(Exception e);
    }

    private static final int MAX_PACKET_SIZE = 8 * 1024 * 1024;

    private final AdbStream videoStream;
    private final InputStream videoIn;
    private final Surface surface;
    private final Listener listener;
    private final AtomicBoolean running = new AtomicBoolean(true);

    private volatile MediaCodec codec;
    private volatile boolean outputLoopActive = false;
    private Thread outputThread;
    private byte[] readBuffer = new byte[256 * 1024];

    private final AtomicInteger framesRendered = new AtomicInteger();
    private final AtomicInteger framesDropped = new AtomicInteger();
    private final AtomicLong bytesReceived = new AtomicLong();

    public VideoDecoder(AdbStream videoStream, Surface surface, Listener listener) {
        this.videoStream = videoStream;
        this.videoIn = videoStream.getInputStream();
        this.surface = surface;
        this.listener = listener;
    }

    public void stop() {
        running.set(false);
        stopOutputThread();
    }

    public void runLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        byte[] headerScratch = new byte[12];
        ScrcpyProtocol.PacketHeader header = new ScrcpyProtocol.PacketHeader();

        try {
            int codecId = ScrcpyProtocol.readVideoCodecId(videoIn);
            if (codecId == 0) {
                throw new IOException("Host disabled video stream");
            } else if (codecId == 1) {
                throw new IOException("Host video encoder configuration error");
            } else if (codecId != ScrcpyProtocol.CODEC_ID_H264) {
                throw new IOException(String.format("Unexpected video codec ID: 0x%08x (expected H.264)", codecId));
            }
            if (listener != null) {
                listener.onLog("Video stream opened (H.264)");
            }

            while (running.get()) {
                ScrcpyProtocol.readPacketHeader(videoIn, headerScratch, header);

                if (header.isSessionMeta) {
                    if (header.width <= 0 || header.height <= 0) {
                        throw new IOException("Invalid session dimensions: " + header.width + "x" + header.height);
                    }
                    reconfigureCodec(header.width, header.height);
                    continue;
                }

                int size = header.packetSize;
                if (size < 0 || size > MAX_PACKET_SIZE) {
                    throw new IOException("Invalid video packet size: " + size);
                }
                if (size == 0) {
                    continue;
                }

                ensureReadBuffer(size);
                AdbProtocol.readFully(videoIn, readBuffer, 0, size);
                bytesReceived.addAndGet(size + 12L);

                MediaCodec activeCodec = codec;
                if (activeCodec == null) {
                    continue;
                }

                queuePacketToCodec(activeCodec, readBuffer, size, header.ptsUs, header.isConfig, header.isKeyFrame);
            }
        } catch (Exception e) {
            if (running.get() && listener != null) {
                listener.onDecoderError(e);
            }
        } finally {
            stopOutputThread();
            releaseCodec();
        }
    }

    private void reconfigureCodec(int width, int height) throws IOException {
        if (listener != null) {
            listener.onLog("Session geometry: " + width + "x" + height);
            listener.onVideoSizeChanged(width, height);
        }

        stopOutputThread();
        releaseCodec();

        MediaFormat format = MediaFormat.createVideoFormat("video/avc", width, height);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(256 * 1024, width * height));

        MediaCodec newCodec = MediaCodec.createDecoderByType("video/avc");
        newCodec.configure(format, surface, null, 0);
        newCodec.start();
        codec = newCodec;

        startOutputThread(newCodec);
    }

    private void startOutputThread(MediaCodec activeCodec) {
        outputLoopActive = true;
        outputThread = new Thread(() -> outputLoop(activeCodec), "scrcpy-dec-out");
        outputThread.setPriority(Thread.MAX_PRIORITY);
        outputThread.start();
    }

    private void stopOutputThread() {
        outputLoopActive = false;
        Thread t = outputThread;
        outputThread = null;
        if (t != null && t != Thread.currentThread()) {
            t.interrupt();
            try {
                t.join(500);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private void outputLoop(MediaCodec activeCodec) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
        long lastStatsTimeMs = System.currentTimeMillis();

        try {
            while (running.get() && outputLoopActive) {
                int firstIdx = activeCodec.dequeueOutputBuffer(bufferInfo, 10_000);
                if (firstIdx >= 0) {
                    int latestIdx = firstIdx;
                    while (running.get() && outputLoopActive) {
                        int nextIdx = activeCodec.dequeueOutputBuffer(bufferInfo, 0);
                        if (nextIdx >= 0) {
                            activeCodec.releaseOutputBuffer(latestIdx, false);
                            framesDropped.incrementAndGet();
                            latestIdx = nextIdx;
                        } else if (nextIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            // continue
                        } else {
                            break;
                        }
                    }
                    activeCodec.releaseOutputBuffer(latestIdx, true);
                    framesRendered.incrementAndGet();
                }

                long now = System.currentTimeMillis();
                long elapsed = now - lastStatsTimeMs;
                if (elapsed >= 1000L) {
                    int fps = (int) Math.round((framesRendered.getAndSet(0) * 1000.0) / elapsed);
                    int dropped = (int) Math.round((framesDropped.getAndSet(0) * 1000.0) / elapsed);
                    long bytes = bytesReceived.getAndSet(0);
                    int kbps = (int) Math.round((bytes * 8.0) / elapsed);
                    int qDepth = videoStream != null ? videoStream.getQueuedChunkCount() : 0;
                    lastStatsTimeMs = now;
                    if (listener != null) {
                        listener.onStatsUpdated(fps, dropped, kbps, qDepth);
                    }
                }
            }
        } catch (IllegalStateException ignored) {
        }
    }

    private void queuePacketToCodec(
            MediaCodec activeCodec,
            byte[] data,
            int size,
            long ptsUs,
            boolean isConfig,
            boolean isKeyFrame
    ) {
        int flags = 0;
        if (isConfig) {
            flags |= MediaCodec.BUFFER_FLAG_CODEC_CONFIG;
        } else if (isKeyFrame) {
            flags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
        }

        while (running.get()) {
            int inIndex = activeCodec.dequeueInputBuffer(10_000);
            if (inIndex >= 0) {
                ByteBuffer inputBuffer = activeCodec.getInputBuffer(inIndex);
                if (inputBuffer != null) {
                    inputBuffer.clear();
                    if (inputBuffer.capacity() < size) {
                        activeCodec.queueInputBuffer(inIndex, 0, 0, ptsUs, 0);
                        return;
                    }
                    inputBuffer.put(data, 0, size);
                    activeCodec.queueInputBuffer(inIndex, 0, size, ptsUs, flags);
                }
                return;
            }
        }
    }

    private void ensureReadBuffer(int size) {
        if (readBuffer.length < size) {
            readBuffer = new byte[Math.max(size, readBuffer.length * 2)];
        }
    }

    private void releaseCodec() {
        MediaCodec c = codec;
        codec = null;
        if (c != null) {
            try {
                c.stop();
            } catch (Exception ignored) {
            }
            try {
                c.release();
            } catch (Exception ignored) {
            }
        }
    }
}
