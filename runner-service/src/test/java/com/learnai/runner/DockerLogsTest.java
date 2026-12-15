package com.learnai.runner;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class DockerLogsTest {
    static byte[] frame(int stream, byte[] payload) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(stream);
        out.write(0);
        out.write(0);
        out.write(0);
        int n = payload.length;
        out.write((n >>> 24) & 0xFF);
        out.write((n >>> 16) & 0xFF);
        out.write((n >>> 8) & 0xFF);
        out.write(n & 0xFF);
        out.writeBytes(payload);
        return out.toByteArray();
    }

    static byte[] frames(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts) {
            out.writeBytes(part);
        }
        return out.toByteArray();
    }

    @Test
    void stdoutAndStderrAreSeparated() throws Exception {
        byte[] data = frames(frame(1, "a\n".getBytes()), frame(2, "err\n".getBytes()), frame(1, "b\n".getBytes()));
        DockerLogs.Captured c = DockerLogs.read(new ByteArrayInputStream(data), 65536);
        assertThat(c.stdout()).isEqualTo("a\nb\n");
        assertThat(c.stderr()).isEqualTo("err\n");
        assertThat(c.truncated()).isFalse();
    }

    @Test
    void eachStreamIsTruncatedBeyond64KiB() throws Exception {
        byte[] big = "x".repeat(40_000).getBytes();
        byte[] data = frames(frame(1, big), frame(1, big), frame(2, "e".getBytes()));
        DockerLogs.Captured c = DockerLogs.read(new ByteArrayInputStream(data), 65536);
        assertThat(c.stdout()).hasSize(65536);
        assertThat(c.stdoutTruncated()).isTrue();
        assertThat(c.stderr()).isEqualTo("e");
        assertThat(c.stderrTruncated()).isFalse();
        DockerLogs.Captured exact = DockerLogs.read(new ByteArrayInputStream(frame(2, "y".repeat(65536).getBytes())), 65536);
        assertThat(exact.stderrTruncated()).isFalse();
    }

    @Test
    void aCutInsideAMultiByteCharacterIsDropped() throws Exception {
        byte[] text = ("a".repeat(9) + "é").getBytes(StandardCharsets.UTF_8); // 11 octets
        DockerLogs.Captured c = DockerLogs.read(new ByteArrayInputStream(frame(1, text)), 10);
        assertThat(c.stdout()).isEqualTo("a".repeat(9));
        assertThat(DockerLogs.utf8Prefix("€".getBytes(StandardCharsets.UTF_8))).isEqualTo("€");
        assertThat(DockerLogs.utf8Prefix(new byte[] {(byte) 0xE2, (byte) 0x82})).isEmpty();
    }

    @Test
    void aRawStreamIsStandardOutputAndAnEmptyStreamIsEmpty() throws Exception {
        assertThat(DockerLogs.read(new ByteArrayInputStream("hello world".getBytes()), 100).stdout()).isEqualTo("hello world");
        DockerLogs.Captured empty = DockerLogs.read(new ByteArrayInputStream(new byte[0]), 100);
        assertThat(empty.stdout()).isEmpty();
        assertThat(empty.stderr()).isEmpty();
    }
}
