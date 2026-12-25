# 前端 · frontend

本目录是**前端代码专属目录**，只由前端负责人修改。

- 负责人：待邀请后填写 GitHub 用户名
- 可修改范围：仅 `frontend/` 目录内
- `main` 为受保护分支，不能直接推送，必须通过 Pull Request 合并
- 建议开发分支：`frontend/<功能名>`，例如 `frontend/login-page`

## 上传代码

```bash
git clone https://github.com/MapleOMsdba/project-training.git
cd project-training
git switch -c frontend/<功能名> origin/main
# 在 frontend/ 目录中编写和修改代码
git add frontend
git commit -m "feat(frontend): 简要说明本次改动"
git push -u origin frontend/<功能名>
```

推送后，在 GitHub 上创建 Pull Request，目标分支选择 `main`，等待项目负责人审核合并。

## 注意事项

- 不要修改 `backend/`、`.github/`、根目录说明和其他同学的代码；
- 前端依赖清单、构建配置也放在 `frontend/` 内；
- 不要提交 API Key、密码、`.env` 等敏感信息，也不提交 `node_modules` 等依赖目录。
