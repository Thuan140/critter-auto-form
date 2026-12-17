-keep class com.dauthu.auto.model.** { *; }
-keep class com.dauthu.auto.data.** { *; }

# Gson generic TypeToken & reflection metadata
-keepattributes Signature
-keepattributes *Annotation*
-keepattributes EnclosingMethod
-keepattributes InnerClasses
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }
