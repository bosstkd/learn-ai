package com.learnai.runner;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Journaux d'un conteneur sans TTY : flux MULTIPLEXÉ de l'API Docker (en-tête de 8 octets : type 1 = stdout,
 * 2 = stderr, 3 octets nuls, taille sur 4 octets gros-boutiste, puis la charge). Chaque flux est gardé jusqu'à
 * {@code maxBytes} ; au-delà il est TRONQUÉ (indicateur). Lecture bornée à {@link #MAX_READ_BYTES} au total.
 */
public final class DockerLogs {
    /** Au-delà, le reste du flux n'est plus lu (le moteur garde lui-même au plus 1 Mo de journal par conteneur). */
    public static final long MAX_READ_BYTES = 4L * 1024 * 1024;

    private DockerLogs() {
    }

    public record Captured(String stdout, String stderr, boolean stdoutTruncated, boolean stderrTruncated) {
        public boolean truncated() {
            return stdoutTruncated || stderrTruncated;
        }
    }

    public static Captured read(InputStream in, int maxBytes) throws IOException {
        Sink out = new Sink(maxBytes);
        Sink err = new Sink(maxBytes);
        byte[] header = new byte[8];
        long total = 0;
        while (total < MAX_READ_BYTES) {
            int got = in.readNBytes(header, 0, 8);
            if (got == 0) {
                break;
            }
            if (got < 8 || header[0] > 2 || header[1] != 0 || header[2] != 0 || header[3] != 0) {
                // Flux non multiplexé (conteneur avec TTY) : tout est la sortie standard.
                out.write(header, 0, got);
                total += got + copyRaw(in, out, MAX_READ_BYTES - total - got);
                break;
            }
            long size = ((header[4] & 0xFFL) << 24) | ((header[5] & 0xFFL) << 16) | ((header[6] & 0xFFL) << 8)
                    | (header[7] & 0xFFL);
            Sink target = header[0] == 2 ? err : out;
            total += 8 + size;
            long left = size;
            byte[] buffer = new byte[8192];
            while (left > 0) {
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (n < 0) {
                    left = 0;
                    break;
                }
                target.write(buffer, 0, n);
                left -= n;
            }
        }
        return new Captured(out.text(), err.text(), out.truncated, err.truncated);
    }

    private static long copyRaw(InputStream in, Sink out, long limit) throws IOException {
        byte[] buffer = new byte[8192];
        long copied = 0;
        int n;
        while (copied < limit && (n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
            copied += n;
        }
        return copied;
    }

    /** Préfixe UTF-8 valide de {@code bytes} (une coupure au milieu d'un caractère multi-octets est retirée). */
    static String utf8Prefix(byte[] bytes) {
        int end = bytes.length;
        int back = 0;
        while (back < 3 && end - back - 1 >= 0 && (bytes[end - back - 1] & 0xC0) == 0x80) {
            back++;
        }
        int lead = end - back - 1;
        if (lead >= 0) {
            int b = bytes[lead] & 0xFF;
            int expected = b >= 0xF0 ? 4 : b >= 0xE0 ? 3 : b >= 0xC0 ? 2 : 1;
            if (expected > back + 1) {
                end = lead;
            }
        }
        return new String(bytes, 0, end, StandardCharsets.UTF_8);
    }

    private static final class Sink {
        private final int max;
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private boolean truncated;
        private boolean complete = true;

        Sink(int max) {
            this.max = max;
        }

        void write(byte[] data, int offset, int length) {
            int room = max - bytes.size();
            if (length > room) {
                truncated = true;
                complete = false;
            }
            if (room > 0) {
                bytes.write(data, offset, Math.min(room, length));
            }
        }

        String text() {
            byte[] data = bytes.toByteArray();
            return complete ? new String(data, StandardCharsets.UTF_8) : utf8Prefix(data);
        }
    }
}
