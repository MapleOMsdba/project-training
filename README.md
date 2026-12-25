# 项目实训 · Project Training

「项目实训」课程项目协作仓库，用于存放实训项目的代码、文档与相关资料。

- **仓库主页**：https://github.com/MapleOMsdba/project-training
- **贡献指南**：[CONTRIBUTING.md](CONTRIBUTING.md)
- **文档目录**：[docs/README.md](docs/README.md)
- **问题与建议**：[Issues](https://github.com/MapleOMsdba/project-training/issues)

## 角色与可提交范围

| 角色 | GitHub 账号 | 可修改的目录 | 审核与合并 |
| --- | --- | --- | --- |
| 项目负责人 | @MapleOMsdba | 全仓库 | 审核并合并所有 PR |
| 前端负责人 | 待邀请后填写 | `frontend/`、`docs/` | 不能自行合并 |
| 后端负责人 | 待邀请后填写 | `backend/`、`docs/` | 不能自行合并 |

## 协作规则

- `main` 是**受保护分支**，所有人（包括前端、后端负责人）都不能直接推送，只能通过 Pull Request 提交；
- 前端只能修改 `frontend/` 和共享的 `docs/`，后端只能修改 `backend/` 和共享的 `docs/`；
- **每次提交（Pull Request）至少包含一个 `docs/` 下的文档文件**（新增或修改 `.md` / `.docx` / `.pdf` 等，详见 [docs/README.md](docs/README.md)）；
- 每次 PR 需要项目负责人审核通过、Code Owner 审核通过，并通过 `Path ownership guard` 检查后才能合并；
- `.github/`、根目录说明文件只能由项目负责人修改，请不要在 PR 中改动它们。

## 目录结构

```text
.
├── frontend/                 前端代码（前端负责人）
│   └── README.md             前端提交说明
├── backend/                  后端代码（后端负责人）
│   └── README.md             后端提交说明
├── docs/                     共享文档（前端、后端都可提交）
│   ├── README.md             文档要求
│   └── TEMPLATE.md           文档模板
├── .github/
│   ├── CODEOWNERS            代码审核归属
│   ├── path-owners.json      提交范围配置（由负责人维护）
│   └── workflows/path-ownership.yml  按人按目录的自动检查
├── README.md                 项目说明
└── CONTRIBUTING.md           贡献指南
```

## 同学如何上传代码

1. 把 GitHub 用户名发给项目负责人，接受仓库的 **Collaborator** 邀请；
2. 克隆仓库，从 `main` 创建自己的分支；
3. 在自己的代码目录（`frontend/` 或 `backend/`）写代码；
4. 在 `docs/` 下新增或修改至少一个本次变更文档（可复制 [docs/TEMPLATE.md](docs/TEMPLATE.md)）；
5. 提交、推送分支，并在 GitHub 上创建 Pull Request；
6. 等项目负责人审核后合并到 `main`。

详细步骤见 [CONTRIBUTING.md](CONTRIBUTING.md) 以及 [frontend/README.md](frontend/README.md)、[backend/README.md](backend/README.md)。

## 开发约定

- 不提交 API Key、密码、Token 等敏感信息；
- 不提交 `.env`、本地环境配置、构建产物和大型二进制文件；
- 提交前请先同步上游 `main` 分支，并确保改动范围清晰。
