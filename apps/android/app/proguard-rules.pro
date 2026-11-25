# T06356 skeleton: keep application entry points only.
# Feature-level keep rules must be added by the owning module when real code lands.
-keep class com.morningbrief.app.MorningBriefApplication { *; }
-keep class com.morningbrief.app.MainActivity { *; }
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
