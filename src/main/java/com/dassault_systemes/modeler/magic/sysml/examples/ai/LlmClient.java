package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * OpenAI 兼容接口客户端：负责多轮对话请求、编译器自愈修复及响应清洗
 */
public class LlmClient {

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .build();

    /**
     * 发起标准多轮对话请求
     */
    public String chat(String apiUrl, String apiKey, String modelName, List<String[]> messages) throws Exception {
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
        return stripMarkdownFences(extractContentFallback(response.body()));
    }

    /**
     * 触发编译器报错自愈修复请求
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
