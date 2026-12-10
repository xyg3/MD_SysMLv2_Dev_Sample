package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * 本地 SysML v2 知识库切片装配引擎 (Grounding Engine)
 */
public class SysmlGroundingEngine {

    public String assembleGroundingKnowledge(String kbRootPath, String userPrompt, List<String> loadedFilesTracker) {
        if (kbRootPath == null || kbRootPath.isBlank()) {
            return "// [KB 状态]: 未指定本地知识库，使用内置基础规则。\n";
        }

        File rootDir = new File(kbRootPath);
        if (!rootDir.exists() || !rootDir.isDirectory()) {
            return "// [KB 状态]: 知识库目录不存在: " + kbRootPath + "\n";
        }

        StringBuilder kbContext = new StringBuilder();
        kbContext.append("======================================================================\n");
        kbContext.append("【本地 SysML v2 规范与黄金知识库 (Grounding Knowledge)】\n");
        kbContext.append("【严格声明】：你的生成必须严格限定在以下参考资料的语法与类型范围内，严禁超纲！\n");
        kbContext.append("======================================================================\n\n");

        // 1. 常驻加载：05_Tool_Constraints, 02_Standard_Lib, 03_3DS_SysMLv2_Customization
        loadDirectoryFiles(new File(rootDir, "05_Tool_Constraints"), kbContext, 5, loadedFilesTracker);
        loadDirectoryFiles(new File(rootDir, "02_Standard_Lib"), kbContext, 3, loadedFilesTracker);
        loadDirectoryFiles(new File(rootDir, "03_3DS_SysMLv2_Customization"), kbContext, 2, loadedFilesTracker);

        // 2. 动态匹配 01_Language_Overview 与 04_Samples
        String lower = userPrompt != null ? userPrompt.toLowerCase() : "";
        List<String> keywords = new ArrayList<>();
        if (lower.contains("端口") || lower.contains("port") || lower.contains("连接") || lower.contains("connect")) {
            keywords.add("port");
            keywords.add("connect");
        }
        if (lower.contains("需求") || lower.contains("requirement") || lower.contains("satisfy") || lower.contains("满足")) {
            keywords.add("requirement");
            keywords.add("satisfy");
        }
        if (lower.contains("流") || lower.contains("flow") || lower.contains("动作") || lower.contains("action")) {
            keywords.add("flow");
            keywords.add("action");
        }

        loadMatchingSysmlFiles(new File(rootDir, "01_Language_Overview"), kbContext, keywords, 2, loadedFilesTracker);
        loadMatchingSysmlFiles(new File(rootDir, "04_Samples"), kbContext, keywords, 2, loadedFilesTracker);

        return kbContext.toString();
    }

    private void loadDirectoryFiles(File dir, StringBuilder sb, int maxFiles, List<String> loadedFilesTracker) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles((d, name) -> name.endsWith(".sysml") || name.endsWith(".txt") || name.endsWith(".md"));
        if (files == null) return;
        int count = 0;
        for (File f : files) {
            if (count >= maxFiles) break;
            appendSingleFile(sb, f, loadedFilesTracker);
            count++;
        }
    }

    private void loadMatchingSysmlFiles(File dir, StringBuilder sb, List<String> keywords, int maxFiles, List<String> loadedFilesTracker) {
        if (!dir.exists() || !dir.isDirectory()) return;
        File[] files = dir.listFiles((d, name) -> name.endsWith(".sysml") || name.endsWith(".txt") || name.endsWith(".md"));
        if (files == null || files.length == 0) return;

        int count = 0;
        for (File f : files) {
            if (count >= maxFiles) break;
            String fname = f.getName().toLowerCase();
            boolean match = keywords.isEmpty();
            for (String k : keywords) {
                if (fname.contains(k)) {
                    match = true;
                    break;
                }
            }
            if (match) {
                appendSingleFile(sb, f, loadedFilesTracker);
                count++;
            }
        }
        if (count == 0 && files.length > 0) {
            appendSingleFile(sb, files[0], loadedFilesTracker);
        }
    }

    private void appendSingleFile(StringBuilder sb, File file, List<String> loadedFilesTracker) {
        try {
            String content = Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
            if (!content.isEmpty()) {
                String displayPath = file.getParentFile().getName() + "/" + file.getName();
                if (loadedFilesTracker != null) {
                    loadedFilesTracker.add(displayPath);
                }
                sb.append("/* --- 参考资料: ").append(displayPath).append(" --- */\n");
                sb.append(content).append("\n\n");
            }
        } catch (IOException ignored) {
        }
    }
}
