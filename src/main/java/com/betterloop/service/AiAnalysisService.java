package com.betterloop.service;

import com.betterloop.model.Entry;
import com.betterloop.model.ImprovementCheck;
import com.betterloop.model.Settings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 可选的 AI 深度分析：调用 OpenAI 兼容的 /chat/completions 接口。
 * 只使用 JDK 自带的 HttpClient，失败时抛出带友好文案的 AiException。
 */
public class AiAnalysisService {

    private static final String SYSTEM_PROMPT = """
            你是一位务实的自我反思教练。用户每天记录「做得好 / 做得差 / 明日改进」，并确认前一天改进项的落实结果。
            请基于给定的记录与统计，输出结构化的中文分析，层级清晰、语气平和，不灌鸡汤，不重复罗列数据。
            分析包含三部分：
            1. 反复出现的问题：指出背后的共同原因（例如时间安排、环境诱因、精力管理），而不是只复述现象；
            2. 做得好的模式：总结哪些做法在稳定地带来正反馈，说明可以如何复用；
            3. 具体改进建议：3-5 条，每条都能在一天内执行，写清触发条件与判断标准。
            最后给出一句不超过 40 字的本周提醒。总长度控制在 600 字以内。
            """;

    private final HttpClient client;
    private final ObjectMapper mapper = new ObjectMapper();

    public AiAnalysisService() {
        this.client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();
    }

    public static class AiException extends Exception {
        public AiException(String message) {
            super(message);
        }
    }

    public String testConnection(Settings settings) throws AiException {
        return chat(settings, "你是一个连接测试助手。", "请只回复四个字：连接成功", 30);
    }

    public String analyze(Settings settings, StatsService.Stats stats, List<Entry> entries,
                          Map<Long, ImprovementCheck> checks) throws AiException {
        String prompt = buildPrompt(stats, entries, checks);
        return chat(settings, SYSTEM_PROMPT, prompt, 90);
    }

    /**
     * 把统计与记录拼成提示词，超长内容会被截断，避免请求体过大。
     */
    public String buildPrompt(StatsService.Stats stats, List<Entry> entries, Map<Long, ImprovementCheck> checks) {
        StringBuilder sb = new StringBuilder();
        sb.append("【统计概览】\n");
        sb.append("时间范围：").append(stats.from()).append(" ~ ").append(stats.to()).append('\n');
        sb.append("记录总数：").append(stats.total())
                .append("（做得好 ").append(stats.goodCount())
                .append(" / 做得差 ").append(stats.badCount())
                .append(" / 改进 ").append(stats.improveCount()).append("）\n");
        sb.append("改进确认：已确认 ").append(stats.confirmedCount())
                .append(" 项（成功 ").append(stats.successCount())
                .append("、部分成功 ").append(stats.partialCount())
                .append("、失败 ").append(stats.failedCount())
                .append("），待确认 ").append(stats.pendingCount()).append(" 项，成功率 ")
                .append(Math.round(stats.successRate() * 100)).append("%\n");
        sb.append("做得好的标签：").append(tagLine(stats.goodTags())).append('\n');
        sb.append("经常做得差的标签：").append(tagLine(stats.badTags())).append('\n');
        sb.append("需要改进的标签：").append(tagLine(stats.improveTags())).append('\n');
        if (!stats.highFrequencyBadTags().isEmpty()) {
            sb.append("高频问题标签：").append(String.join("、", stats.highFrequencyBadTags())).append('\n');
        }
        if (!stats.stubborn().isEmpty()) {
            sb.append("顽固问题：").append(stats.stubborn().stream()
                    .map(s -> s.content() + "（" + s.reason() + "）")
                    .collect(Collectors.joining("；"))).append('\n');
        }
        sb.append('\n');

        sb.append("【每日记录】\n");
        List<Entry> limited = entries.stream()
                .sorted((a, b) -> a.date().equals(b.date()) ? 0 : (a.date().isBefore(b.date()) ? -1 : 1))
                .limit(300)
                .toList();
        LocalDate currentDay = null;
        for (Entry entry : limited) {
            if (!entry.date().equals(currentDay)) {
                currentDay = entry.date();
                sb.append('\n').append(currentDay).append('\n');
            }
            sb.append("- ").append(entry.type().label()).append('：').append(shorten(entry.content()));
            if (!entry.tags().isEmpty()) {
                sb.append("（").append(String.join("、", entry.tags())).append("）");
            }
            ImprovementCheck check = checks.get(entry.id());
            if (check != null) {
                sb.append(" → ").append(check.result().label());
                if (!check.note().isBlank()) {
                    sb.append("（备注：").append(shorten(check.note())).append("）");
                }
            }
            sb.append('\n');
        }
        sb.append("\n请按系统指令输出三部分分析与一句提醒。");
        return sb.toString();
    }

