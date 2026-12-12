package com.dassault_systemes.modeler.magic.sysml.examples.ai;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地 SysML v2 知识库增量切片装配引擎 (Incremental Grounding Engine)
 * <p>
 * 支持按话题会话记忆已读文件、跳过重复读取、基于关键词相关性打分排序，
 * 并通过字符预算控制单轮增量注入体积，兼顾理解准确度与前缀缓存命中率。
 */
public class SysmlGroundingEngine {

    public static final int DEFAULT_ROUND_CHAR_BUDGET = 16_000;
    public static final int DEFAULT_HEALING_CHAR_BUDGET = 6_000;
    private static final int MAX_SINGLE_FILE_SLICE_CHARS = 4_500;
    private static final int MIN_SLICE_REMAINING_CHARS = 1_500;

    private static final String[] CORE_DIRS = {
            "05_Tool_Constraints",
            "02_Standard_Lib",
            "03_3DS_SysMLv2_Customization"
    };

    private static final String[] DYNAMIC_DIRS = {
            "01_Language_Overview",
            "04_Samples"
    };

    private static final Pattern IDENTIFIER_PATTERN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{2,}");

    private static class ScoredFile {
        final File file;
        final String displayPath;
        final String content;
        final int score;

        ScoredFile(File file, String displayPath, String content, int score) {
            this.file = file;
            this.displayPath = displayPath;
            this.content = content;
            this.score = score;
        }
    }

    /**
     * 兼容旧接口：单次全量装配（不跳过已读文件）
     */
    public String assembleGroundingKnowledge(String kbRootPath, String userPrompt, List<String> loadedFilesTracker) {
        return assembleIncrementalKnowledge(kbRootPath, userPrompt, Collections.emptySet(), DEFAULT_ROUND_CHAR_BUDGET, loadedFilesTracker);
    }

    /**
     * 增量装配本轮所需的未读知识库切片：
     * <ul>
     *     <li>跳过 {@code alreadyLearnedFiles} 中已在本话题读过的文件</li>
     *     <li>首轮优先加载核心规范目录，随后按相关性打分填充动态范例目录直至达到字符预算</li>
     *     <li>后续轮次仅补充与本轮新需求相关的未读文件；若无新增相关文件则返回空串</li>
     * </ul>
     *
     * @param kbRootPath              知识库根目录
     * @param userPrompt              本轮用户需求
     * @param alreadyLearnedFiles     本话题已读过的文件相对路径集合（不会修改此集合）
     * @param charBudget              本轮增量字符预算（<= 0 表示无限制）
     * @param newlyLoadedFilesTracker 输出参数：记录本轮新加载的文件相对路径
     * @return 本轮新增的知识库参考文本；若本轮无需新增则返回空字符串
     */
    public String assembleIncrementalKnowledge(
            String kbRootPath,
            String userPrompt,
            Set<String> alreadyLearnedFiles,
            int charBudget,
            List<String> newlyLoadedFilesTracker
    ) {
        Set<String> learned = alreadyLearnedFiles != null ? alreadyLearnedFiles : Collections.emptySet();
        boolean isFirstRound = learned.isEmpty();

        if (kbRootPath == null || kbRootPath.isBlank()) {
            return isFirstRound ? "// [KB 状态]: 未指定本地知识库，使用内置基础规则。\n" : "";
        }

        File rootDir = new File(kbRootPath);
        if (!rootDir.exists() || !rootDir.isDirectory()) {
            return isFirstRound ? "// [KB 状态]: 知识库目录不存在: " + kbRootPath + "\n" : "";
        }

        int budget = charBudget <= 0 ? Integer.MAX_VALUE : charBudget;
        int usedChars = 0;
        StringBuilder body = new StringBuilder();
        Set<String> selectedThisRound = new HashSet<>();

        // 1. 核心规范目录（仅加载尚未读过的文件；首轮自动完成学习，后续轮次自动跳过）
        for (String coreDirName : CORE_DIRS) {
            File dir = new File(rootDir, coreDirName);
            List<File> files = listSupportedFilesSorted(dir);
            boolean isToolConstraints = "05_Tool_Constraints".equals(coreDirName);

            for (File f : files) {
                String displayPath = toDisplayPath(f);
                if (learned.contains(displayPath) || selectedThisRound.contains(displayPath)) {
                    continue;
                }
                String content = readFileQuietly(f);
                if (content.isEmpty()) continue;

                // 05_Tool_Constraints 为最高优先级工具约束，即使略超预算也优先保留首份
                if (!isToolConstraints && usedChars > 0 && usedChars + content.length() > budget) {
                    continue;
                }
                appendSection(body, displayPath, content);
                usedChars += content.length();
                selectedThisRound.add(displayPath);
                if (newlyLoadedFilesTracker != null) {
                    newlyLoadedFilesTracker.add(displayPath);
                }
            }
        }

        // 2. 动态范例与语法目录（仅从未读文件中按相关性打分排序选取，直到达到字符预算）
        List<String> keywords = extractDomainKeywords(userPrompt);
        List<ScoredFile> candidates = new ArrayList<>();

        for (String dynDirName : DYNAMIC_DIRS) {
            File dir = new File(rootDir, dynDirName);
            for (File f : listSupportedFilesSorted(dir)) {
                String displayPath = toDisplayPath(f);
                if (learned.contains(displayPath) || selectedThisRound.contains(displayPath)) {
                    continue;
                }
                String content = readFileQuietly(f);
                if (content.isEmpty()) continue;

                int score = scoreRelevance(f.getName(), content, keywords);
                candidates.add(new ScoredFile(f, displayPath, content, score));
            }
        }

        // 按相关性降序排列，同分按路径字典序保证稳定性
        candidates.sort((a, b) -> {
            int cmp = Integer.compare(b.score, a.score);
            return cmp != 0 ? cmp : a.displayPath.compareToIgnoreCase(b.displayPath);
        });

        int fallbackCount = 0;
        for (ScoredFile cand : candidates) {
            // 后续轮次仅补充真正命中关键词的新文件；首轮若完全无关键词命中则最多兜底加载 2 个基础范例
            if (cand.score <= 0) {
                if (!isFirstRound || !keywords.isEmpty() || fallbackCount >= 2) {
                    continue;
                }
                fallbackCount++;
            }

            int remaining = budget == Integer.MAX_VALUE ? Integer.MAX_VALUE : (budget - usedChars);
            if (remaining <= 0) break;

            String slice = cand.content;
            if (slice.length() > remaining) {
                if (remaining < MIN_SLICE_REMAINING_CHARS) {
                    continue;
                }
                slice = truncateAtLineBoundary(slice, Math.min(remaining, MAX_SINGLE_FILE_SLICE_CHARS));
            } else if (slice.length() > MAX_SINGLE_FILE_SLICE_CHARS && budget != Integer.MAX_VALUE) {
                // 对超大示例文件（如 5000+ 行的 View Modeling.sysml）截取头部核心范例，避免单文件吃光整轮预算
                slice = truncateAtLineBoundary(slice, MAX_SINGLE_FILE_SLICE_CHARS);
            }

            appendSection(body, cand.displayPath, slice);
            usedChars += slice.length();
            selectedThisRound.add(cand.displayPath);
            if (newlyLoadedFilesTracker != null) {
                newlyLoadedFilesTracker.add(cand.displayPath);
            }
        }

        if (selectedThisRound.isEmpty()) {
            return "";
        }

        StringBuilder header = new StringBuilder();
        header.append("======================================================================\n");
        if (isFirstRound) {
            header.append("【本地 SysML v2 规范与黄金知识库 (Grounding Knowledge)】\n");
            header.append("【严格声明】：你的生成必须严格限定在以下参考资料的语法与类型范围内，严禁超纲！\n");
        } else {
            header.append("【本轮新增补充的 SysML v2 知识库参考资料 (Incremental Grounding)】\n");
            header.append("（注：前序轮次已学习的知识库规范依然有效，以下仅补充此前未读取的新参考文件）\n");
        }
        header.append("======================================================================\n\n");
        header.append(body);
        return header.toString();
    }

