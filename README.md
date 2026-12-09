# DoublePan

手机应用。同一个仓库里有两个模块：

- `android`：Kotlin + Jetpack Compose 客户端。登录、待办、片刻和照片。相册里选进片刻的照片仍留在手机上。照片页上传后，同一账号可以在另一台手机上看见列表并下载。
- `server`：Spring Boot 3。`GET /health` 不访问数据库。设置 MySQL 环境变量后，提供账号、设备、待办、片刻和照片传输接口。照片字节写在磁盘上，不进数据库。

待办可以设一个提醒时间。到点时在状态栏出现一条普通通知，不申请精确闹钟权限，系统省电可能会让它稍晚出现。上传的照片单张不超过 16MB，目录一共不超过 1GB，不会自动删除。

这个仓库只用 **JDK 17**。Java 25 配不上 Gradle 8.13，会在下载完 Gradle 后只报一个 `25`。把 `JAVA_HOME` 指到 JDK 17。

## 在 Windows 上编译

1. 安装 JDK 17，并把 `JAVA_HOME` 设成它的目录，例如 `C:\Program Files\Java\jdk-17`。不要用 Java 25。
2. 服务端在 `server` 目录打包。没有安装 `mysqld` 时不要跑完整测试，直接：

```bat
mvn -DskipTests package
java -Xms64m -Xmx192m -XX:MaxMetaspaceSize=96m -XX:MaxDirectMemorySize=32m -jar target\doublepan-server-0.0.1-SNAPSHOT.jar
```

打开 <http://127.0.0.1:8080/health>，看到 `{"status":"UP"}` 即表示进程已启动。健康检查不访问 MySQL。没装 Maven 时，把上面的 `mvn` 换成 `mvnw.cmd`。

3. Android Studio 选择 **Open**，打开本仓库里的 `android` 目录，不要打开仓库根目录。**Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK** 选 JDK 17。命令行在 `android` 目录执行 `gradlew.bat assembleDebug`。

## 打开 Android 模块

安装 Android Studio 后，选择 **Open**，打开本仓库里的 `android` 目录，不要打开仓库根目录。Gradle JDK 选 JDK 17，再等同步完成。

打 debug APK：菜单 **Build → Build Bundle(s) / APK(s) → Build APK(s)**，或在 `android` 目录执行：

```bash
./gradlew assembleDebug
```

APK 在 `android/app/build/outputs/apk/debug/`。手机允许「安装未知应用」后即可安装。不需要 root 密码。

模拟器里默认连 `http://10.0.2.2:8080`，也就是电脑上的服务。登录页可以改这个地址。登录后的令牌保存在手机里。待办和片刻先写在手机上，再同步到服务。待办上可以设置提醒，到点后出现在状态栏和通知栏，不是闹钟。相册照片留在这台手机上。照片页可以选一张上传；同一账号再次登录后能看到列表并下载。片刻可以附上已经上传的照片。

真机调试时，把登录页的地址改成电脑的局域网地址，例如 `http://192.168.1.10:8080`。不要把真实地址写进仓库。

## 本机用 JDK 运行服务端

只用 JDK 17。在 `server` 目录：

```bash
./mvnw package
java -Xms64m -Xmx192m -XX:MaxMetaspaceSize=96m -XX:MaxDirectMemorySize=32m -jar target/doublepan-server-0.0.1-SNAPSHOT.jar
```

打开 <http://127.0.0.1:8080/health>，看到 `{"status":"UP"}` 即表示进程已启动。健康检查不访问 MySQL。

未设置数据库环境变量时，`/api/**` 返回 503。不需要服务器 IP，也不需要 root 密码。不要把数据库密码写进仓库。

接口要连数据库时，使用只属于本应用的 schema 和账号（不要用 root），并设置：

- `DOUBLEPAN_MYSQL_URL`：JDBC 地址，库名写在 URL 里
- `DOUBLEPAN_MYSQL_USERNAME`
- `DOUBLEPAN_MYSQL_PASSWORD`

连接池最多 5 个连接。服务启动后会在这个 schema 里建表。文字请求体超过 256KB 会拒绝。登录令牌只以哈希存在库里。

`./mvnw test` 会自己在本机拉起 MySQL。本机有 Docker 时用 Testcontainers，否则启动本机的 `mysqld`。测试不连接远程数据库。没有 `mysqld` 也没有 Docker 时，需要数据库的集成测试会跳过并打印说明，`mvn test` 和 `mvn package` 仍然成功。Windows 上如果没装 MySQL，用上一节的 `mvn -DskipTests package` 打包。装有 `mysqld` 的 Linux 或 CI 会照常跑这些测试。

第一阶段接口，除注册和登录外都要带 `Authorization: Bearer`：

- `POST /api/auth/register`，`POST /api/auth/login`，`POST /api/auth/logout`
- `POST /api/devices`
- `POST /api/todos`，`PATCH /api/todos/{id}`，`DELETE /api/todos/{id}`
- `POST /api/moments`，`PATCH /api/moments/{id}`，`DELETE /api/moments/{id}`（文字、照片元数据，可以带 `transferId`）
- `GET /api/sync?since=`
- `POST /api/transfers`，`GET /api/transfers`，`GET /api/transfers/{id}/content`，`DELETE /api/transfers/{id}`

删除待办或片刻会留下删除时间，之后的增量同步能把删除带到另一台手机。

照片文件不进 MySQL。`POST /api/transfers` 把内容流式写到磁盘，单张超过 16MB 会拒绝，目录里的文件合计超过 1GB 也会拒绝。目录默认是进程工作目录下的 `data/files`，用环境变量 `DOUBLEPAN_FILES_DIR` 可以改到别的路径。服务不会自动删这些文件。手动删除会同时去掉磁盘文件和这一行。`GET /api/transfers` 只列出当前账号的文件名、大小和时间，不返回磁盘路径。下载按流写出。

片刻里的照片可以带上 `transferId`，表示附上同一账号已经上传的那一张。响应里有这个编号，没有磁盘路径。没设置数据库时，这些接口和别的 `/api/**` 一样返回 503，`/health` 仍然可用。

## 以后部署时的 JVM 参数

现在不要部署。以后在机器上启动这个 jar 时带上内存上限，不要让 JVM 按整机内存自己计算堆：

```bash
java -Xms64m -Xmx192m -XX:MaxMetaspaceSize=96m -XX:MaxDirectMemorySize=32m -jar doublepan-server-0.0.1-SNAPSHOT.jar
```

堆上限是 `-Xmx192m`。内存更紧时再把 `-Xmx` 降到 `128m`。
