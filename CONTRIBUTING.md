# 贡献指南 · Contributing

感谢你参与「项目实训」！本仓库对所有 GitHub 用户开放贡献，任何人都可以通过
Fork + Pull Request 提交代码、文档或问题反馈。

## 方式一：通过 Pull Request 提交（推荐，无需额外权限）

1. 点击仓库右上角的 **Fork**，将仓库 Fork 到自己的账号；
2. 克隆自己的 Fork：

   ```bash
   git clone https://github.com/<你的用户名>/project-training.git
   cd project-training
   ```

3. 添加上游仓库并同步最新代码：

   ```bash
   git remote add upstream https://github.com/MapleOMsdba/project-training.git
   git fetch upstream
   git switch -c feat/你的功能名 upstream/main
   ```

4. 修改、测试后提交并推送：

   ```bash
   git add .
   git commit -m "feat: 简要说明这次改动"
   git push -u origin feat/你的功能名
   ```

5. 在自己的 Fork 页面点击 **Contribute → Open pull request**，目标分支选择
   `MapleOMsdba/project-training` 的 `main` 分支，填写改动说明并提交。

维护者审核通过后会合并你的 Pull Request。

## 方式二：直接推送（需要 write 权限）

如需直接向本仓库推送分支，请把 GitHub 用户名发给仓库维护者，由维护者在
`Settings → Collaborators` 中邀请你成为协作者。接受邀请后即可直接推送。

## 分支命名

| 类型 | 示例 |
| --- | --- |
| 新功能 | `feat/login-page` |
| 修复问题 | `fix/render-error` |
| 文档 | `docs/update-readme` |
| 重构 | `refactor/cleanup-scripts` |

## 提交信息

建议使用 [Conventional Commits](https://www.conventionalcommits.org/) 风格：

```text
feat: 新增用户登录页面
fix: 修复渲染时的空指针异常
docs: 补充项目运行说明
```

## Pull Request 检查清单

- [ ] 已同步上游 `main` 分支并解决冲突；
- [ ] 改动聚焦，不包含无关文件；
- [ ] 本地已测试或验证；
- [ ] 已说明改动的目的和内容；
- [ ] 未提交密钥、密码、Token、个人隐私等敏感信息。

## 注意事项

- 请保持友善、尊重的沟通方式；
- 大型二进制文件、数据集等请先与维护者沟通；
- 提交即表示你同意将代码以仓库约定方式共享给项目成员。