    /**
     * 编译器自愈阶段定向补读：结合报错信息关键词，从未读知识库中补充最相关的参考文件
     */
    public String assembleHealingSupplement(
            String kbRootPath,
            String compilerError,
            Set<String> alreadyLearnedFiles,
            int charBudget,
            List<String> newlyLoadedFilesTracker
    ) {
        if (kbRootPath == null || kbRootPath.isBlank() || compilerError == null || compilerError.isBlank()) {
            return "";
        }
        File rootDir = new File(kbRootPath);
        if (!rootDir.exists() || !rootDir.isDirectory()) {
            return "";
        }

        Set<String> learned = alreadyLearnedFiles != null ? alreadyLearnedFiles : Collections.emptySet();
        int budget = charBudget <= 0 ? DEFAULT_HEALING_CHAR_BUDGET : charBudget;

        List<String> keywords = new ArrayList<>(extractDomainKeywords(compilerError));
        Matcher m = IDENTIFIER_PATTERN.matcher(compilerError);
        while (m.find()) {
            String token = m.group().toLowerCase();
            if (!keywords.contains(token) && token.length() >= 3) {
                keywords.add(token);
            }
        }
        if (keywords.isEmpty()) {
            return "";
        }

        List<ScoredFile> candidates = new ArrayList<>();
        List<String> allDirs = new ArrayList<>();
        Collections.addAll(allDirs, CORE_DIRS);
        Collections.addAll(allDirs, DYNAMIC_DIRS);

        for (String dirName : allDirs) {
            File dir = new File(rootDir, dirName);
            for (File f : listSupportedFilesSorted(dir)) {
                String displayPath = toDisplayPath(f);
                if (learned.contains(displayPath)) continue;

                String content = readFileQuietly(f);
                if (content.isEmpty()) continue;

                int score = scoreRelevance(f.getName(), content, keywords);
                if (score > 0) {
                    candidates.add(new ScoredFile(f, displayPath, content, score));
                }
            }
        }

        if (candidates.isEmpty()) {
            return "";
        }

        candidates.sort((a, b) -> {
            int cmp = Integer.compare(b.score, a.score);
            return cmp != 0 ? cmp : a.displayPath.compareToIgnoreCase(b.displayPath);
        });

        StringBuilder body = new StringBuilder();
        int usedChars = 0;
        int addedCount = 0;

        for (ScoredFile cand : candidates) {
            if (addedCount >= 3) break;
            if (usedChars > 0 && usedChars + cand.content.length() > budget) continue;

            appendSection(body, cand.displayPath, cand.content);
            usedChars += cand.content.length();
            addedCount++;
            if (newlyLoadedFilesTracker != null) {
                newlyLoadedFilesTracker.add(cand.displayPath);
            }
        }

        if (addedCount == 0) {
            return "";
        }
        return "【针对本次编译报错定向补充的未读知识库参考】：\n" + body;
    }

