# Mosend 协议层：kotlinx.serialization 的 @Serializable 类按字段名序列化，
# R8 会保留注解但可能改字段名，序列化插件生成的 serializer 需要原样保留。
-keepclassmembers class com.bacosta.d.box.lan.** {
    *** Companion;
}
-keepclasseswithmembers class com.bacosta.d.box.lan.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.bacosta.d.box.lan.**$$serializer { *; }
