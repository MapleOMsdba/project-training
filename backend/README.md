# 后端 · backend

本目录是**后端代码专属目录**，只由后端负责人修改。

- 负责人：待邀请后填写 GitHub 用户名
- 可修改范围：仅 `backend/` 目录内
- `main` 为受保护分支，不能直接推送，必须通过 Pull Request 合并
- 建议开发分支：`backend/<功能名>`，例如 `backend/user-api`

## 上传代码

```bash
git clone https://github.com/MapleOMsdba/project-training.git
cd project-training
git switch -c backend/<功能名> origin/main
# 在 backend/ 目录中编写和修改代码
git add backend
git commit -m "feat(backend): 简要说明本次改动"
git push -u origin backend/<功能名>
```

推送后，在 GitHub 上创建 Pull Request，目标分支选择 `main`，等待项目负责人审核合并。

## 注意事项

- 不要修改 `frontend/`、`.github/`、根目录说明和其他同学的代码；
- 后端依赖清单、配置模板、数据库脚本等也放在 `backend/` 内；
- 不要提交 API Key、密码、`.env` 等敏感信息，也不提交虚拟环境和缓存目录。

## ClassLens 后端

首次运行请阅读[源码构建与交接说明](../docs/ClassLens-backend-handoff.md)。
