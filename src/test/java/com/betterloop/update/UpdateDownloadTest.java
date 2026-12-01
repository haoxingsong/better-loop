package com.betterloop.update;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("更新服务：下载、断点续传与校验")
class UpdateDownloadTest {

    private HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) {
            server.stop(0);
        }
    }

    private String startServer(byte[] payload, boolean cutFirstResponse) throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicBoolean first = new AtomicBoolean(true);
        AtomicInteger rangeRequests = new AtomicInteger();
        server.createContext("/file", exchange -> {
            long start = 0;
            String range = exchange.getRequestHeaders().getFirst("Range");
            if (range != null && range.startsWith("bytes=")) {
                rangeRequests.incrementAndGet();
                String spec = range.substring(6);
                int dash = spec.indexOf('-');
                start = Long.parseLong(dash > 0 ? spec.substring(0, dash) : spec);
            }
            long remaining = payload.length - start;
            if (start > 0) {
                exchange.getResponseHeaders().add("Content-Range",
                        "bytes " + start + "-" + (payload.length - 1) + "/" + payload.length);
                exchange.sendResponseHeaders(206, remaining);
            } else {
                exchange.sendResponseHeaders(200, payload.length);
            }
            try (OutputStream out = exchange.getResponseBody()) {
                int offset = (int) start;
                if (cutFirstResponse && start == 0 && first.getAndSet(false)) {
                    // 模拟网络中断：只发一半就断开
                    out.write(payload, offset, payload.length / 2);
                    out.flush();
                    exchange.close();
                    return;
                }
                out.write(payload, offset, payload.length - offset);
            } catch (IOException ignored) {
                // 客户端提前断开
            } finally {
                exchange.close();
            }
        });
        server.start();
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/file";
    }

    private static byte[] payload(int size) {
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) {
            data[i] = (byte) (i * 31 % 251);
        }
        return data;
    }

    private static String digestOf(byte[] data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        return "sha256:" + HexFormat.of().formatHex(md.digest(data));
    }

    private static UpdateService.Asset asset(String url, byte[] data, String digest) {
        return new UpdateService.Asset("BetterLoop-1.1.0.msi", data.length, url, url, digest);
    }

    @Test
    @DisplayName("正常下载：写盘、进度到 100、无残留 .part")
    void downloadsFile(@TempDir Path dir) throws Exception {
        byte[] data = payload(300 * 1024);
        String url = startServer(data, false);
        AtomicInteger lastPercent = new AtomicInteger(-1);

        Path file = new UpdateService().download(asset(url, data, digestOf(data)), dir, lastPercent::set);

        assertEquals("BetterLoop-1.1.0.msi", file.getFileName().toString());
        assertArrayEquals(data, Files.readAllBytes(file));
        assertEquals(100, lastPercent.get());
        assertFalse(Files.exists(dir.resolve("BetterLoop-1.1.0.msi.part")));
    }

    @Test
    @DisplayName("首次连接被切断时用 Range 续传，最终文件完整")
    void resumesAfterConnectionCut(@TempDir Path dir) throws Exception {
        byte[] data = payload(400 * 1024);
        String url = startServer(data, true);

        Path file = new UpdateService().download(asset(url, data, digestOf(data)), dir, p -> { });

        assertArrayEquals(data, Files.readAllBytes(file));
        assertFalse(Files.exists(dir.resolve("BetterLoop-1.1.0.msi.part")));
    }

    @Test
    @DisplayName("digest 不匹配时报校验失败并清理半成品")
    void rejectsWrongDigest(@TempDir Path dir) throws Exception {
        byte[] data = payload(64 * 1024);
        String url = startServer(data, false);

        UpdateException error = assertThrows(UpdateException.class,
                () -> new UpdateService().download(asset(url, data, "sha256:deadbeef"), dir, p -> { }));

        assertTrue(error.getMessage().contains("校验失败"), error.getMessage());
        assertFalse(Files.exists(dir.resolve("BetterLoop-1.1.0.msi")));
        assertFalse(Files.exists(dir.resolve("BetterLoop-1.1.0.msi.part")));
    }

    @Test
    @DisplayName("404 时给出可读的下载失败信息")
    void reportsHttpError(@TempDir Path dir) throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/missing", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.start();
        String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/missing";
        byte[] data = payload(16);

        UpdateException error = assertThrows(UpdateException.class,
                () -> new UpdateService().download(asset(url, data, ""), dir, p -> { }));
        assertTrue(error.getMessage().contains("404"), error.getMessage());
        assertTrue(new String(error.getMessage().getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8)
                .contains("下载失败"));
    }
}
