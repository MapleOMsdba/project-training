# ClassLens 后端交接

- 作者：MapleOMsdba
- 日期：2026-12-25
- 所属模块：后端
- 分支：backend/classlens-handoff

本次引入 [Spring Boot 工程](../backend/classlens-backend/)、[接口契约和联调样例](../backend/contracts/) 与 [后端设计](ClassLens后端设计-v0.2.md)。工程包含 H2 和 MySQL 脚本、设备接入、课堂统计及自动测试。

## 从源码启动

安装 JDK 21 和 Maven 3.9，在仓库根目录运行以下命令。仓库不包含预编译 JAR，首次运行需要构建。

```powershell
cd backend/classlens-backend
mvn clean package
java -jar target/classlens-backend-0.2.0.jar --server.address=127.0.0.1
```

构建成功后也可使用 start-backend.cmd。默认 H2 演示库重启后重置。演示账号和默认密钥仅供本地测试，部署前请替换。详见[运行与配置说明](../backend/classlens-backend/README.md)。

## 本次验证

使用 Java 21 和交接包内的依赖编译了 27 个主源码文件。在本地 H2 模式下，以演示教师账号请求 GET /api/v1/sessions/101/live，返回 HTTP 200，应到 40 人、已签到 36 人、待核实 4 人、缺勤 0 人。本次未执行 Maven 完整测试套件，也未连接 MySQL 或真实设备。
