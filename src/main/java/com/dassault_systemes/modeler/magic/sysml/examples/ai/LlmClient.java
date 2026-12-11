package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OpenAI 兼容接口客户端：负责多轮对话请求、前缀缓存友好的编译器自愈修复、响应清洗与 Token/缓存统计解析
 */
public class LlmClient {

    private static final Pattern PROMPT_TOKENS_PATTERN = Pattern.compile("\"prompt_tokens\"\\s*:\\s*(\\d+)");
    private static final Pattern COMPLETION_TOKENS_PATTERN = Pattern.compile("\"completion_tokens\"\\s*:\\s*(\\d+)");
    private static final Pattern TOTAL_TOKENS_PATTERN = Pattern.compile("\"total_tokens\"\\s*:\\s*(\\d+)");
    private static final Pattern CACHE_HIT_PATTERN = Pattern.compile("\"prompt_cache_hit_tokens\"\\s*:\\s*(\\d+)");
    private static final Pattern CACHED_TOKENS_PATTERN = Pattern.compile("\"cached_tokens\"\\s*:\\s*(\\d+)");
    private static final Pattern CACHE_MISS_PATTERN = Pattern.compile("\"prompt_cache_miss_tokens\"\\s*:\\s*(\\d+)");

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /**
     * 单次调用结果（包含清洗后的内容与 Token / 前缀缓存命中统计）
     */
    public static class ChatResult {
        public final String content;
        public final int promptTokens;
        public final int completionTokens;
        public final int totalTokens;
        public final int cacheHitTokens;
        public final int cacheMissTokens;

        public ChatResult(String content, int promptTokens, int completionTokens, int totalTokens, int cacheHitTokens, int cacheMissTokens) {
            this.content = content;
            this.promptTokens = promptTokens;
            this.completionTokens = completionTokens;
            this.totalTokens = totalTokens;
            this.cacheHitTokens = cacheHitTokens;
            this.cacheMissTokens = cacheMissTokens;
        }

        public boolean hasUsage() {
            return promptTokens > 0 || completionTokens > 0 || totalTokens > 0;
        }

        public double getCacheHitRatePercent() {
            if (promptTokens <= 0) return 0.0;
            return (cacheHitTokens * 100.0) / promptTokens;
        }

        public String formatCompactSummary() {
            if (!hasUsage()) return "Token 统计不可用";
            if (cacheHitTokens > 0 || cacheMissTokens > 0) {
                return String.format("输入 %d (缓存命中 %d / %.0f%%) | 输出 %d",
                        promptTokens, cacheHitTokens, getCacheHitRatePercent(), completionTokens);
            }
            return String.format("输入 %d | 输出 %d | 总计 %d", promptTokens, completionTokens, totalTokens);
        }
    }

    /**
     * 发起标准多轮对话请求（仅返回清洗后的文本）
     */
    public String chat(String apiUrl, String apiKey, String modelName, List<String[]> messages) throws Exception {
        return chatWithUsage(apiUrl, apiKey, modelName, messages).content;
    }

