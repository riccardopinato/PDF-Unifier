package com.example;

import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Bounded verification of a provider's bytes after its output stream closes. */
final class PdfCopyIntegrity {
    private PdfCopyIntegrity() {}

    static final class Mismatch extends IOException {
        Mismatch() { super("Destination PDF bytes do not match"); }
    }

    static void verify(InputStream actual, long expectedBytes, byte[] expectedDigest,
                       Runnable checkActive) throws IOException {
        if (expectedBytes <= 0 || expectedDigest.length != 32) {
            throw new IllegalArgumentException("Invalid PDF copy evidence");
        }
        final MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 unavailable", failure);
        }
        byte[] buffer = new byte[64 * 1024];
        long received = 0;
        while (true) {
            checkActive.run();
            // Read no more than one byte past the expected end.
            long remaining = expectedBytes - received;
            int limit = remaining >= buffer.length ? buffer.length : (int) remaining + 1;
            int count = actual.read(buffer, 0, limit);
            checkActive.run();
            if (count < 0) break;
            if (count == 0) throw new IOException("Destination read made no progress");
            if (count > expectedBytes - received) throw new Mismatch();
            digest.update(buffer, 0, count);
            received += count;
        }
        if (received != expectedBytes || !MessageDigest.isEqual(expectedDigest, digest.digest())) {
            throw new Mismatch();
        }
    }
}
