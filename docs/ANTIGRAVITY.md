# 在 Pairlet 使用 Google Antigravity

手机和 Pairlet 桌面端都从项目里选择 **Antigravity**。客户端和本机 daemon 都需要支持该选项。旧版 daemon 不会显示这个入口。

| 会话来源 | 在 Pairlet 里可以做什么 |
|---|---|
| 新建或已关闭的 Antigravity CLI 会话 | 发送消息、继续原会话、查看流式回复与工具调用、取消、处理单次审批，按 CLI 返回的列表选择模型与推理强度 |
| 项目内仍有外部 agy 进程占用 | 只读观察。关闭占用的 CLI 后重新打开会话 |
| 标有 Antigravity App 的桌面原会话 | 查看已落盘的用户消息、助手回复和工具调用。继续对话或审批请打开 Google 远程控制 |

## 电脑端准备

1. 安装 [Antigravity CLI](https://antigravity.google/docs/getting-started/)，在运行 daemon 的同一用户下执行 `agy login`。
2. 用 `agy acp --help` 和 `agy models` 检查协议入口和账号可用模型。自定义安装目录可通过 daemon 的 `CC_POCKET_AGY_BIN` 指定可执行文件。
3. 要操作原桌面会话，在桌面 App 的 Settings → Application 开启 Remote Control。在 Pairlet 的只读栏打开 [Google 远程控制](https://antigravity.google.com/)，选择对应电脑和会话。该按钮只打开网站，登录由 Google 处理。

[Google ACP](https://antigravity.google/docs/ide/extensions/acp/) 只允许恢复 CLI 会话。Pairlet 不会把桌面会话复制给 CLI。远程控制范围以 [Google 说明](https://antigravity.google/docs/remote-control/) 为准。

## 数据与权限边界

- 新会话运行本机的 `agy acp`。CLI 自身的授权规则仍生效，只有它实际发出的审批请求才会进入 Pairlet。Pairlet 不向 CLI 写入永久批准。
- 本地历史依赖 `~/.gemini/antigravity-cli` 和 `~/.gemini/antigravity` 中的 `conversation_summaries.db`、`brain/<uuid>/.system_generated/logs/transcript.jsonl`。仅读取能唯一归属到当前项目的主会话。索引缺失、格式变化、多项目归属或日志截断都可能使记录缺失或不完整。
- 桌面观察跟随文件更新，无法保证逐字实时或推断准确的执行状态。历史用量统计从 CLI 与桌面会话的 `transcript.jsonl` 读取 token 记录；当前不提供基于日志的文件变更预览。

## 回归验证

离线测试覆盖握手、排队、取消、配置失败、审批作用域、项目隔离、回放分页和桌面接管拒绝。

```bash
./gradlew :daemon:test --tests '*AntigravityBackendTest' --tests '*SessionRegistryReadOnlyObserveTest'
./gradlew :protocol:jvmTest :mobile:composeApp:desktopTest :mobile:androidApp:assembleDebug
```

以下测试会使用已登录账号的额度，在临时项目发送两条测试消息，检查历史和原会话续聊。它只启动 CLI，结束后删除临时目录。CLI 仍可能保存测试会话。

```bash
CC_POCKET_AGY_LIVE=1 ./gradlew :daemon:test --rerun --tests '*AntigravityLiveIT'
```

真机验收可按以下顺序进行。

1. 在空项目创建 Antigravity 对话，请模型回复一个随机标记。确认收到回复后关闭 CLI 会话，再从历史中打开，要求模型复述上轮标记。检查会话 ID 保持一致。
2. 请模型在空项目中执行一次 `printf PAIRLET_APPROVAL`。若本机规则要求确认，在手机上拒绝，检查卡片消失、工具标记失败并结束回合。若规则直接放行，该次操作无法验证审批。
3. 在 Antigravity App 同一项目开启测试会话，回到 Pairlet 打开带 App 标记的记录。确认底部为只读提示和远程控制入口，在桌面追加一轮消息，检查手机能跟随更新。
