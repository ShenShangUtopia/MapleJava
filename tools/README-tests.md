# 0.5测试复现

在源码根目录使用JDK21（电脑加入端目标Java11），Android测试需要SDK与API26+模拟器/设备。不要将临时私钥、设备账号或房间码加入源码。

## 本地TLS与世界协议测试

下面密码仅属于运行时自行生成的测试证书，不是APK签名证书。使用新的临时目录，命令在类Unix环境执行。

```sh
mkdir -p /tmp/maple-room-test/classes
keytool -genkeypair -alias room-test -keyalg EC -groupname secp256r1 -dname CN=MapleRoomTest -validity 2 -storetype PKCS12 -keystore /tmp/maple-room-test/room.p12 -storepass test-only-pass -keypass test-only-pass
javac --release 11 -d /tmp/maple-room-test/classes FCL/src/main/java/com/maplecraft/RoomCode.java FCL/src/main/java/com/maplecraft/DirectRoom.java tools/perf-baseline/DirectRoom.java tools/DirectRoomTest.java tools/RoomWorldHarness.java tools/desktop-room/MapleRoomDesktop.java
java -cp /tmp/maple-room-test/classes com.maplecraft.DirectRoomTest /tmp/maple-room-test/room.p12
cd tools/lan-lab
npm ci
export MAPLE_ROOM_TEST_CP=/tmp/maple-room-test/classes
export MAPLE_ROOM_TEST_KEY=/tmp/maple-room-test/room.p12
export MAPLE_ROOM_TEST_RESULT=/tmp/maple-room-test/result.json
node test-room-world.cjs
```

世界协议测试在本机创建允许离线身份的flying-squid测试世界，写入`tools/lan-lab/test-world`，不是安卓实际Minecraft世界，也没有测试公网。用毕关闭进程并清理临时测试密钥。npm安装依赖需要网络。

## Android

按使用说明构建x86_64应用和AndroidTest APK，安装到兼容测试设备。测试包自动生成本机测试Java状态服务，无需外部节点。

```sh
adb install -r FCL/build/outputs/apk/fordebug/MapleJava-fordebug-0.5.0-maple-x86_64.apk
adb install -r FCL/build/outputs/apk/androidTest/fordebug/FCL-fordebug-androidTest.apk
adb shell am instrument -w -e class com.maplecraft.MapleFlowTest,com.maplecraft.MapleUxTest,com.maplecraft.MapleSetupTest,com.maplecraft.RoomAndroidTest,com.maplecraft.MapleInputTest,com.maplecraft.MapleDownloadTest io.maplecraft.launcher.smooth.test/androidx.test.runner.AndroidJUnitRunner
adb shell am force-stop io.maplecraft.launcher.smooth
adb shell am instrument -w -e class com.maplecraft.MaplePersistenceProbeTest io.maplecraft.launcher.smooth.test/androidx.test.runner.AndroidJUnitRunner
```

只在专用测试设备/应用数据中运行。测试会创建固定的离线测试账号与配置；独立持久化测试依赖前一组测试写入的内容。真实设备、真实游戏、局域网和公网仍需另做端到端验证。

## 0.5新增验证范围

MapleInputTest向实际ControlButton发送DOWN/UP/CANCEL，并截获FCLInput输出，覆盖按住+长按不同键释放、取消不产生点击、自动保持取消和待执行连点任务清理。另对检测页注入两指事件。它没有启动真实Minecraft或JNI输入后端。

MapleDownloadTest覆盖下载中心入口、所有页签映射、下载源落盘及非法值保留、四份预设关键键码。channel-smoke.py只读取各渠道公开元数据，modrinth-pack-smoke.py验证一份作者发布的mrpack及哈希，二者都不证明完成游戏或依赖安装。

## 0.6源码预览

新增TouchOwnersTest、ImportErrorsTest，可用run-debug-checks.ps1运行本地Java检查。实际ControlButton增加共享按键两项Android回归，本轮因Windows构建环境限制尚未运行；不能将0.5通过记录当作0.6的结果。详见累计包的修复预览说明。

ImportSessionTest新增导入文件生命周期检查和50轮并发完成/取消验证，run-debug-checks.ps1现在运行6组本地Java检查。SplashActivity接入部分尚未通过Android构建和设备测试。

## 运行占用模型

run-performance-checks.ps1使用Windows JDK21进行预热后的计时队列/累计分配对照，并运行18项本地TLS断言。它不测量Android RAM、功耗或FPS。基线快照只用于工具对照，不在FCL主源码目录内。详见累计包《性能优化与测试.md》。
