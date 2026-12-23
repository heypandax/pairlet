# 开发与维护文档

按任务找入口；过往操作、授权和验收仅说明记录时的状态。新增资料先遵循[仓库内容与归档规则](REPOSITORY-CONTENT.md)。

| 任务 | 入口 |
|---|---|
| 2.6.3 发布与验收 | [完整更新说明](iterations/2026-11-08-release/RELEASE-2.6.3.md)、[发布状态与验证边界](iterations/2026-11-08-release/DELIVERY-2.6.3.md) |
| 2.6.2 候选审核 | [审核发现、修复与发布边界](iterations/2026-11-08-release/REVIEW.md) |
| 2026-11-08 外部用户反馈 | [Codex 增量观察、多用户端口与验收边界](analysis/2026-11-08-github-issues.md) |
| 2026-10-17 GitHub issue 核查与修复候选 | [全部 16 项分诊、DSH v4 与桌面菜单修复及验证限制](analysis/2026-10-17-github-issues.md) |
| 接入 Google Antigravity | [CLI 对话、桌面观察与真机验证](ANTIGRAVITY.md) |
| 了解架构、模块与开发指南 | [工程 Wiki](https://wiki.pairlet.org/) |
| 管理本期 Issue 修复与交付 | [2026-09-13 本期任务管理](iterations/2026-09-13-issue-delivery.md) |
| 交给 Claude Code 独立实施后续 Issue | [2026-09-14 任务目录与方案](iterations/2026-09-14-claude-code/README.md) |
| 实施本轮八项 Issue 修复（不含 #352／#381／#342） | [2026-09-19 批次规划与逐项方案](iterations/2026-09-19-claude-code/README.md) |
| 2.1.2 全平台发布与验收 | [2026-09-22 发布记录](iterations/2026-09-22-release/RELEASE-2.1.2.md) |
| 2.6.0 发布与验收 | [2026-10-18 发布记录](iterations/2026-10-18-release/RELEASE-2.6.0.md) |
| 2.6.1 合并发布、中国区恢复与域名过渡 | [2026-10-27 核查与实施方案](iterations/2026-10-27-release-plan/PLAN.md)、[2.6.1 发版准备清单](iterations/2026-10-27-release-plan/RELEASE-2.6.1.md)（尚未正式发布或切换） |
| 2.5.0 发布与验收 | [2026-10-06 发布记录](iterations/2026-10-06-release/RELEASE-2.5.0.md) |
| 2.4.0 全平台发布与验收 | [2026-10-06 发布记录](iterations/2026-10-06-release/RELEASE-2.4.0.md) |
| 2.3.0 全平台发布与验收 | [2026-10-05 发布记录](iterations/2026-10-05-release/RELEASE-2.3.0.md) |
| 2.2.0 全平台发布与验收 | [2026-09-30 发布记录](iterations/2026-09-30-release/RELEASE-2.2.0.md) |
| 2.1.5 全平台发布与验收 | [2026-09-28 发布记录](iterations/2026-09-28-release/RELEASE-2.1.5.md) |
| 2.1.4 全平台发布与验收 | [2026-09-27 发布记录](iterations/2026-09-27-release/RELEASE-2.1.4.md) |
| 2.1.3 全平台发布与验收 | [2026-09-26 发布记录](iterations/2026-09-26-release/RELEASE-2.1.3.md) |
| 了解使用方式与运行链路 | [使用说明](USAGE.md)、[运行说明](RUN.md)、[贡献指南](../CONTRIBUTING.md) |
| 2.6.6 发布 | [更新说明](iterations/2026-11-25-release/RELEASE-2.6.6.md) |
| 2.6.5 发布 | [更新说明](iterations/2026-11-22-release/RELEASE-2.6.5.md) |
| 2.6.4 发布 | [更新说明](iterations/2026-11-15-release/RELEASE-2.6.4.md)、[发布状态与验证边界](iterations/2026-11-15-release/DELIVERY-2.6.4.md) |
| 构建、发版、iOS 提审 | [发布流程](RELEASE.md)、[拒审案例与检查](APP-STORE-REJECTIONS.md)、[构建链](BUILD-TOOLCHAIN-UPGRADE.md)、[iOS 设备](ios-device.md) |
| 修改产品或界面 | [设计索引](design/README.md)、[UI 设计说明](design/claude-design-handoff/README.md) |
| 实施 Dot 会话与进度观察 | [Dot 会话与执行进度接入方案](design/DOTS-SESSION-OBSERVABILITY.md)（P1 通用只读观察已实施，2026-10-06 合入本地 main；真实 Dot 样例验收待做） |
| 查询调研后决定不做的需求 | [不做的需求案例集](DECLINED-REQUIREMENTS.md) |
| 排查观测、配置分析与发布诊断 | [观测开发入口](observability/README.md) |
| 用户反馈未解决、补日志并交付诊断测试包 | [反馈排障与测试版本交付](observability/FEEDBACK-DIAGNOSTICS.md) |
| 审核推送注册确认与存量用户自动恢复 | [推送恢复方案（待审核）](design/PUSH-REGISTRATION-RECOVERY.md) |
| 查看直连／中继路径选择与 P2P 的评估结论 | [路径选择与 P2P 评估（已搁置：三段式实施不合理，P2P 不立项；A0 另行跟踪）](design/TRANSPORT-PATH-SELECTION-EVALUATING.md) |
| 品牌迁移与升级兼容 | [命名](PAIRLET-NAMING.md)、[兼容清单](PAIRLET-COMPATIBILITY.md)、[CLI 兼容](PAIRLET-CLI-COMPATIBILITY.md)、[发布准备](PAIRLET-ROLLOUT.md) |
| 部署网站与服务 | [部署说明](../deploy/README.md)、[网站部署记录](PAIRLET-WEBSITE-DEPLOYMENT.md)（日期快照）、[国内入口与备案迁移](PAIRLET-CN-INGRESS.md)（内部验证，尚未公开切换） |
| 支持知识与跨人协作 | [支持知识](SUPPORT-KNOWLEDGE.md)、[飞书菜单](FEISHU-BOT-MENU.md)；已下线的协作交接说明见[历史归档](archive/COLLABORATION-HANDOFF.md) |
| 安全、原创性与问题分析 | [安全模型](SECURITY.md)、[原创性说明](ANTIPLAGIARISM.md)、[问题分析](analysis/) |
| 查询旧方案和验收依据 | [历史归档](archive/README.md)，实现与发布状态需另行核实 |

发布素材及其来源见 [marketing/README.md](../marketing/README.md)。共享 Agent 规则只在 [AGENTS.md](../AGENTS.md) 维护，[CLAUDE.md](../CLAUDE.md) 导入该文件。