    /**
     * 发起标准多轮对话请求，同时返回 Token 与 Context Cache 命中统计
     */
    public ChatResult chatWithUsage(String apiUrl, String apiKey, String modelName, List<String[]> messages) throws Exception {
        StringBuilder msgJson = new StringBuilder("[");
        for (int i = 0; i < messages.size(); i++) {
            if (i > 0) msgJson.append(",");
            String[] msg = messages.get(i);
            String role = msg[0];
            String content = msg[1];
            msgJson.append("{\"role\":\"").append(escapeJson(role)).append("\",")
                    .append("\"content\":\"").append(escapeJson(content)).append("\"}");
        }
        msgJson.append("]");

        String body = "{"
                + "\"model\":\"" + escapeJson(modelName) + "\","
                + "\"temperature\":0.0,"
                + "\"messages\":" + msgJson
                + "}";

        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                .uri(URI.create(apiUrl))
                .timeout(Duration.ofSeconds(90))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));

        if (apiKey != null && !apiKey.isEmpty()) {
            reqBuilder.header("Authorization", "Bearer " + apiKey);
        }

        HttpResponse<String> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 400) {
            throw new RuntimeException("HTTP " + response.statusCode() + ": " + response.body());
        }

        String rawBody = response.body();
        String content = stripMarkdownFences(extractContentFallback(rawBody));
        int promptTokens = extractInt(PROMPT_TOKENS_PATTERN, rawBody);
        int completionTokens = extractInt(COMPLETION_TOKENS_PATTERN, rawBody);
        int totalTokens = extractInt(TOTAL_TOKENS_PATTERN, rawBody);
        int cacheHit = extractInt(CACHE_HIT_PATTERN, rawBody);
        if (cacheHit < 0) {
            cacheHit = extractInt(CACHED_TOKENS_PATTERN, rawBody);
        }
        int cacheMiss = extractInt(CACHE_MISS_PATTERN, rawBody);

        return new ChatResult(
                content,
                Math.max(0, promptTokens),
                Math.max(0, completionTokens),
                Math.max(0, totalTokens),
                Math.max(0, cacheHit),
                Math.max(0, cacheMiss)
        );
    }

    /**
     * 前缀缓存友好的自愈修复：在原有完整对话 messages 末尾追加报错反馈与定向补读知识库，
     * 完整保留前序 system + 知识库 + 历史对话前缀，最大化命中 DeepSeek Context Caching。
     */
    public ChatResult healWithHistory(
            String apiUrl,
            String apiKey,
            String modelName,
            List<String[]> baseMessages,
            String faultyCode,
            String compilerError,
            String healingKbSupplement
    ) throws Exception {
        List<String[]> healMessages = new ArrayList<>(baseMessages);
        healMessages.add(new String[]{"assistant", faultyCode});

        StringBuilder feedback = new StringBuilder();
        feedback.append("【CATIA Magic 编译器预检报错】：\n").append(compilerError).append("\n\n");
        if (healingKbSupplement != null && !healingKbSupplement.isBlank()) {
            feedback.append(healingKbSupplement).append("\n");
        }
        feedback.append("请严格结合前序已学习的 SysML v2 知识库规范与上述报错，精准修复未解析类型、端口连接或语法错误。\n")
                .append("要求：严禁输出 package 声明头和最外层大括号；仅输出修复后的完整纯 SysML v2 包内代码，禁止输出任何解释。");

        healMessages.add(new String[]{"user", feedback.toString()});
        return chatWithUsage(apiUrl, apiKey, modelName, healMessages);
    }

    /**
     * 兼容旧接口：独立自愈请求
     */
    public String heal(String apiUrl, String apiKey, String modelName,
                       String groundingKnowledge, String faultyCode, String compilerError) throws Exception {
        String systemPrompt = "你是 CATIA Magic SysML v2 编译器自愈专家。"
                + "你此前生成的代码在 CATIA Magic 解析器中报错。\n"
                + "请结合报错信息与知识库范例，依据 OMG SysML v2 规范精准修复未解析类型、拓扑端口或语法缺失。\n"
                + "【关键约束】：\n"
                + "1. 严禁输出 package 声明头和最外层大括号，直接输出包内元素定义；\n"
                + "2. 标量属性只能使用 Real、Integer、Boolean、String 等标准基础类型；\n"
                + "3. 仅输出纯 SysML v2 代码，禁止输出解释。";

        String userContent = groundingKnowledge + "\n"
                + "【存在编译错误的代码】：\n" + faultyCode + "\n\n"
                + "【CATIA Magic 编译器返回的报错】：\n" + compilerError + "\n\n"
                + "请输出修复后的完整正确代码：";

        List<String[]> messages = new ArrayList<>();
        messages.add(new String[]{"system", systemPrompt});
        messages.add(new String[]{"user", userContent});
        return chat(apiUrl, apiKey, modelName, messages);
    }

    public static String stripMarkdownFences(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }

    private static int extractInt(Pattern pattern, String text) {
        if (text == null) return -1;
        Matcher m = pattern.matcher(text);
        if (m.find()) {
            try {
                return Integer.parseInt(m.group(1));
            } catch (NumberFormatException ignored) {
            }
        }
        return -1;
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "");
    }

    private static String extractContentFallback(String json) {
        int idx = json.indexOf("\"content\":\"");
        if (idx < 0) return json;
        int start = idx + 11;
        StringBuilder sb = new StringBuilder();
        for (int i = start; i < json.length(); i++) {
            char c = json.charAt(i);
            if (c == '\\' && i + 1 < json.length()) {
                char next = json.charAt(++i);
                if (next == 'n') sb.append('\n');
                else if (next == 't') sb.append('\t');
                else sb.append(next);
            } else if (c == '"') {
                break;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }
}
