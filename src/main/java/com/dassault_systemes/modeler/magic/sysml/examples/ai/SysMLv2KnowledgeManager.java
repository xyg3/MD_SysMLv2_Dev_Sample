package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

/**
 * 专用于读取、解析与动态装配 sysmlv2_kb 知识库的管理器
 */
public class SysMLv2KnowledgeManager {

    /**
     * 依据用户 Prompt，针对性装配知识库切片（严格约束在已给定的知识范围内）
     *
     * @param kbRootPath sysmlv2_kb 根目录绝对路径
     * @param userPrompt 用户在面板中输入的自然语言需求
     * @return 格式化后的知识库参考文本
     */
    public static String assembleGroundingKnowledge(String kbRootPath, String userPrompt) {
        if (kbRootPath == null || kbRootPath.isBlank()) {
            return "// [KB 提示]: 未配置本地知识库路径，使用基础内置规范。\n";
        }

        File rootDir = new File(kbRootPath);
        if (!rootDir.exists() || !rootDir.isDirectory()) {
            return "// [KB 警告]: 指定的知识库路径不存在或不是目录: " + kbRootPath + "\n";
        }

        StringBuilder kbContext = new StringBuilder();
        kbContext.append("======================================================================\n");
        kbContext.append("【本地 SysML v2 规范与黄金知识库 (Grounding Knowledge)】\n");
        kbContext.append("【严格声明】：你的生成必须严格限定在以下知识库的语法与类型范围内，严禁超纲！\n");
        kbContext.append("======================================================================\n\n");

        // 1. 必选加载：05_Tool_Constraints (工具约束) & 02_Standard_Lib (标准库引用)
        loadDirectoryFiles(new File(rootDir, "05_Tool_Constraints"), kbContext, Integer.MAX_VALUE);
        loadDirectoryFiles(new File(rootDir, "02_Standard_Lib"), kbContext, 3); // 取前3个核心标准库切片

        // 2. 加载 03_3DS_SysMLv2_Customization (达索定制扩展规则)
        loadDirectoryFiles(new File(rootDir, "03_3DS_SysMLv2_Customization"), kbContext, 2);

        // 3. 根据 Prompt 意图动态筛选 01_Language_Overview & 04_Samples
        String lowerPrompt = userPrompt.toLowerCase();
        List<String> keywords = extractKeywords(lowerPrompt);

        // 检索匹配的语法概览与示例
        loadMatchingSysmlFiles(new File(rootDir, "01_Language_Overview"), kbContext, keywords, 3);
        loadMatchingSysmlFiles(new File(rootDir, "04_Samples"), kbContext, keywords, 2);

        return kbContext.toString();
    }

    private static List<String> extractKeywords(String prompt) {
        List<String> kw = new ArrayList<>();
        if (prompt.contains("端口") || prompt.contains("port") || prompt.contains("连接") || prompt.contains("connect")) {
            kw.add("port");
            kw.add("connect");
            kw.add("interface");
        }
        if (prompt.contains("需求") || prompt.contains("requirement") || prompt.contains("satisfy") || prompt.contains("满足")) {
            kw.add("requirement");
            kw.add("satisfy");
            kw.add("constraint");
        }
        if (prompt.contains("动作") || prompt.contains("行为") || prompt.contains("action") || prompt.contains("flow") || prompt.contains("流")) {
            kw.add("action");
            kw.add("flow");
            kw.add("perform");
        }
        if (prompt.contains("状态") || prompt.contains("state") || prompt.contains("transition")) {
            kw.add("state");
            kw.add("transition");
        }
        return kw;
    }

    private static void loadDirectoryFiles(File dir, StringBuilder sb, int maxFiles) {
        if (!dir.exists() || !dir.isDirectory()) return;

        File[] files = dir.listFiles((d, name) -> name.endsWith(".sysml") || name.endsWith(".txt") || name.endsWith(".md"));
        if (files == null) return;

        int count = 0;
        for (File f : files) {
            if (count >= maxFiles) break;
            appendSingleFile(sb, f);
            count++;
        }
    }

    private static void loadMatchingSysmlFiles(File dir, StringBuilder sb, List<String> keywords, int maxFiles) {
        if (!dir.exists() || !dir.isDirectory()) return;

        File[] files = dir.listFiles((d, name) -> name.endsWith(".sysml") || name.endsWith(".txt") || name.endsWith(".md"));
        if (files == null) return;

        int count = 0;
        // 先匹配文件名或内容包含关键字的
        for (File f : files) {
            if (count >= maxFiles) break;
            String fname = f.getName().toLowerCase();
            boolean match = keywords.isEmpty(); // 如果没明确关键字，默认加载前几个通用范例
            for (String k : keywords) {
                if (fname.contains(k)) {
                    match = true;
                    break;
                }
            }
            if (match) {
                appendSingleFile(sb, f);
                count++;
            }
        }

        // 如果没有命中关键词，兜底加载该目录下第 1 个样本
        if (count == 0 && files.length > 0) {
            appendSingleFile(sb, files[0]);
        }
    }

    private static void appendSingleFile(StringBuilder sb, File file) {
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
            if (!content.isEmpty()) {
                sb.append("/* --- 参考资料 [").append(file.getParentFile().getName()).append("/").append(file.getName()).append("] --- */\n");
                sb.append(content).append("\n\n");
            }
        } catch (IOException ignored) {}
    }
}