    private String tagLine(List<StatsService.TagCount> counts) {
        if (counts.isEmpty()) {
            return "无";
        }
        return counts.stream().limit(8)
                .map(c -> c.tag() + " " + c.count() + " 次")
                .collect(Collectors.joining("、"));
    }

    private String shorten(String text) {
        String trimmed = text == null ? "" : text.replaceAll("\\s+", " ").trim();
        return trimmed.length() <= 120 ? trimmed : trimmed.substring(0, 120) + "…";
    }

    private String chat(Settings settings, String systemPrompt, String userPrompt, int timeoutSeconds)
            throws AiException {
        if (!settings.aiEnabled()) {
            throw new AiException("AI 分析还没有启用，请先到「设置」页打开开关");
        }
        if (settings.apiKey().isBlank()) {
            throw new AiException("还没有填写 API Key，请到「设置」页填写后再试");
        }
        String endpoint = endpoint(settings.baseUrl());

        ObjectNode body = mapper.createObjectNode();
        body.put("model", settings.model());
        body.put("temperature", 0.7);
        body.put("stream", false);
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", systemPrompt);
        messages.addObject().put("role", "user").put("content", userPrompt);

        HttpRequest request;
        try {
            request = HttpRequest.newBuilder(URI.create(endpoint))
                    .timeout(Duration.ofSeconds(timeoutSeconds))
                    .header("Content-Type", "application/json; charset=utf-8")
                    .header("Authorization", "Bearer " + settings.apiKey())
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body), StandardCharsets.UTF_8))
                    .build();
        } catch (IllegalArgumentException e) {
            throw new AiException("Base URL 格式不正确：" + settings.baseUrl());
        } catch (IOException e) {
            throw new AiException("请求内容构建失败：" + e.getMessage());
        }

        HttpResponse<String> response;
        try {
            response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (java.net.http.HttpConnectTimeoutException e) {
            throw new AiException("连接超时，请检查网络或 Base URL 是否可访问");
        } catch (java.net.http.HttpTimeoutException e) {
            throw new AiException("接口响应超时，稍后再试或换一个更快的模型");
        } catch (IOException e) {
            throw new AiException("网络请求失败：" + e.getMessage() + "（检查网络、代理或 Base URL）");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new AiException("分析被中断");
        }

        int status = response.statusCode();
        String responseBody = response.body() == null ? "" : response.body();
        if (status == 200) {
            return extractContent(responseBody);
        }
        throw new AiException(describeStatus(status, responseBody));
    }

    private String extractContent(String responseBody) throws AiException {
        try {
            JsonNode root = mapper.readTree(responseBody);
            JsonNode choices = root.path("choices");
            if (choices.isArray() && !choices.isEmpty()) {
                JsonNode content = choices.get(0).path("message").path("content");
                if (!content.isMissingNode() && !content.asText().isBlank()) {
                    return content.asText().trim();
                }
            }
            String message = root.path("error").path("message").asText("");
            throw new AiException("接口返回内容无法解析" + (message.isBlank() ? "" : "：" + message));
        } catch (IOException e) {
            throw new AiException("接口返回的不是合法 JSON，请确认 Base URL 指向 OpenAI 兼容接口");
        }
    }

    private String describeStatus(int status, String body) {
        String detail = body.length() > 200 ? body.substring(0, 200) + "…" : body;
        return switch (status) {
            case 401, 403 -> "API Key 无效或没有权限（HTTP " + status + "）";
            case 404 -> "接口地址不正确，请检查 Base URL（HTTP 404）";
            case 429 -> "请求过于频繁或额度不足，稍后再试（HTTP 429）";
            case 500, 502, 503, 504 -> "模型服务暂时不可用（HTTP " + status + "），稍后再试";
            default -> "接口返回错误（HTTP " + status + "）：" + detail;
        };
    }

    /**
     * 兼容常见写法：https://api.deepseek.com/v1、https://xxx/v1/chat/completions。
     */
    static String endpoint(String baseUrl) {
        String base = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (base.isEmpty()) {
            return Settings.DEFAULT_BASE_URL + "/chat/completions";
        }
        if (base.endsWith("/chat/completions")) {
            return base;
        }
        if (base.matches(".*/v\\d+$")) {
            return base + "/chat/completions";
        }
        return base + "/v1/chat/completions";
    }
}