    private List<String> extractDomainKeywords(String text) {
        List<String> keywords = new ArrayList<>();
        if (text == null || text.isBlank()) return keywords;
        String lower = text.toLowerCase();

        if (containsAny(lower, "端口", "接口", "连接", "连线", "port", "connect", "interface", "bind", "conjugat")) {
            addAllUnique(keywords, "port", "connect", "interface", "binding");
        }
        if (containsAny(lower, "需求", "满足", "追溯", "约束", "验证", "requirement", "satisfy", "constraint", "verify", "verification", "assert")) {
            addAllUnique(keywords, "requirement", "satisfy", "constraint", "verification");
        }
        if (containsAny(lower, "流", "动作", "行为", "流程", "活动", "flow", "action", "perform", "succession", "stream")) {
            addAllUnique(keywords, "flow", "action", "perform", "succession");
        }
        if (containsAny(lower, "状态", "状态机", "迁移", "切换", "模式", "state", "transition", "mode", "entry", "exit")) {
            addAllUnique(keywords, "state", "transition", "behavior");
        }
        if (containsAny(lower, "分配", "映射", "allocate", "allocation")) {
            addAllUnique(keywords, "allocation", "allocate");
        }
        if (containsAny(lower, "物料", "信号", "消息", "数据", "item", "signal")) {
            addAllUnique(keywords, "item", "flow");
        }
        if (containsAny(lower, "用例", "场景", "use case", "usecase", "actor")) {
            addAllUnique(keywords, "usecase", "use_case", "case");
        }
        if (containsAny(lower, "计算", "公式", "分析", "calc", "analysis", "expression")) {
            addAllUnique(keywords, "calc", "analysis", "constraint");
        }
        if (containsAny(lower, "单位", "量纲", "温度", "功率", "电压", "电流", "质量", "si", "isq", "unit", "scalar")) {
            addAllUnique(keywords, "scalar", "isq", "si", "unit", "attribute");
        }
        if (containsAny(lower, "部件", "子系统", "架构", "结构", "组件", "part", "subsystem", "component", "structure")) {
            addAllUnique(keywords, "part", "structure", "definition");
        }
        if (containsAny(lower, "视图", "图", "图表", "框图", "画图", "布局", "坐标", "view", "diagram", "expose", "render", "diagraminterchange", "nodeview")) {
            addAllUnique(keywords, "view", "diagram", "render", "expose", "standardviewdefinitions");
        }
        return keywords;
    }

    private int scoreRelevance(String fileName, String content, List<String> keywords) {
        if (keywords.isEmpty()) return 0;
        String lowerName = fileName.toLowerCase();
        String head = content.length() > 1500 ? content.substring(0, 1500).toLowerCase() : content.toLowerCase();

        int score = 0;
        for (String kw : keywords) {
            if (lowerName.contains(kw)) {
                score += 10;
            }
            if (head.contains(kw)) {
                score += 3;
            }
        }
        return score;
    }

    private static boolean containsAny(String text, String... needles) {
        for (String n : needles) {
            if (text.contains(n)) return true;
        }
        return false;
    }

    private static void addAllUnique(List<String> target, String... items) {
        for (String item : items) {
            if (!target.contains(item)) {
                target.add(item);
            }
        }
    }

    private List<File> listSupportedFilesSorted(File dir) {
        if (!dir.exists() || !dir.isDirectory()) return Collections.emptyList();
        File[] files = dir.listFiles((d, name) -> {
            String lower = name.toLowerCase();
            return lower.endsWith(".sysml") || lower.endsWith(".txt") || lower.endsWith(".md");
        });
        if (files == null || files.length == 0) return Collections.emptyList();
        Arrays.sort(files, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        return Arrays.asList(files);
    }

    private static String toDisplayPath(File file) {
        File parent = file.getParentFile();
        return (parent != null ? parent.getName() + "/" : "") + file.getName();
    }

    private static String readFileQuietly(File file) {
        try {
            return Files.readString(file.toPath(), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            return "";
        }
    }

    private static String truncateAtLineBoundary(String content, int maxChars) {
        if (content.length() <= maxChars) return content;
        int cut = content.lastIndexOf('\n', maxChars);
        if (cut < maxChars / 2) {
            cut = maxChars;
        }
        return content.substring(0, cut).trim() + "\n/* ... (文件较长，已截取前部核心范例) ... */";
    }

    private static void appendSection(StringBuilder sb, String displayPath, String content) {
        sb.append("/* --- 参考资料: ").append(displayPath).append(" --- */\n");
        sb.append(content).append("\n\n");
    }
}
