# 保留 root 桥接入口（app_process 以 root 调用，R8 不能改名/裁剪）
-keep class com.bacosta.d.box.Bridge { *; }
-keep class com.bacosta.d.box.sim.CarrierConfigInstrumentation { *; }

-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
