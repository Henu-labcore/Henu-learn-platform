# 本地大模型部署与对接指南（DGX Spark + Ollama）

> 2026-11-13 部署验证通过。本文档记录从零复现整个"服务器本地大模型 → LabCore 网页调用"链路的完整步骤。
> 服务器：`henu-cs-spark-2@10.12.37.157`（NVIDIA DGX Spark，Ubuntu 24.04 ARM64，CUDA 13.0，统一内存 121GiB）

## 架构总览

```
学生浏览器 → LabCore 前端 → LabCore 后端(AI模块)
    → SSH隧道/本机直连 → Ollama(服务器 127.0.0.1:11434) → qwen3.6:35b-a3b
```

设计原则：
- **零系统污染**：Ollama 与模型全部安装在用户家目录 `~/llm-stack/`，不需要 sudo，删除目录即完全卸载
- **不出校园网**：模型推理全部在内网完成，学生问答数据不经云端 API
- **端口不暴露**：Ollama 仅监听 `127.0.0.1`，团队开发者通过 SSH 隧道访问

## 一、服务器端部署

### 1.1 目录规划

```bash
mkdir -p ~/llm-stack/{bin,models,data,logs}
```

| 目录 | 用途 |
|---|---|
| `bin/` | Ollama 程序本体 |
| `models/` | 模型权重（OLLAMA_MODELS 指向这里） |
| `data/` | RAG 课程文档（二期） |
| `logs/` | 运行日志 |

### 1.2 安装 Ollama（ARM64，家目录安装，无需 sudo）

```bash
cd ~/llm-stack/bin
# 服务器无法直连 github.com 时：先在本地电脑下载后 scp 上传，或用镜像加速
curl -L -o ollama-linux-arm64.tar.zst \
  https://github.com/ollama/ollama/releases/latest/download/ollama-linux-arm64.tar.zst
tar --zstd -xf ollama-linux-arm64.tar.zst && rm ollama-linux-arm64.tar.zst
./bin/ollama --version   # 验证，应输出 0.40.16 或更新
```

> 注意：DGX Spark（GB10，compute capability 12.1）需要 Ollama 自带的 `cuda_v13` 库，v0.40.16 已内置。旧版若报 `compute capability not in compiled architectures` 请升级 Ollama。

### 1.3 启动服务（仅监听本机）

```bash
export OLLAMA_MODELS=~/llm-stack/models
export OLLAMA_HOST=127.0.0.1:11434
nohup ~/llm-stack/bin/bin/ollama serve > ~/llm-stack/logs/ollama.log 2>&1 &
curl http://127.0.0.1:11434/api/version   # 应返回 {"version":"0.40.16"}
```

日志中确认 GPU 识别（关键行）：

```
inference compute ... library=CUDA compute=12.1 name=CUDA0 ... total="121.7 GiB"
```

### 1.4 拉取模型

```bash
export PATH=~/llm-stack/bin/bin:$PATH
ollama pull qwen3.6:35b-a3b        # 主力模型（21GB）：代码测评 + 知识问答
ollama pull qwen3-embedding:0.6b   # 向量化（639MB）：二期 RAG 用
```

### 1.5 创建无思考变体（对接 LabCore 必做）

qwen3.6 默认开启思考模式（回答前先输出推理内容）。LabCore 前端只消费 `content` 字段，
虽然后端解析会自动跳过思考增量，但会浪费 max_tokens 并造成长时间空白。本仓库
`scripts/llm/Modelfile.nothink` 预置了关闭开关：

```bash
ollama create qwen3.6-nothink -f scripts/llm/Modelfile.nothink
```

> 已知限制：Ollama 的 OpenAI 兼容端点（`/v1/chat/completions`）忽略 `think` 参数与
> `/no_think` 软开关（实测），仅 `/api/chat` 原生端点支持。因此走 `/v1` 时请使用
> 本变体模型；思考增量在 LabCore 的 SSE 解析中会被自动跳过，功能不受影响。

## 二、开发者接入（SSH 隧道）

模型 API 只监听服务器本机，开发者在本机建立隧道访问：

```bash
ssh -N -L 11434:127.0.0.1:11434 henu-cs-spark-2@10.12.37.157
```

保持窗口开着即可。Windows 用户可直接使用本仓库 `scripts/llm/tunnel.bat`
（双击运行，支持断线自动重连、端口占用检测）。

**网络要求**：服务器为校内网 IP（10.x），需在校园网内或通过学校 VPN 访问。

## 三、LabCore 对接（后端零代码改动）

在 LabCore 运行配置中设置环境变量：

```properties
LABCORE_AI_API_URL=http://localhost:11434/v1/chat/completions
LABCORE_AI_API_KEY=ollama
LABCORE_AI_MODEL=qwen3.6-nothink
LABCORE_AI_MAX_TOKENS=4096
```

`labcore.ai.*` 配置项本就按 OpenAI 兼容协议设计（原指向 DeepSeek），切换到本地模型
只需改这 4 个环境变量，想切回云端改回即可。

## 四、验证清单

```bash
# 1. 服务版本
curl http://localhost:11434/api/version
# 2. 对话（走隧道/本机）
curl http://localhost:11434/v1/chat/completions \
  -H "Content-Type: application/json" \
  -d '{"model":"qwen3.6-nothink","messages":[{"role":"user","content":"一句话解释递归"}],"stream":false,"max_tokens":100}'
# 3. 性能参考（模型驻留后）：约 87 tokens/秒，短问答 5 秒内
```

## 五、安全与合规

- 模型 API 无鉴权，**严禁**将 11434 端口暴露到 0.0.0.0 或公网
- 一切文件仅在 `~/llm-stack/` 内，不要在系统目录安装依赖
- 模型权重不要提交进 Git（单文件超 GitHub 限制，且可通过 ollama pull 获取）
- 服务器为学校资产：改动前报备、操作留档、先只读后写入

## 六、已知限制与二期计划

| 项 | 现状 | 计划 |
|---|---|---|
| 开机自启 | 无（重启后需手动启动 ollama） | systemd 用户服务 |
| 并发能力 | Ollama 默认串行排队 | 需要高并发时迁移 vLLM（NVIDIA 官方容器） |
| NVFP4 量化 | 未使用（GGUF Q4 路线） | 需 docker 权限后启用 NIM/TensorRT-LLM 容器 |
| 重排序/RAG | embedding 模型已就位 | bge-reranker-v2-m3 + 课程文档库 |
| 深度点评档 | 未部署 | qwen3.5-122B-A10B 按需加载（75GB） |
