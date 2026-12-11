---
description: SysMLv2ExamplePlugin 项目维护规范、安全删除铁律与每日 Git 推送流程
---

# 项目维护与 Git 推送规则

本工程为 CATIA Magic (MagicDraw) SysML v2 AI 建模助手插件，使用 Gradle 构建并关联 GitHub 仓库。所有对话中必须严格遵守以下规则（完整流程见 `WORKFLOW.md`）：

## 1. 安全删除铁律（强制）
- **删除前必须人工确认**：任何文件或目录删除前，必须先列出完整路径清单并等待用户明确确认。
- **永远只移入 Windows 系统回收站**：严禁使用 `rm`、`del`、`Remove-Item` 等永久删除命令；必须使用 PowerShell 的 `Microsoft.VisualBasic.FileIO.FileSystem`（`DeleteFile` / `DeleteDirectory` + `RecycleOption.SendToRecycleBin`）移至系统回收站。

## 2. 编译、部署与验证门禁
- 使用 Gradle 执行编译与插件部署：
  ```powershell
  .\gradlew.bat clean deployPlugin
  ```
- 代理终端无法向用户桌面弹出 GUI 窗口，无需强行启动 IntelliJ IDEA 或 `msosa.exe`；部署完成后**暂停并等待用户手动启动 CATIA Magic 验证通过并回复确认**，再执行提交与推送。

## 3. Git 维护与每日推送流程
- **代理环境**：仓库已在本地 `.git/config` 配置 `http.proxy` / `https.proxy`（不在文档中明文记录内网代理地址）。
- **确认边界（强制）**：
  - **本地操作无需人工确认**：仅在本地生效的 Git 操作（如 `git add`、`git commit`、`git tag`）可直接执行。
  - **远程推送必须人工确认**：涉及推送到远程代码仓库的操作（如 `git push`、`git push origin main --follow-tags`）**必须先等待用户明确确认**后方可执行。
- **重大清理/重构前**：先确认 `git status` 干净，创建本地备份 Tag（`v<主>.<次>-pre-<主题>-YYYYMMDD`），经人工确认后执行 `git push origin main --follow-tags`。
- **每日收尾 / 变更验证通过后**：
  1. `git status --short` 核对变更；
  2. `git add` 并使用清晰的中文信息 `git commit`（本地操作，可直接执行）；
  3. 打版本/每日快照 Tag（`v<主>.<次>-<主题>-YYYYMMDD` 或 `v<主>.<次>-YYYYMMDD`，本地操作，可直接执行）；
  4. **经人工确认后**，执行 `git push origin main --follow-tags` 推送代码与标签。
