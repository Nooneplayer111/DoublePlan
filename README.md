# DoublePan

手机应用的工程骨架。同一个仓库里有两个模块：

- `android`：Kotlin + Jetpack Compose 客户端，用来打可侧载的 APK
- `server`：Spring Boot 3 服务，目前只提供健康检查

这一步没有账号、待办、美好时刻、通知或传照片，也不连接 MySQL，不保存照片。

## 打开 Android 模块

安装 Android Studio 后，选择 **Open**，打开本仓库里的 `android` 目录，不要打开仓库根目录。等 Gradle 同步完成。

打 debug APK：菜单 **Build → Build Bundle(s) / APK(s) → Build APK(s)**，或在 `android` 目录执行：

```bash
./gradlew assembleDebug
```

APK 在 `android/app/build/outputs/apk/debug/`。手机允许「安装未知应用」后即可安装。这一步不需要服务器 IP，也不需要 root 密码。

## 本机用 JDK 运行服务端

需要 JDK 17 或更高版本。在 `server` 目录：

```bash
./mvnw package
java -jar target/doublepan-server-0.0.1-SNAPSHOT.jar
```

浏览器打开 <http://127.0.0.1:8080/health>，看到 `{"status":"UP"}` 即表示已经启动。

这一步不需要服务器 IP，也不需要 root 密码。不要把数据库密码或其他密钥放进仓库。

## 以后部署时的 JVM 参数

现在不要部署。以后在机器上启动这个 jar 时带上内存上限，不要让 JVM 按整机内存自己计算堆：

```bash
java -Xms64m -Xmx192m -XX:MaxMetaspaceSize=96m -XX:MaxDirectMemorySize=32m -jar doublepan-server-0.0.1-SNAPSHOT.jar
```

堆上限是 `-Xmx192m`。内存更紧时再把 `-Xmx` 降到 `128m`。
