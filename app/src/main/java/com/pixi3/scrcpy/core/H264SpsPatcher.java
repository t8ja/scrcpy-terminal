package com.pixi3.scrcpy.core;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Spec-compliant ITU-T H.264 SPS VUI patcher that forces:
 *   vui_parameters_present_flag = 1
 *   bitstream_restriction_flag = 1
 *   max_num_reorder_frames = 0
 *   max_dec_frame_buffering = max(1, max_num_ref_frames)
 *
 * MediaTek Android 5.0 OMX decoders (OMX.MTK.VIDEO.DECODER.AVC) otherwise allocate a 3+ frame
 * internal reorder DPB when the host encoder omits bitstream_restriction_flag, causing 100-300ms+
 * decode buffering latency. Any unexpected syntax safely falls back to the original config bytes.
 */
public final class H264SpsPatcher {

    private H264SpsPatcher() {}

    /**
     * Scans an Annex-B codec config buffer (SPS/PPS NAL units) and patches any SPS NAL (type 7).
     * Returns the original buffer unchanged if no SPS is found or if patching fails.
     */
    public static byte[] patchConfigPacket(byte[] annexB) {
        if (annexB == null || annexB.length < 6) {
            return annexB;
        }
        try {
            List<int[]> nals = findAnnexBNals(annexB);
            if (nals.isEmpty()) {
                return annexB;
            }
            boolean modified = false;
            ByteArrayOutputStream out = new ByteArrayOutputStream(annexB.length + 16);
            for (int[] nal : nals) {
                int startCodeOffset = nal[0];
                int startCodeLen = nal[1];
                int end = nal[2];
                int nalStart = startCodeOffset + startCodeLen;
                if (nalStart >= end) continue;

                int nalHeader = annexB[nalStart] & 0xFF;
                int nalType = nalHeader & 0x1F;
                if (nalType == 7) {
                    byte[] rawBody = new byte[end - (nalStart + 1)];
                    System.arraycopy(annexB, nalStart + 1, rawBody, 0, rawBody.length);
                    byte[] patchedBody = patchSpsNalBody(rawBody);
                    if (patchedBody != null) {
                        out.write(annexB, startCodeOffset, startCodeLen);
                        out.write(nalHeader);
                        out.write(patchedBody);
                        modified = true;
                        continue;
                    }
                }
                out.write(annexB, startCodeOffset, end - startCodeOffset);
            }
            return modified ? out.toByteArray() : annexB;
        } catch (Throwable ignored) {
            return annexB;
        }
    }

