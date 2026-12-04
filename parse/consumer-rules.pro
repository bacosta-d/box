# 解析层用到的反射/序列化点极少，但 org.json 与 OkHttp 的 DTO 不做混淆保险
-dontwarn org.json.**
-dontwarn okhttp3.**
-dontwarn okio.**
