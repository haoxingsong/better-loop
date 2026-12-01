package com.betterloop.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * 基于 GitHub Releases 的更新服务：查询最新版本、下载安装包（校验 SHA256）、启动安装程序。
 *
 * <p>仓库是公开的，因此查询与下载都不需要任何 Token。</p>
 */
public class UpdateService {

    public static final String OWNER = "haoxingsong";
    public static final String REPO = "better-loop";
    public static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/" + OWNER + "/" + REPO + "/releases/latest";

    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    public UpdateService() {
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                // 走 HTTP/1.1：GitHub 的下载 CDN 在部分代理/运营商网络下 HTTP/2 会卡住不返回数据
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    public record Asset(String name, long size, String apiUrl, String browserUrl, String digest) {

        public boolean isMsi() {
            return name.toLowerCase(Locale.ROOT).endsWith(".msi");
        }

        public boolean isJar() {
            return name.toLowerCase(Locale.ROOT).endsWith(".jar");
        }
    }

    public record ReleaseInfo(String tag, String version, String title, String notes, String pageUrl,
                              List<Asset> assets) {

        public Optional<Asset> installer() {
            return assets.stream().filter(Asset::isMsi).findFirst()
                    .or(() -> assets.stream().filter(Asset::isJar).findFirst());
        }
    }

    /**
     * 查询最新版本，若比当前版本新则返回发布信息。
     */
    public Optional<ReleaseInfo> checkLatest(String currentVersion) throws UpdateException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(LATEST_RELEASE_API))
                .timeout(Duration.ofSeconds(20))
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "BetterLoop-Updater")
                .GET()
                .build();
        HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new UpdateException("无法连接更新服务器，请检查网络：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpdateException("检查更新被中断", e);
        }
        int status = response.statusCode();
        if (status == 404) {
            throw new UpdateException("仓库里还没有已发布的版本");
        }
        if (status == 403) {
            throw new UpdateException("更新接口访问受限（HTTP 403），请稍后再试");
        }
        if (status != 200) {
            throw new UpdateException("检查更新失败（HTTP " + status + "）");
        }
        ReleaseInfo info = parseRelease(response.body());
        if (Version.isNewer(info.version(), currentVersion)) {
            return Optional.of(info);
        }
        return Optional.empty();
    }

    ReleaseInfo parseRelease(String json) throws UpdateException {
        JsonNode root;
        try {
            root = mapper.readTree(json);
        } catch (IOException e) {
            throw new UpdateException("更新信息格式不正确", e);
        }
        String tag = root.path("tag_name").asText("");
        String version = Version.normalize(tag);
        if (version.isEmpty()) {
            throw new UpdateException("更新信息缺少版本号");
        }
        List<Asset> assets = new ArrayList<>();
        for (JsonNode node : root.path("assets")) {
            assets.add(new Asset(
                    node.path("name").asText(""),
                    node.path("size").asLong(0),
                    node.path("url").asText(""),
                    node.path("browser_download_url").asText(""),
                    node.path("digest").asText("")));
        }
        return new ReleaseInfo(
                tag,
                version,
                root.path("name").asText(tag),
                root.path("body").asText(""),
                root.path("html_url").asText(""),
                List.copyOf(assets));
    }

    /**
     * 下载安装包到指定目录，带百分比回调；若发布信息里带 digest 会做 SHA256 校验。
     */
    public Path download(Asset asset, Path targetDir, Consumer<Integer> progress) throws UpdateException {
        if (asset.browserUrl().isBlank() && asset.apiUrl().isBlank()) {
            throw new UpdateException("该版本没有可下载的安装包");
        }
        try {
            Files.createDirectories(targetDir);
        } catch (IOException e) {
            throw new UpdateException("无法创建更新目录：" + e.getMessage(), e);
        }
        String safeName = asset.name().replaceAll("[\\\\/:*?\"<>|]", "_");
        Path temp = targetDir.resolve(safeName + ".part");
        Path target = targetDir.resolve(safeName);

        // 先走 API 地址（api.github.com 会 302 到 CDN，国内网络下比 github.com/…/releases/download 更稳），失败再退回网页地址
        List<String> candidates = new ArrayList<>();
        if (!asset.apiUrl().isBlank()) {
            candidates.add(asset.apiUrl());
        }
        if (!asset.browserUrl().isBlank()) {
            candidates.add(asset.browserUrl());
        }
        UpdateException failure = null;
        for (int i = 0; i < candidates.size(); i++) {
            if (i > 0) {
                cleanup(temp); // 换地址重下，之前的半截文件作废
            }
            try {
                transfer(candidates.get(i), temp, asset, progress);
                failure = null;
                break;
            } catch (UpdateException e) {
                failure = e;
            }
        }
        if (failure != null) {
            cleanup(temp);
            throw failure;
        }
        if (!asset.digest().isBlank()) {
            String actual = "sha256:" + HexFormat.of().formatHex(sha256Of(temp));
            if (!actual.equalsIgnoreCase(asset.digest())) {
                cleanup(temp);
                throw new UpdateException("安装包校验失败，可能下载不完整，请重试");
            }
        }
        try {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            cleanup(temp);
            throw new UpdateException("保存安装包失败：" + e.getMessage(), e);
        }
        progress.accept(100);
        return target;
    }

    /**
     * 单个地址的下载：断点续传 + 读超时 + 重试，网络抖动时不会从头再来。
     */
    private void transfer(String url, Path temp, Asset asset, Consumer<Integer> progress) throws UpdateException {
        long total = asset.size();
        IOException last = null;
        for (int attempt = 1; attempt <= 5; attempt++) {
            long done;
            try {
                done = Files.exists(temp) ? Files.size(temp) : 0;
            } catch (IOException e) {
                cleanup(temp);
                done = 0;
            }
            if (total > 0 && done == total) {
                return;
            }
            if (total > 0 && done > total) {
                cleanup(temp);
                done = 0;
            }
            HttpURLConnection connection = null;
            try {
                connection = open(url, done);
                int code = connection.getResponseCode();
                if (code == 200 && done > 0) {
                    // 服务器不支持断点，之前的半截文件作废，从头来
                    cleanup(temp);
                    done = 0;
                } else if (code != 200 && code != 206) {
                    throw new IOException("HTTP " + code);
                }
                if (total <= 0) {
                    total = connection.getContentLengthLong() > 0
                            ? connection.getContentLengthLong() + done
                            : 0;
                }
                long written = done;
                int lastPercent = -1;
                try (InputStream in = connection.getInputStream();
                     OutputStream out = Files.newOutputStream(temp, StandardOpenOption.CREATE,
                             StandardOpenOption.APPEND)) {
                    byte[] buffer = new byte[64 * 1024];
                    int len;
                    while ((len = in.read(buffer)) > 0) {
                        out.write(buffer, 0, len);
                        written += len;
                        if (total > 0) {
                            int percent = (int) Math.min(99, written * 100 / total);
                            if (percent != lastPercent) {
                                lastPercent = percent;
                                progress.accept(percent);
                            }
                        }
                    }
                } finally {
                    connection.disconnect();
                }
                long size = Files.size(temp);
                if (total > 0 && size < total) {
                    throw new IOException("连接中断（已下载 " + size + "/" + total + " 字节）");
                }
                return;
            } catch (IOException e) {
                last = e;
                if (connection != null) {
                    connection.disconnect();
                }
                if (attempt < 5) {
                    sleep(500L * attempt);
                }
            }
        }
        throw new UpdateException("下载失败：" + (last == null ? "未知错误" : last.getMessage()), last);
    }

    private HttpURLConnection open(String url, long alreadyHave) throws IOException {
        String current = url;
        for (int hop = 0; hop < 5; hop++) {
            HttpURLConnection connection = (HttpURLConnection) new URL(current).openConnection();
            connection.setInstanceFollowRedirects(false);
            connection.setConnectTimeout(15_000);
            connection.setReadTimeout(30_000);
            connection.setRequestProperty("Accept", "application/octet-stream");
            connection.setRequestProperty("User-Agent", "BetterLoop-Updater");
            if (alreadyHave > 0) {
                connection.setRequestProperty("Range", "bytes=" + alreadyHave + "-");
            }
            int code = connection.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String location = connection.getHeaderField("Location");
                connection.disconnect();
                if (location == null || location.isBlank()) {
                    throw new IOException("重定向缺少地址");
                }
                current = location;
                continue;
            }
            return connection;
        }
        throw new IOException("重定向次数过多");
    }

    private static byte[] sha256Of(Path file) throws UpdateException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int len;
                while ((len = in.read(buffer)) > 0) {
                    digest.update(buffer, 0, len);
                }
            }
        } catch (Exception e) {
            throw new UpdateException("校验安装包失败：" + e.getMessage(), e);
        }
        return digest.digest();
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private void cleanup(Path temp) {
        try {
            Files.deleteIfExists(temp);
        } catch (IOException ignored) {
            // 清理失败不影响主流程
        }
    }

    /**
     * 延迟 3 秒后启动安装程序，让当前进程先退出，避免文件占用导致安装失败。
     *
     * <p>msi 走 msiexec；万一只有 jar 附件（没有 msi），就在资源管理器里定位到文件，让用户手动处理。</p>
     */
    public void installAsync(Path installer) throws UpdateException {
        if (!Files.exists(installer)) {
            throw new UpdateException("安装包不存在：" + installer);
        }
        String path = installer.toAbsolutePath().toString().replace("'", "''");
        boolean isMsi = installer.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".msi");
        String script = isMsi
                ? "Start-Sleep -Seconds 3; Start-Process -FilePath 'msiexec.exe' "
                        + "-ArgumentList '/i','" + path + "','/passive','/norestart'"
                : "Start-Sleep -Seconds 3; Start-Process -FilePath 'explorer.exe' "
                        + "-ArgumentList '/select,'" + path + "'";
        try {
            new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive",
                    "-WindowStyle", "Hidden", "-Command", script).start();
        } catch (IOException e) {
            throw new UpdateException("无法启动安装程序：" + e.getMessage(), e);
        }
    }
}
