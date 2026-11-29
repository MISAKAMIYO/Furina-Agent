# 上传红线（永久规则，优先级最高）

**任何一次对外上传（git push、发 Release、发 zip、贴到聊天/工单/论坛）、任何一次 `git add`，都不得包含 API Key、Token、Cookie、私钥、密码、`.env` 或用户隐私数据。**

这条规则没有例外，也不因为"只是在私有仓库""等下会删""本地测试用"而放宽。**一旦进入公共历史，就当作已经泄露**——只能撤销凭据，不能靠删文件挽回。

## 一、永远不入库的东西

| 类型 | 例子 | 正确做法 |
| --- | --- | --- |
| 模型/平台密钥 | `sk-…`、`sk-or-v1-…` | 空字符串放 `config.example/settings.json`，真实值只写 `data/settings.json`（已被忽略） |
| 代码托管凭据 | `ghp_…`、`github_pat_…` | 只在本机 `git credential` 或环境变量里，不写文件 |
| 通讯平台凭据 | QQ/NapCat/机器人 `appSecret`、`token` | `data/` 或系统凭据库，不入库 |
| 私钥/证书 | `*.pem`、`*.key`、`id_rsa`、`*.p12` | 永不入库 |
| 浏览器态 | `cookies*.json`、`*.webview_cache/` | 已忽略，别用 `git add -f` 强推 |
| 个人数据 | `data/` 下的会话、音乐、截图、`settings.json` | 整目录忽略；外发前先脱敏 |

## 二、本仓库的强制措施（已生效）

1. **Git Hook**：`.githooks/pre-commit`，提交时扫描新增行里的密钥特征 + 拦截 `data/`、`*.pem`、`settings.json` 等路径。
   安装（新克隆后执行一次）：`git config core.hooksPath .githooks`
   被拦时的处理：改成占位符（`sk-xxxx`）或从提交里移除；**不要**用 `--no-verify` 绕过。
2. **`.gitignore`**：`data/`、`dist*/`、`build*/`、`*.7z`、`backend/_dsh_*.py` 等已排除。
3. **示例配置**：`config.example/settings.json` 里所有密钥字段必须为空。

## 三、每次上传前的检查清单

1. `git status --short` —— 确认没有 `data/`、没有 `settings.json`、没有新冒出来的 `.py` 诊断脚本。
2. `git diff --cached | grep -nE "sk-|ghp_|github_pat_|appSecret|password"` —— 手动兜底一遍。
3. 打包分发前：`dist*/…/data/settings.json` 必须是空白模板（或者干脆不带 `data/`）。
4. 贴截图/日志给外部前：把 `sk-`、`ghp_`、openid、QQ 号、邮箱、IP 打码。

## 四、万一已经提交了

1. **立刻撤销该凭据**（平台控制台删除/重置）——这是唯一止损动作。
2. 从工作区移除并加入 `.gitignore`，提交一次说明。
3. 需要时用 `git filter-repo` 重写历史并强制推送（本项目 2026-11-29 已做过一次）。
4. 到平台查账单/用量，确认是否有异常调用。

## 五、历史事件（教训）

2026-11-15 首次提交把两个诊断脚本（内含明文 DeepSeek Key）推到公开仓库；2026-11-25 该 Key 出现非本人调用（463 次请求 / 1.109 亿 tokens / ¥13.33）。
2026-11-29 撤销 Key、移除脚本、`git filter-repo` 重写全部历史并强制推送。
**根因：写诊断脚本时图省事把 Key 硬编码进文件，又用 `git add -A` 一把提交。**
