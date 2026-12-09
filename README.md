# DoublePan

手机应用。同一个仓库里有两个模块：

- `android`：Kotlin + Jetpack Compose 客户端。登录、待办和片刻。照片留在手机上，同步的是文字和照片元数据。
- `server`：Spring Boot 3。`GET /health` 不访问数据库。设置 MySQL 环境变量后，提供账号、设备、待办和片刻文字接口。

待办可以设一个提醒时间。到点时在状态栏出现一条普通通知，不申请精确闹钟权限，系统省电可能会让它稍晚出现。没有传照片文件。数据库里不存照片字节。

## 打开 Android 模块

安装 Android Studio 后，选择 **Open**，打开本仓库里的 `android` 目录，不要打开仓库根目录。等 Gradle 同步完成。

打 debug APK：菜单 **Build → Build Bundle(s) / APK(s) → Build APK(s)**，或在 `android` 目录执行：

```bash
./gradlew assembleDebug
```

APK 在 `android/app/build/outputs/apk/debug/`。手机允许「安装未知应用」后即可安装。不需要 root 密码。

模拟器里默认连 `http://10.0.2.2:8080`，也就是电脑上的服务。登录页可以改这个地址。登录后的令牌保存在手机里。待办和片刻先写在手机上，再同步到服务。待办上可以设置提醒，到点后出现在状态栏和通知栏，不是闹钟。照片从相册选取，只留在这台手机上，不会上传文件。

真机调试时，把登录页的地址改成电脑的局域网地址，例如 `http://192.168.1.10:8080`。不要把真实地址写进仓库。

## 本机用 JDK 运行服务端

需要 JDK 17 或更高版本。在 `server` 目录：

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

`./mvnw test` 会自己在本机拉起 MySQL。本机有 Docker 时用 Testcontainers，否则启动本机的 `mysqld`。测试不连接远程数据库。

第一阶段接口，除注册和登录外都要带 `Authorization: Bearer`：

- `POST /api/auth/register`，`POST /api/auth/login`，`POST /api/auth/logout`
- `POST /api/devices`
- `POST /api/todos`，`PATCH /api/todos/{id}`，`DELETE /api/todos/{id}`
- `POST /api/moments`，`PATCH /api/moments/{id}`，`DELETE /api/moments/{id}`（只有文字和照片元数据）
- `GET /api/sync?since=`

删除待办或片刻会留下删除时间，之后的增量同步能把删除带到另一台手机。

## 以后部署时的 JVM 参数

现在不要部署。以后在机器上启动这个 jar 时带上内存上限，不要让 JVM 按整机内存自己计算堆：

```bash
java -Xms64m -Xmx192m -XX:MaxMetaspaceSize=96m -XX:MaxDirectMemorySize=32m -jar doublepan-server-0.0.1-SNAPSHOT.jar
```

堆上限是 `-Xmx192m`。内存更紧时再把 `-Xmx` 降到 `128m`。
