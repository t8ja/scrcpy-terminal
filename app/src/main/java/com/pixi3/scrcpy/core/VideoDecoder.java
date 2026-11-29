package com.pixi3.scrcpy.core;

import android.media.MediaCodec;
import android.media.MediaFormat;
import android.os.Process;
import android.view.Surface;

import com.pixi3.scrcpy.adb.AdbProtocol;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Low-latency H.264 MediaCodec decoder tuned for MediaTek MT8127 on Android 5.0 (API 21).
 */
public final class VideoDecoder {

    public interface Listener {
        void onVideoSizeChanged(int width, int height);
        void onStatsUpdated(int fps, int droppedFps);
        void onLog(String message);
        void onDecoderError(Exception e);
    }

    private static final int MAX_PACKET_SIZE = 8 * 1024 * 1024;

    private final InputStream videoIn;
    private final Surface surface;
    private final Listener listener;
    private final AtomicBoolean running = new AtomicBoolean(true);

    private MediaCodec codec;
    private int currentWidth;
    private int currentHeight;
    private byte[] readBuffer = new byte[256 * 1024];

    private int framesRenderedInWindow;
    private int framesDroppedInWindow;
    private long lastStatsTimeMs;

    public VideoDecoder(InputStream videoIn, Surface surface, Listener listener) {
        this.videoIn = videoIn;
        this.surface = surface;
        this.listener = listener;
    }

    public void stop() {
        running.set(false);
    }

    public void runLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_DISPLAY);
        MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();
        byte[] headerScratch = new byte[12];
        ScrcpyProtocol.PacketHeader header = new ScrcpyProtocol.PacketHeader();
        lastStatsTimeMs = System.currentTimeMillis();

        try {
            int codecId = ScrcpyProtocol.readVideoCodecId(videoIn);
            if (codecId == 0) {
                throw new IOException("Host disabled video stream");
            } else if (codecId == 1) {
                throw new IOException("Host video encoder configuration error (check video_codec_options / video_encoder)");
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

                if (codec == null) {
                    continue;
                }

                queuePacketToCodec(readBuffer, size, header.ptsUs, header.isConfig, header.isKeyFrame, bufferInfo);
                drainOutputLowLatency(bufferInfo);
                maybeReportStats();
            }
        } catch (Exception e) {
            if (running.get() && listener != null) {
                listener.onDecoderError(e);
            }
        } finally {
            releaseCodec();
        }
    }

    private void reconfigureCodec(int width, int height) throws IOException {
        if (listener != null) {
            listener.onLog("Session geometry: " + width + "x" + height);
            listener.onVideoSizeChanged(width, height);
        }

        if (codec != null && width == currentWidth && height == currentHeight) {
            try {
                codec.flush();
                return;
            } catch (Exception ignored) {
                releaseCodec();
            }
        } else {
            releaseCodec();
        }

        currentWidth = width;
        currentHeight = height;

        MediaFormat format = MediaFormat.createVideoFormat("video/avc", width, height);
        format.setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, Math.max(256 * 1024, width * height));

        MediaCodec newCodec = MediaCodec.createDecoderByType("video/avc");
        newCodec.configure(format, surface, null, 0);
        newCodec.start();
        codec = newCodec;
    }

    private void queuePacketToCodec(
            byte[] data,
            int size,
            long ptsUs,
            boolean isConfig,
            boolean isKeyFrame,
            MediaCodec.BufferInfo bufferInfo
    ) {
        int flags = 0;
        if (isConfig) {
            flags |= MediaCodec.BUFFER_FLAG_CODEC_CONFIG;
        } else if (isKeyFrame) {
            flags |= MediaCodec.BUFFER_FLAG_KEY_FRAME;
        }

        while (running.get()) {
            int inIndex = codec.dequeueInputBuffer(10_000);
            if (inIndex >= 0) {
                ByteBuffer inputBuffer = codec.getInputBuffer(inIndex);
                if (inputBuffer != null) {
                    inputBuffer.clear();
                    if (inputBuffer.capacity() < size) {
                        codec.queueInputBuffer(inIndex, 0, 0, ptsUs, 0);
                        return;
                    }
                    inputBuffer.put(data, 0, size);
                    codec.queueInputBuffer(inIndex, 0, size, ptsUs, flags);
                }
                return;
            }
            drainOutputLowLatency(bufferInfo);
        }
    }

    private void drainOutputLowLatency(MediaCodec.BufferInfo bufferInfo) {
        int lastIndex = -1;
        while (true) {
            int outIndex = codec.dequeueOutputBuffer(bufferInfo, 0);
            if (outIndex >= 0) {
                if (lastIndex >= 0) {
                    codec.releaseOutputBuffer(lastIndex, false);
                    framesDroppedInWindow++;
                }
                lastIndex = outIndex;
            } else if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                // continue
            } else {
                break;
            }
        }
        if (lastIndex >= 0) {
            codec.releaseOutputBuffer(lastIndex, true);
            framesRenderedInWindow++;
        }
    }

    private void maybeReportStats() {
        long now = System.currentTimeMillis();
        long elapsed = now - lastStatsTimeMs;
        if (elapsed >= 1000L) {
            int fps = (int) Math.round((framesRenderedInWindow * 1000.0) / elapsed);
            int dropped = (int) Math.round((framesDroppedInWindow * 1000.0) / elapsed);
            framesRenderedInWindow = 0;
            framesDroppedInWindow = 0;
            lastStatsTimeMs = now;
            if (listener != null) {
                listener.onStatsUpdated(fps, dropped);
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
