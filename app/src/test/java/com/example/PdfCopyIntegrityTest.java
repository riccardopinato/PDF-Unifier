package com.example;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.CancellationException;

import static org.junit.Assert.*;

public class PdfCopyIntegrityTest {
    private static byte[] digest(byte[] bytes) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(bytes);
    }

    private static byte[] source() {
        byte[] bytes = new byte[200000];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) (i % 251);
        return bytes;
    }

    private static void verify(byte[] source, byte[] actual) throws Exception {
        PdfCopyIntegrity.verify(new ByteArrayInputStream(actual), source.length,
                digest(source), () -> {});
    }

    @Test public void acceptsTheExactBytesAcrossMultipleChunks() throws Exception {
        byte[] expected = source();
        verify(expected, expected.clone());
    }

    @Test public void rejectsProviderThatSilentlyStoresOnlyAPrefix() throws Exception {
        byte[] expected = source();
        ByteArrayOutputStream provider = new ByteArrayOutputStream();
        OutputStream silentProvider = new OutputStream() {
            @Override public void write(int b) { if (provider.size() < expected.length / 2) provider.write(b); }
            @Override public void write(byte[] b, int off, int len) {
                provider.write(b, off, Math.min(len, Math.max(0, expected.length / 2 - provider.size())));
            }
        };
        long accepted = new ByteArrayInputStream(expected).transferTo(silentProvider);
        // Old counter-only check passes even though the persisted prefix is shorter.
        assertEquals(expected.length, accepted);
        assertRejected(expected, provider.toByteArray());
    }

    @Test public void rejectsSameLengthCorruptionAndExtraBytes() throws Exception {
        byte[] expected = source();
        byte[] corrupt = expected.clone();
        corrupt[180000] ^= 1;
        assertRejected(expected, corrupt);
        assertRejected(expected, Arrays.copyOf(expected, expected.length + 1));
    }

    @Test public void rejectsZeroProgressAndHonorsCancellationAfterRead() throws Exception {
        byte[] expected = source();
        InputStream zero = new InputStream() {
            @Override public int read() { return 0; }
            @Override public int read(byte[] b, int off, int len) { return 0; }
        };
        try {
            PdfCopyIntegrity.verify(zero, expected.length, digest(expected), () -> {});
            fail("Zero progress must fail");
        } catch (IOException expectedFailure) { }
        final int[] checks = {0};
        try {
            PdfCopyIntegrity.verify(new ByteArrayInputStream(expected), expected.length,
                    digest(expected), () -> {
                        if (++checks[0] == 2) throw new CancellationException();
                    });
            fail("Cancellation must propagate");
        } catch (CancellationException expectedCancellation) { }
    }

    private static void assertRejected(byte[] expected, byte[] actual) throws Exception {
        try {
            verify(expected, actual);
            fail("Nonidentical persisted content must fail");
        } catch (IOException expectedFailure) { }
    }
}