    private static List<int[]> findAnnexBNals(byte[] data) {
        List<int[]> starts = new ArrayList<>();
        int n = data.length;
        int i = 0;
        while (i < n - 3) {
            if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 0 && data[i + 3] == 1) {
                starts.add(new int[]{i, 4, 0});
                i += 4;
            } else if (data[i] == 0 && data[i + 1] == 0 && data[i + 2] == 1) {
                starts.add(new int[]{i, 3, 0});
                i += 3;
            } else {
                i++;
            }
        }
        for (int k = 0; k < starts.size(); k++) {
            starts.get(k)[2] = (k + 1 < starts.size()) ? starts.get(k + 1)[0] : n;
        }
        return starts;
    }

    private static byte[] patchSpsNalBody(byte[] escapedRbsp) {
        byte[] rbsp = removeEmulationPrevention(escapedRbsp);
        BitReader r = new BitReader(rbsp);
        BitWriter w = new BitWriter();

        int profileIdc = copyBits(r, w, 8);
        copyBits(r, w, 8); // constraint_set0..5 + reserved_zero_2bits
        copyBits(r, w, 8); // level_idc
        copyUE(r, w);      // seq_parameter_set_id

        if (profileIdc == 100 || profileIdc == 110 || profileIdc == 122 || profileIdc == 244
                || profileIdc == 44 || profileIdc == 83 || profileIdc == 86 || profileIdc == 118
                || profileIdc == 128 || profileIdc == 138 || profileIdc == 139 || profileIdc == 134) {
            int chromaFormatIdc = copyUE(r, w);
            if (chromaFormatIdc == 3) {
                copyBits(r, w, 1); // separate_colour_plane_flag
            }
            copyUE(r, w); // bit_depth_luma_minus8
            copyUE(r, w); // bit_depth_chroma_minus8
            copyBits(r, w, 1); // qpprime_y_zero_transform_bypass_flag
            int seqScalingMatrixPresent = copyBits(r, w, 1);
            if (seqScalingMatrixPresent == 1) {
                int count = (chromaFormatIdc != 3) ? 8 : 12;
                for (int i = 0; i < count; i++) {
                    if (copyBits(r, w, 1) == 1) {
                        copyScalingList(r, w, i < 6 ? 16 : 64);
                    }
                }
            }
        }

        copyUE(r, w); // log2_max_frame_num_minus4
        int picOrderCntType = copyUE(r, w);
        if (picOrderCntType == 0) {
            copyUE(r, w); // log2_max_pic_order_cnt_lsb_minus4
        } else if (picOrderCntType == 1) {
            copyBits(r, w, 1); // delta_pic_order_always_zero_flag
            copySE(r, w);      // offset_for_non_ref_pic
            copySE(r, w);      // offset_for_top_to_bottom_field
            int numRefFramesInPocCycle = copyUE(r, w);
            for (int i = 0; i < numRefFramesInPocCycle; i++) {
                copySE(r, w);
            }
        }

        int maxNumRefFrames = copyUE(r, w);
        copyBits(r, w, 1); // gaps_in_frame_num_value_allowed_flag
        copyUE(r, w);      // pic_width_in_mbs_minus1
        copyUE(r, w);      // pic_height_in_map_units_minus1
        int frameMbsOnly = copyBits(r, w, 1);
        if (frameMbsOnly == 0) {
            copyBits(r, w, 1); // mb_adaptive_frame_field_flag
        }
        copyBits(r, w, 1); // direct_8x8_inference_flag
        int frameCropping = copyBits(r, w, 1);
        if (frameCropping == 1) {
            copyUE(r, w);
            copyUE(r, w);
            copyUE(r, w);
            copyUE(r, w);
        }

        int vuiPresent = r.readBits(1);
        w.writeBits(1, 1); // Force vui_parameters_present_flag = 1

        int maxDecBuffering = Math.max(1, maxNumRefFrames);

        if (vuiPresent == 0) {
            // Minimal VUI with only bitstream_restriction_flag = 1
            w.writeBits(0, 1); // aspect_ratio_info_present_flag
            w.writeBits(0, 1); // overscan_info_present_flag
            w.writeBits(0, 1); // video_signal_type_present_flag
            w.writeBits(0, 1); // chroma_loc_info_present_flag
            w.writeBits(0, 1); // timing_info_present_flag
            w.writeBits(0, 1); // nal_hrd_parameters_present_flag
            w.writeBits(0, 1); // vcl_hrd_parameters_present_flag
            w.writeBits(0, 1); // pic_struct_present_flag
            writeLowLatencyBitstreamRestriction(w, maxDecBuffering);
        } else {
            // Copy existing VUI fields verbatim up to bitstream_restriction_flag
            if (copyBits(r, w, 1) == 1) { // aspect_ratio_info_present_flag
                int aspectRatioIdc = copyBits(r, w, 8);
                if (aspectRatioIdc == 255) { // Extended_SAR
                    copyBits(r, w, 16);
                    copyBits(r, w, 16);
                }
            }
            if (copyBits(r, w, 1) == 1) { // overscan_info_present_flag
                copyBits(r, w, 1);
            }
            if (copyBits(r, w, 1) == 1) { // video_signal_type_present_flag
                copyBits(r, w, 3); // video_format
                copyBits(r, w, 1); // video_full_range_flag
                if (copyBits(r, w, 1) == 1) { // colour_description_present_flag
                    copyBits(r, w, 8);
                    copyBits(r, w, 8);
                    copyBits(r, w, 8);
                }
            }
            if (copyBits(r, w, 1) == 1) { // chroma_loc_info_present_flag
                copyUE(r, w);
                copyUE(r, w);
            }
            if (copyBits(r, w, 1) == 1) { // timing_info_present_flag
                copyBits(r, w, 32);
                copyBits(r, w, 32);
                copyBits(r, w, 1);
            }
            int nalHrd = copyBits(r, w, 1);
            if (nalHrd == 1) {
                copyHrdParameters(r, w);
            }
            int vclHrd = copyBits(r, w, 1);
            if (vclHrd == 1) {
                copyHrdParameters(r, w);
            }
            if (nalHrd == 1 || vclHrd == 1) {
                copyBits(r, w, 1); // low_delay_hrd_flag
            }
            copyBits(r, w, 1); // pic_struct_present_flag

            // Replace/add bitstream_restriction_flag block with max_num_reorder_frames = 0
            int bitstreamRestrictionPresent = r.readBits(1);
            if (bitstreamRestrictionPresent == 1) {
                // Consume existing fields
                int mvOverPic = r.readBits(1);
                int maxBytes = r.readUE();
                int maxBits = r.readUE();
                int log2H = r.readUE();
                int log2V = r.readUE();
                r.readUE(); // old max_num_reorder_frames
                r.readUE(); // old max_dec_frame_buffering

                w.writeBits(1, 1);
                w.writeBits(mvOverPic, 1);
                w.writeUE(maxBytes);
                w.writeUE(maxBits);
                w.writeUE(log2H);
                w.writeUE(log2V);
                w.writeUE(0);               // max_num_reorder_frames = 0
                w.writeUE(maxDecBuffering); // max_dec_frame_buffering
            } else {
                writeLowLatencyBitstreamRestriction(w, maxDecBuffering);
            }
        }

        // rbsp_trailing_bits(): single 1-bit followed by zero padding to byte boundary
        w.writeBits(1, 1);
        byte[] patchedRbsp = w.toByteArray();
        return addEmulationPrevention(patchedRbsp);
    }

    private static void writeLowLatencyBitstreamRestriction(BitWriter w, int maxDecBuffering) {
        w.writeBits(1, 1); // bitstream_restriction_flag = 1
        w.writeBits(1, 1); // motion_vectors_over_pic_boundaries_flag = 1
        w.writeUE(2);      // max_bytes_per_pic_denom
        w.writeUE(1);      // max_bits_per_mb_denom
        w.writeUE(16);     // log2_max_mv_length_horizontal
        w.writeUE(16);     // log2_max_mv_length_vertical
        w.writeUE(0);      // max_num_reorder_frames = 0 (ZERO REORDER BUFFER!)
        w.writeUE(maxDecBuffering);
    }

    private static void copyScalingList(BitReader r, BitWriter w, int size) {
        int lastScale = 8;
        int nextScale = 8;
        for (int j = 0; j < size; j++) {
            if (nextScale != 0) {
                int delta = copySE(r, w);
                nextScale = (lastScale + delta + 256) % 256;
            }
            lastScale = (nextScale == 0) ? lastScale : nextScale;
        }
    }

    private static void copyHrdParameters(BitReader r, BitWriter w) {
        int cpbCntMinus1 = copyUE(r, w);
        copyBits(r, w, 4); // bit_rate_scale
        copyBits(r, w, 4); // cpb_size_scale
        for (int i = 0; i <= cpbCntMinus1; i++) {
            copyUE(r, w);
            copyUE(r, w);
            copyBits(r, w, 1);
        }
        copyBits(r, w, 5); // initial_cpb_removal_delay_length_minus1
        copyBits(r, w, 5); // cpb_removal_delay_length_minus1
        copyBits(r, w, 5); // dpb_output_delay_length_minus1
        copyBits(r, w, 5); // time_offset_length
    }

    private static int copyBits(BitReader r, BitWriter w, int n) {
        int v = r.readBits(n);
        w.writeBits(v, n);
        return v;
    }

    private static int copyUE(BitReader r, BitWriter w) {
        int v = r.readUE();
        w.writeUE(v);
        return v;
    }

    private static int copySE(BitReader r, BitWriter w) {
        int v = r.readSE();
        w.writeSE(v);
        return v;
    }

    private static byte[] removeEmulationPrevention(byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
        int zeros = 0;
        for (byte b : data) {
            if (zeros == 2 && b == 0x03) {
                zeros = 0;
                continue;
            }
            out.write(b);
            zeros = (b == 0) ? (zeros + 1) : 0;
        }
        return out.toByteArray();
    }

    private static byte[] addEmulationPrevention(byte[] rbsp) {
        ByteArrayOutputStream out = new ByteArrayOutputStream(rbsp.length + 4);
        int zeros = 0;
        for (byte b : rbsp) {
            if (zeros == 2 && (b & 0xFC) == 0) { // 0x00, 0x01, 0x02, 0x03
                out.write(0x03);
                zeros = 0;
            }
            out.write(b);
            zeros = (b == 0) ? (zeros + 1) : 0;
        }
        return out.toByteArray();
    }

    private static final class BitReader {
        private final byte[] data;
        private int bitPos;

        BitReader(byte[] data) {
            this.data = data;
        }

        int readBits(int n) {
            int val = 0;
            for (int i = 0; i < n; i++) {
                int byteIdx = bitPos >>> 3;
                if (byteIdx >= data.length) {
                    throw new IndexOutOfBoundsException("Unexpected end of SPS RBSP");
                }
                int bit = (data[byteIdx] >>> (7 - (bitPos & 7))) & 1;
                val = (val << 1) | bit;
                bitPos++;
            }
            return val;
        }

        int readUE() {
            int zeros = 0;
            while (readBits(1) == 0) {
                zeros++;
                if (zeros > 30) throw new IllegalStateException("Invalid Exp-Golomb code");
            }
            if (zeros == 0) return 0;
            return ((1 << zeros) - 1) + readBits(zeros);
        }

        int readSE() {
            int codeNum = readUE();
            int sign = ((codeNum & 1) == 1) ? 1 : -1;
            return sign * ((codeNum + 1) >>> 1);
        }
    }

    private static final class BitWriter {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private int currentByte;
        private int bitsInByte;

        void writeBits(int value, int n) {
            for (int i = n - 1; i >= 0; i--) {
                currentByte = (currentByte << 1) | ((value >>> i) & 1);
                bitsInByte++;
                if (bitsInByte == 8) {
                    out.write(currentByte);
                    currentByte = 0;
                    bitsInByte = 0;
                }
            }
        }

        void writeUE(int value) {
            int codeNum = value + 1;
            int bits = 32 - Integer.numberOfLeadingZeros(codeNum);
            writeBits(0, bits - 1);
            writeBits(codeNum, bits);
        }

        void writeSE(int value) {
            int codeNum = (value <= 0) ? (-2 * value) : (2 * value - 1);
            writeUE(codeNum);
        }

        byte[] toByteArray() {
            if (bitsInByte > 0) {
                out.write(currentByte << (8 - bitsInByte));
                currentByte = 0;
                bitsInByte = 0;
            }
            return out.toByteArray();
        }
    }
}
