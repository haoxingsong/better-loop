package com.betterloop.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
        if (asset.browserUrl().isBlank()) {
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

        HttpRequest request = HttpRequest.newBuilder(URI.create(asset.browserUrl()))
                .timeout(Duration.ofMinutes(10))
                .header("Accept", "application/octet-stream")
                .header("User-Agent", "BetterLoop-Updater")
                .GET()
                .build();
        try {
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) {
                throw new UpdateException("下载失败（HTTP " + response.statusCode() + "）");
            }
            long total = response.headers().firstValueAsLong("Content-Length").orElse(asset.size());
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            try (InputStream in = response.body(); OutputStream out = Files.newOutputStream(temp)) {
                byte[] buffer = new byte[64 * 1024];
                long read = 0;
                int len;
                int lastPercent = -1;
                while ((len = in.read(buffer)) > 0) {
                    out.write(buffer, 0, len);
                    sha256.update(buffer, 0, len);
                    read += len;
                    if (total > 0) {
                        int percent = (int) Math.min(100, read * 100 / total);
                        if (percent != lastPercent) {
                            lastPercent = percent;
                            progress.accept(percent);
                        }
                    }
                }
            }
            if (!asset.digest().isBlank()) {
                String actual = "sha256:" + HexFormat.of().formatHex(sha256.digest());
                if (!actual.equalsIgnoreCase(asset.digest())) {
                    Files.deleteIfExists(temp);
                    throw new UpdateException("安装包校验失败，可能下载不完整，请重试");
                }
            }
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            progress.accept(100);
            return target;
        } catch (UpdateException e) {
            throw e;
        } catch (IOException e) {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // 清理失败不影响主流程
            }
            throw new UpdateException("下载失败：" + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new UpdateException("下载被中断", e);
        } catch (Exception e) {
            throw new UpdateException("下载失败：" + e.getMessage(), e);
        }
    }

    /**
     * 延迟 3 秒后启动 MSI，让当前进程先退出，避免文件占用导致安装失败。
     */
    public void installAsync(Path msi) throws UpdateException {
        if (!Files.exists(msi)) {
            throw new UpdateException("安装包不存在：" + msi);
        }
        String path = msi.toAbsolutePath().toString().replace("'", "''");
        String script = "Start-Sleep -Seconds 3; Start-Process -FilePath 'msiexec.exe' "
                + "-ArgumentList '/i','" + path + "','/passive','/norestart'";
        try {
            new ProcessBuilder("powershell", "-NoProfile", "-NonInteractive",
                    "-WindowStyle", "Hidden", "-Command", script).start();
        } catch (IOException e) {
            throw new UpdateException("无法启动安装程序：" + e.getMessage(), e);
        }
    }
}
