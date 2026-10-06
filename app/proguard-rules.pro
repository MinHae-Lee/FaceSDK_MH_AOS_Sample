# FaceSDK는 JNI로 field/method를 이름으로 찾으므로 이름을 바꾸거나 지우면 안 된다.
-keep class com.alcherainc.facesdk.** { *; }
# COUNTER 활성화의 LicenseActivator(Activator.ReadCounterFile)도 JNI로 이름을 찾는다.
-keep class com.alcherainc.license.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Face Server 응답 DTO.
#
# AGP 8의 R8 full mode는 generic signature로만 참조되는 type을 도달 불가로 판단한다.
# 이 DTO들은 Retrofit method의 `Response<T>`에만 등장하고 Gson이 reflection으로
# 채우므로, 규칙이 없으면 class가 통째로 삭제된다. 그러면 release build에서만
# Server Mode가 조용히 깨지고 debug build에서는 재현되지 않는다.
#
# DTO를 새로 추가해도 규칙을 고치지 않도록 class를 나열하는 대신 annotation으로 찾는다.
# 실제로 살아남았는지는 `verifyReleaseJsonKeys` task가 packaging된 dex에서 확인한다.
-keepclasseswithmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Gson이 field 이름 대신 @SerializedName을 읽을 수 있도록 annotation을 유지한다.
-keepattributes *Annotation*, Signature
