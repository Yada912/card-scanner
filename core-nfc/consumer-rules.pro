# Keep kotlinx.serialization serializers & HCE service entrypoints for consumers under R8 full mode
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod
-keepclasseswithmembers class io.github.yada912.cardscanner.model.** {
    *** Companion;
}
-keep,includedescriptorclasses class io.github.yada912.cardscanner.model.**$$serializer { *; }
-keepclassmembers class * {
    @kotlinx.serialization.Serializable *;
}
-keep class io.github.yada912.cardscanner.system.hce.CardScannerHceService { *; }
