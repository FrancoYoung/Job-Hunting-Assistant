package com.jobassistant.modules.resume;

import com.jobassistant.modules.resume.api.v1.ResumeDocument;
import com.jobassistant.modules.resume.api.v1.ResumePhotoProvider;
import com.jobassistant.modules.resume.service.render.PhotoBytes;
import com.jobassistant.modules.resume.service.render.RenderException;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Synthetic solid-color PNG fixtures, never real E photos or a claim of E integration. */
class PhotoBytesTest {
    @Test void acceptsMetadataFreeRgbAndRgbaWithMatchingDigestAndDimensions() {
        for (int channels : List.of(3, 4)) {
            var bytes = png(32, 40, channels, raw(32, 40, channels, 17), null);
            assertThatCode(() -> PhotoBytes.validate(reference("fixture-photo", bytes, 32, 40), bytes)).doesNotThrowAnyException();
        }
    }

    @Test void absentPhotoRequiresAbsentBytesAndSelectedPhotoRequiresBytes() {
        assertThatCode(() -> PhotoBytes.validate(null, null)).doesNotThrowAnyException();
        var bytes = pngFixture(17);
        code("INVALID_PHOTO", () -> PhotoBytes.validate(null, bytes));
        code("PHOTO_MISSING", () -> PhotoBytes.validate(reference("fixture-photo", bytes, 32, 40), null));
    }

    @Test void rejectsMismatchedDigestAndDimensions() {
        var bytes = pngFixture(17);
        code("INVALID_PHOTO", () -> PhotoBytes.validate(new ResumeDocument.Photo("fixture-photo", "0".repeat(64), "image/png", 32, 40), bytes));
        code("INVALID_PHOTO", () -> PhotoBytes.validate(reference("fixture-photo", bytes, 33, 40), bytes));
        code("INVALID_PHOTO", () -> PhotoBytes.validate(reference("fixture-photo", bytes, 32, 41), bytes));
    }

    @Test void rejectsMalformedPngEvenWhenItsDigestMatches() {
        var valid = pngFixture(17);
        var wrongSignature = valid.clone(); wrongSignature[0] = 0;
        var wrongCrc = valid.clone(); wrongCrc[29] ^= 1;
        var trailing = Arrays.copyOf(valid, valid.length + 1);
        for (byte[] invalid : List.of(new byte[0], new byte[60], wrongSignature, wrongCrc,
                Arrays.copyOf(valid, valid.length - 1), trailing)) {
            code("INVALID_PHOTO", () -> PhotoBytes.validate(reference("fixture-photo", invalid, 32, 40), invalid));
        }
    }

    @Test void rejectsPhotoOverTwoMiBEvenWithMatchingDigest() {
        var bytes = new byte[PhotoBytes.MAX_BYTES + 1];
        code("INVALID_PHOTO", () -> PhotoBytes.validate(reference("oversize-fixture", bytes, 32, 40), bytes));
    }

    @Test void ancillaryMetadataAndUnknownChunksAreRejected() {
        for (String chunk : List.of("tEXt", "iTXt", "eXIf", "pHYs", "zzZZ")) {
            var bytes = png(32, 40, 3, raw(32, 40, 3, 17), chunk);
            code("INVALID_PHOTO", () -> PhotoBytes.validate(reference("metadata-fixture", bytes, 32, 40), bytes));
        }
    }

    @Test void invalidColorDepthCompressionFilterOrInterlaceCannotReachRenderer() {
        for (int offset : List.of(24, 25, 26, 27, 28)) {
            var bytes = pngFixture(17);
            bytes[offset] = (byte) (offset == 24 ? 16 : offset == 25 ? 3 : 1);
            var crc = new CRC32(); crc.update(bytes, 12, 17);
            ByteBuffer.wrap(bytes).putInt(29, (int) crc.getValue());
            code("INVALID_PHOTO", () -> PhotoBytes.validate(reference("header-fixture", bytes, 32, 40), bytes));
        }
    }

    @Test void inflatedLengthAndPerRowFilterAreValidated() {
        var exact = raw(32, 40, 3, 17);
        var badFilter = exact.clone(); badFilter[0] = 5;
        for (byte[] raw : List.of(Arrays.copyOf(exact, exact.length - 1), Arrays.copyOf(exact, exact.length + 1), badFilter)) {
            var bytes = png(32, 40, 3, raw, null);
            code("INVALID_PHOTO", () -> PhotoBytes.validate(reference("raw-fixture", bytes, 32, 40), bytes));
        }
    }

    @Test void providerAssetDefensivelyCopiesBytesInBothDirections() {
        var original = pngFixture(17); var expected = original.clone();
        var asset = new ResumePhotoProvider.Asset("fixture-owner", reference("fixture-photo", original, 32, 40), original);
        original[0] = 0;
        assertThat(asset.bytes()).containsExactly(expected);
        var received = asset.bytes(); received[0] = 0;
        assertThat(asset.bytes()).containsExactly(expected);
    }

    static byte[] pngFixture(int color) { return png(32, 40, 3, raw(32, 40, 3, color), null); }

    static ResumeDocument.Photo reference(String id, byte[] bytes, int width, int height) {
        try {
            return new ResumeDocument.Photo(id, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)), "image/png", width, height);
        } catch (Exception impossible) { throw new AssertionError(impossible); }
    }

    private static byte[] raw(int width, int height, int channels, int color) {
        var raw = new byte[height * (width * channels + 1)];
        for (int row = 0; row < height; row++) {
            int offset = row * (width * channels + 1);
            raw[offset] = 0;
            Arrays.fill(raw, offset + 1, offset + 1 + width * channels, (byte) color);
        }
        return raw;
    }

    private static byte[] png(int width, int height, int channels, byte[] raw, String extraChunk) {
        try {
            var bytes = new ByteArrayOutputStream(); var out = new DataOutputStream(bytes);
            out.writeLong(0x89504e470d0a1a0aL);
            byte[] header = ByteBuffer.allocate(13).putInt(width).putInt(height).put((byte) 8)
                .put((byte) (channels == 3 ? 2 : 6)).put((byte) 0).put((byte) 0).put((byte) 0).array();
            chunk(out, "IHDR", header);
            if (extraChunk != null) chunk(out, extraChunk, "synthetic metadata".getBytes(StandardCharsets.US_ASCII));
            var deflater = new Deflater(); var compressed = new ByteArrayOutputStream();
            try {
                deflater.setInput(raw); deflater.finish(); var buffer = new byte[1024];
                while (!deflater.finished()) { int length = deflater.deflate(buffer); compressed.write(buffer, 0, length); }
            } finally { deflater.end(); }
            chunk(out, "IDAT", compressed.toByteArray()); chunk(out, "IEND", new byte[0]);
            return bytes.toByteArray();
        } catch (Exception impossible) { throw new AssertionError(impossible); }
    }

    private static void chunk(DataOutputStream out, String kind, byte[] data) throws Exception {
        var name = kind.getBytes(StandardCharsets.US_ASCII); var crc = new CRC32(); crc.update(name); crc.update(data);
        out.writeInt(data.length); out.write(name); out.write(data); out.writeInt((int) crc.getValue());
    }

    private static void code(String expected, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(RenderException.class,
            error -> assertThat(error.code()).isEqualTo(expected));
    }
}
