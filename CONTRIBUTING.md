# 贡献指南 · Contributing

感谢你参与「项目实训」！本仓库由一位项目负责人和两位开发负责人协作，所有人通过
Pull Request（PR）提交自己的部分。

## 1. 接受邀请

把 **GitHub 用户名**发给项目负责人（@MapleOMsdba）。负责人在仓库
`Settings → Collaborators` 中邀请你并赋予 **Write** 权限后，你的 GitHub 通知或
注册邮箱会收到邀请链接，点击 **Accept invitation** 接受即可。

## 2. 各自负责的范围

| 角色 | 可以修改的目录 | 不能修改的内容 |
| --- | --- | --- |
| 前端负责人 | `frontend/`、`docs/` | `backend/`、`.github/`、根目录说明文件 |
| 后端负责人 | `backend/`、`docs/` | `frontend/`、`.github/`、根目录说明文件 |
| 项目负责人 | 全仓库 | — |

`main` 是受保护分支，**任何人都不能直接推送到 `main`**；只能推送功能分支，然后开
Pull Request，由项目负责人审核合并。

## 3. 上传步骤

### ① 克隆仓库

```bash
git clone https://github.com/MapleOMsdba/project-training.git
cd project-training
```

### ② 从最新 `main` 创建自己的分支

前端负责人：

```bash
git fetch origin
git switch -c frontend/<功能名> origin/main
# 例如：git switch -c frontend/login-page origin/main
```

后端负责人：

```bash
git fetch origin
git switch -c backend/<功能名> origin/main
# 例如：git switch -c backend/user-api origin/main
```

### ③ 写代码 + 至少新增/修改一个文档

- 前端代码只能写在 `frontend/`，后端代码只能写在 `backend/`；
- **每次提交（Pull Request）至少包含一个 `docs/` 下的文档文件**，例如
  `docs/frontend/login-page.md` 或 `docs/backend/user-api.md`；
- 文档可以复制 [docs/TEMPLATE.md](docs/TEMPLATE.md) 后编写，支持 `.md`、`.mdx`、
  `.txt`、`.rst`、`.adoc`、`.doc`、`.docx`、`.pdf`；
- 只提交代码、没有任何文档改动的 PR 会被 `Path ownership guard` 检查拦截；
- 文档要求详见 [docs/README.md](docs/README.md)。

### ④ 提交并推送自己的分支

```bash
git add frontend docs      # 后端同学改成：git add backend docs
git commit -m "feat(frontend): 新增登录页面并补充设计文档"
git push -u origin frontend/<功能名>
```

### ⑤ 在 GitHub 创建 Pull Request

推送后，打开仓库主页的提示或自己 Fork 的页面，点击 **Compare & pull request**：

- **base 分支**：`MapleOMsdba/project-training` 的 `main`；
- **compare 分支**：你自己的分支（例如 `frontend/login-page`）；
- 填写标题和说明，提交 Pull Request。

### ⑥ 等待检查与审核

PR 会自动运行 **Path ownership guard** 检查，并需要项目负责人审核通过：

1. 如果你改了别人的目录或 `.github/` → 检查失败，请删除这些改动后重新推送；
2. 如果 PR 里没有任何 `docs/` 下的文档 → 检查失败，请补充文档后重新推送；
3. 检查通过后，项目负责人（Code Owner）审核并合并到 `main`。

只有项目负责人负责最终合并，请不要自行合并 PR。

## 分支命名

| 类型 | 前端示例 | 后端示例 |
| --- | --- | --- |
| 新功能 | `frontend/login-page` | `backend/user-api` |
| 修复问题 | `frontend/fix-header` | `backend/fix-auth` |
| 文档 | `frontend/docs-guide` | `backend/docs-guide` |

## 提交信息

建议使用 [Conventional Commits](https://www.conventionalcommits.org/) 风格：

```text
feat(frontend): 新增登录页面
feat(backend): 新增用户接口
fix(backend): 修复登录鉴权问题
docs: 补充接口说明文档
```

## Pull Request 检查清单

- [ ] 已从最新 `main` 创建分支，并解决冲突；
- [ ] 只修改了自己负责的代码目录和 `docs/`；
- [ ] **至少新增或修改了一个 `docs/` 下的文档文件**；
- [ ] 本地已测试或验证，并在文档中写清验证结果；
- [ ] 未提交密钥、密码、Token、个人隐私等敏感信息。

## 注意事项

- 请保持友善、尊重的沟通方式；
- 大型二进制文件、数据集等请先与项目负责人沟通；
- 提交即表示你同意将代码以仓库约定方式共享给项目成员。
