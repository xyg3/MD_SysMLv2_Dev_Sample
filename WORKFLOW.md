# 日常代码维护与每日推送工作流 (WORKFLOW)

本文档定义了 `SysMLv2ExamplePlugin`（CATIA Magic SysML v2 AI 建模插件）的日常开发、代码清理、编译部署与 Git 版本推送标准流程。

---

## 一、前置配置与安全红线

1. **Git 代理配置**
   - 当前仓库已在本地 `.git/config` 中配置公司代理（切勿将真实代理地址明文写入仓库文档），避免 GitHub 推送连接重置：
     ```powershell
     git config http.proxy http://<代理IP>:<端口>
     git config https.proxy http://<代理IP>:<端口>
     ```
2. **文件删除铁律**
   - 任何文件或目录删除前，**必须先列出清单并经人工确认**。
   - **永远只删除到 Windows 系统回收站**（严禁 `rm` / `Remove-Item` 永久删除）。
   - PowerShell 移入回收站标准方式：
     ```powershell
     Add-Type -AssemblyName Microsoft.VisualBasic
     # 删除文件到回收站
     [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteFile($filePath, 'OnlyErrorDialogs', 'SendToRecycleBin')
     # 删除目录到回收站
     [Microsoft.VisualBasic.FileIO.FileSystem]::DeleteDirectory($dirPath, 'OnlyErrorDialogs', 'SendToRecycleBin')
     ```
3. **Git 操作确认边界（强制）**
   - **本地操作免确认**：仅在本地仓库生效的操作（如 `git add`、`git commit`、`git tag`）可直接执行，无需等待人工确认。
   - **远程推送必确认**：任何向远程 GitHub 仓库写入的操作（如 `git push`、`git push origin main --follow-tags`）**必须先经人工明确确认**后方可执行。
4. **验证分工**
   - 编译打包与插件部署可通过 Gradle 命令行自动完成。
   - 启动 CATIA Magic (`msosa.exe`) 或 IntelliJ IDEA 的可视化验证由人工手动操作并确认。

---

## 二、标准维护与每日推送步骤

### 阶段 1：重大改动/清理前打备份 Tag（重构或清理前必做，日常小改动可选）

在进行代码清理、结构重构或较大改动前，先在远程仓库留存可回滚快照：

1. 检查工作区是否干净：
   ```powershell
   git status
   ```
2. 创建变更前备份标签（命名规范：`v<主>.<次>-pre-<主题>-YYYYMMDD`，例如 `v1.1-pre-cleanup-20261211`）：
   ```powershell
   git tag -a v<版本>-pre-<主题>-YYYYMMDD -m "<变更前备份说明>"
   ```
3. **经人工确认后**，推送分支与标签到 GitHub：
   ```powershell
   git push origin main --follow-tags
   ```

---

### 阶段 2：代码开发 / 清理维护

- 执行日常功能开发、Bug 修复或代码清理。
- 如涉及删除旧文件/目录，严格按 **列出清单 → 人工确认 → 移入系统回收站** 执行。

---

### 阶段 3：编译打包、插件部署与人工验证

1. 执行 Gradle 一键编译打包并部署至目标 CATIA Magic 插件目录（目标版本在 `gradle.properties` 的 `targetVersion` 中配置）：
   ```powershell
   .\gradlew.bat clean deployPlugin
   ```
   确认终端输出 `BUILD SUCCESSFUL`，且插件已部署到：
   `D:\Program Files\Magic Systems of Systems Architect 26R2\plugins\com.dassault_systemes.SysMLv2ExamplePlugin`

2. **人工确认门禁**：
   - 手动启动 CATIA Magic (`D:\Program Files\Magic Systems of Systems Architect 26R2\bin\msosa.exe`)，或在 IntelliJ IDEA 中运行 Gradle 任务 `runMagicDraw`。
   - 实测 AI 建模插件功能正常、无异常报错后，确认进入下一阶段。

---

### 阶段 4：每日提交、打 Tag 并推送到 GitHub

1. 核对所有变更文件：
   ```powershell
   git status --short
   ```
2. 暂存并提交变更（本地操作，无需人工确认）：
   ```powershell
   git add -A
   git commit -m "<简明中文说明本次开发/维护内容>"
   ```
3. 创建版本/每日快照标签（本地操作，无需人工确认；命名规范：`v<主>.<次>-<主题>-YYYYMMDD` 或 `v<主>.<次>-YYYYMMDD`，例如 `v1.2-ai-only-20261211`）：
   ```powershell
   git tag -a v<版本>-YYYYMMDD -m "<本次发布或每日快照说明>"
   ```
4. **经人工确认后**，推送代码与标签到远程仓库：
   ```powershell
   git push origin main --follow-tags
   ```

---

## 三、Tag 命名参考

| 场景 | 格式 | 示例 |
| :--- | :--- | :--- |
| 重大清理/重构前备份 | `v<主>.<次>-pre-<主题>-YYYYMMDD` | `v1.1-pre-cleanup-20261211` |
| 阶段性功能/重构完成 | `v<主>.<次>-<主题>-YYYYMMDD` | `v1.2-ai-only-20261211` |
| 每日开发快照 | `v<主>.<次>-YYYYMMDD` | `v1.0-20261210` |
